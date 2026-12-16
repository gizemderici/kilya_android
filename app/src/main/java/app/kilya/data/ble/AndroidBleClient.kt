package app.kilya.data.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import app.kilya.data.ble.protocol.DeviceResponse
import app.kilya.data.ble.protocol.KilyaProtocol
import app.kilya.data.ble.protocol.PacketDecoder
import app.kilya.data.ble.protocol.StreamModeCode
import app.kilya.domain.model.AppClock
import java.util.UUID
import timber.log.Timber
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Gerçek protokol v1 istemcisi (İş 5.3–5.7): tarama, GATT bağlantısı, bildirimler,
 * komutlar ([CommandChannel]) ve kopmada üstel beklemeyle yeniden bağlanma.
 *
 * - Tüm GATT işlemleri tek sırada ([gattLock]): Android aynı anda tek okuma/yazma
 *   kabul eder; her işlem kendi geri çağrısını bekler.
 * - Kart adı `KilyaS3-…` gibi olabilir: ad dilden bağımsız önekle süzülür
 *   (`startsWith("kilya", ignoreCase)`), servis UUID'si de kabul edilir.
 * - İzinler [BleEnvironment] ile önceden istenir; yine de eksikse
 *   [BleError.PermissionDenied] döner, çökmez.
 */
@SuppressLint("MissingPermission") // İzinler ekranda (İş 5.1) istenir; SecurityException yakalanır
class AndroidBleClient(
    private val context: Context,
    private val scope: CoroutineScope,
    private val clock: AppClock,
    private val scanDuration: Duration = 10.seconds,
) : BleClient {

    private val _state = MutableStateFlow<BleConnectionState>(BleConnectionState.Idle)
    override val state: StateFlow<BleConnectionState> = _state.asStateFlow()

    private val _samples = MutableSharedFlow<BleSample>(extraBufferCapacity = 128)
    override val samples: SharedFlow<BleSample> = _samples.asSharedFlow()

    private val commands = CommandChannel(write = ::writeCommand)
    override val calibrationEvents: SharedFlow<CalibrationEvent> = commands.calibrationEvents

    override val supportsCommands: Boolean = true

    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    private val counter = PacketCounter()
    private var lastStatsLogNanos = 0L

    private val gattLock = Mutex()
    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var address: String? = null
    /** Kullanıcı kapattıysa kopma beklenen; yeniden bağlanılmaz. */
    @Volatile private var userDisconnect = false
    private var reconnectJob: Job? = null

    // Geri çağrıların tamamladığı bekleyen işler (aynı anda en fazla biri, gattLock sayesinde)
    @Volatile private var connectWait: CompletableDeferred<Boolean>? = null
    @Volatile private var opWait: CompletableDeferred<Int>? = null

    private fun on(event: BleEvent) = _state.update { it.reduce(event) }

    // ---------------------------------------------------------------- Tarama (İş 5.3)

    override fun scan(): Flow<List<ScannedDevice>> = callbackFlow {
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (scanner == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val found = linkedMapOf<String, ScannedDevice>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull()
                val uuids = result.scanRecord?.serviceUuids.orEmpty().map { it.uuid }
                if (!isKilya(name, uuids)) return
                found[result.device.address] = ScannedDevice(result.device.address, name, result.rssi, DeviceKind.KILYA)
                trySend(found.values.sortedByDescending { it.rssi })
            }

            override fun onScanFailed(errorCode: Int) {
                close()
            }
        }
        on(BleEvent.ScanStarted)
        trySend(emptyList())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        // Filtresiz: kart UUID'yi reklamda yayınlamasa da adından bulunsun
        val started = runCatching { scanner.startScan(null, settings, callback) }.isSuccess
        if (!started) close()
        val timer = launch {
            delay(scanDuration)
            close()
        }
        awaitClose {
            timer.cancel()
            runCatching { scanner.stopScan(callback) }
            on(BleEvent.ScanFinished)
        }
    }

    // ---------------------------------------------------------------- Bağlantı (İş 5.4)

    override suspend fun connect(address: String): BleResult<DeviceResponse.DeviceInfo?> {
        val bt = adapter ?: return fail(BleError.Io("Bluetooth yok"))
        if (!bt.isEnabled) return fail(BleError.BluetoothOff)
        reconnectJob?.cancel()
        closeGatt()
        userDisconnect = false
        this.address = address
        on(BleEvent.ConnectRequested(address))
        val result = connectOnce(address, attempts = CONNECT_ATTEMPTS)
        if (result is BleResult.Ok) on(BleEvent.ConnectSucceeded(result.value)) else on(BleEvent.Failure((result as BleResult.Err).error))
        return result
    }

    /** Bağlanır, servisleri bulur, bildirimleri açar, GET_INFO okur. 133 gibi hatalarda yeniden dener. */
    private suspend fun connectOnce(address: String, attempts: Int): BleResult<DeviceResponse.DeviceInfo?> {
        var last: BleError = BleError.Timeout
        repeat(attempts) { i ->
            if (i > 0) delay(RETRY_DELAY)
            when (val r = openGatt(address)) {
                is BleResult.Ok -> return r
                is BleResult.Err -> {
                    last = r.error
                    closeGatt()
                    if (r.error == BleError.PermissionDenied || r.error == BleError.BluetoothOff) return r
                }
            }
        }
        return BleResult.Err(last)
    }

    private suspend fun openGatt(address: String): BleResult<DeviceResponse.DeviceInfo?> {
        val device: BluetoothDevice = try {
            adapter?.getRemoteDevice(address) ?: return BleResult.Err(BleError.Io("Bluetooth yok"))
        } catch (e: IllegalArgumentException) {
            return BleResult.Err(BleError.Io("geçersiz adres"))
        }
        val connected = CompletableDeferred<Boolean>()
        connectWait = connected
        val g = try {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: SecurityException) {
            return BleResult.Err(BleError.PermissionDenied)
        } ?: return BleResult.Err(BleError.Io("connectGatt null"))
        gatt = g
        val ok = withTimeoutOrNull(CONNECT_TIMEOUT) { connected.await() } ?: false
        connectWait = null
        if (!ok) return BleResult.Err(BleError.Timeout)

        // Servisler ve bildirimler (tek sıra)
        val discovered = gattOp { g.discoverServices() }
        if (discovered != BluetoothGatt.GATT_SUCCESS) return BleResult.Err(BleError.Io("servis bulunamadı ($discovered)"))
        val service = g.getService(KilyaProtocol.SERVICE) ?: return BleResult.Err(BleError.Io("Kilya servisi yok"))
        for (uuid in listOf(KilyaProtocol.RESPONSE, KilyaProtocol.DATA)) {
            val ch = service.getCharacteristic(uuid) ?: return BleResult.Err(BleError.Io("karakteristik yok: $uuid"))
            if (!enableNotifications(g, ch)) return BleResult.Err(BleError.Io("bildirim açılamadı: $uuid"))
        }
        synchronized(counter) { counter.reset() }
        // Bağlantıdan hemen sonra cihazın durumu (akış açık mı, kalibre mi; İş 5.6)
        return when (val info = commands.getInfo()) {
            is BleResult.Ok -> BleResult.Ok(info.value)
            is BleResult.Err -> info
        }
    }

    private suspend fun enableNotifications(g: BluetoothGatt, ch: BluetoothGattCharacteristic): Boolean {
        if (!g.setCharacteristicNotification(ch, true)) return false
        val cccd = ch.getDescriptor(CCCD) ?: return false
        val value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        val status = gattOp {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = value
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
        }
        return status == BluetoothGatt.GATT_SUCCESS
    }

    override suspend fun disconnect() {
        userDisconnect = true
        reconnectJob?.cancel()
        reconnectJob = null
        commands.onDisconnected()
        closeGatt()
        on(BleEvent.Disconnected)
    }

    private fun closeGatt() {
        val g = gatt ?: return
        gatt = null
        runCatching { g.disconnect() }
        runCatching { g.close() }
    }

    // ---------------------------------------------------------------- Komutlar (İş 5.5) ve akış (İş 5.6)

    override suspend fun getInfo(): BleResult<DeviceResponse.DeviceInfo> = commands.getInfo()

    override suspend fun startStream(periodMs: Int, mode: StreamModeCode): BleResult<Unit> {
        val r = commands.startStream(periodMs, mode)
        Timber.tag(TAG).i("STREAM_START %d ms → %s", periodMs, r)
        if (r is BleResult.Ok) on(BleEvent.StreamStarted)
        return r
    }

    override suspend fun stopStream(): BleResult<Unit> {
        val r = commands.stopStream()
        Timber.tag(TAG).i("STREAM_STOP → %s", r)
        if (r is BleResult.Ok) on(BleEvent.StreamStopped)
        return r
    }

    override suspend fun startCalibration(seconds: Int): BleResult<Unit> = commands.startCalibration(seconds)

    override suspend fun clearCalibration(): BleResult<Unit> = commands.clearCalibration()

    private suspend fun writeCommand(bytes: ByteArray): Boolean {
        val g = gatt ?: return false
        val ch = g.getService(KilyaProtocol.SERVICE)?.getCharacteristic(KilyaProtocol.COMMAND) ?: return false
        val status = gattOp {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(ch, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                @Suppress("DEPRECATION")
                ch.value = bytes
                @Suppress("DEPRECATION")
                g.writeCharacteristic(ch)
            }
        }
        return status == BluetoothGatt.GATT_SUCCESS
    }

    /** Tek GATT işlemi: başlatır ve geri çağrının durum kodunu bekler. Başlatılamazsa ya da süre dolarsa hata kodu. */
    private suspend fun gattOp(start: () -> Boolean): Int = gattLock.withLock {
        val done = CompletableDeferred<Int>()
        opWait = done
        try {
            val started = try { start() } catch (e: SecurityException) { false }
            if (!started) return@withLock GATT_NOT_STARTED
            withTimeoutOrNull(OP_TIMEOUT) { done.await() } ?: GATT_TIMEOUT
        } finally {
            opWait = null
        }
    }

    private fun onData(bytes: ByteArray) {
        val packet = PacketDecoder.decodeData(bytes) ?: return
        val now = clock.elapsedNanos()
        synchronized(counter) {
            counter.onPacket(packet.seq)
            // Ölçüm için logcat'e düzenli özet (İş 5.6): `adb logcat -s KilyaBle`
            if (now - lastStatsLogNanos >= STATS_LOG_INTERVAL_NANOS) {
                lastStatsLogNanos = now
                Timber.tag(TAG).i("akış: %s", counter.summary())
            }
        }
        _samples.tryEmit(BleSample(receivedAtNanos = now, packet = packet))
    }

    /** Kaçan paket sayacı (İş 5.6); bağlantı süresince birikir. */
    val packetStats: PacketCounter get() = counter

    // ---------------------------------------------------------------- Yeniden bağlanma (İş 5.7)

    private fun onLinkLost() {
        commands.onDisconnected()
        closeGatt()
        val target = address ?: return
        if (userDisconnect) return
        on(BleEvent.LinkLost)
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            var attempt = 1
            var wait = RECONNECT_FIRST
            while (!userDisconnect) {
                on(BleEvent.ReconnectAttempt(attempt))
                delay(wait)
                if (adapter?.isEnabled == true) {
                    val r = connectOnce(target, attempts = 1)
                    if (r is BleResult.Ok) {
                        // Yeniden bağlanınca akış kapalı; izleme denetleyicisi yeniden başlatır
                        on(BleEvent.ConnectSucceeded(r.value))
                        return@launch
                    }
                    closeGatt()
                }
                attempt++
                wait = (wait * 2).coerceAtMost(RECONNECT_MAX)
            }
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> connectWait?.complete(status == BluetoothGatt.GATT_SUCCESS)
                BluetoothProfile.STATE_DISCONNECTED -> {
                    val waiting = connectWait
                    if (waiting != null && !waiting.isCompleted) {
                        waiting.complete(false) // bağlanırken düştü (ör. status 133); connectOnce yeniden dener
                    } else if (g == gatt) {
                        opWait?.complete(GATT_DISCONNECTED)
                        // Yalnızca kurulmuş bağlantı koptuysa; kurulum sırasındaki kopmayı connectOnce ele alır
                        val s = _state.value
                        if (s is BleConnectionState.Connected || s is BleConnectionState.Streaming) onLinkLost()
                    }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            opWait?.complete(status)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            opWait?.complete(status)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            opWait?.complete(status)
        }

        // Android 13+
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            route(characteristic.uuid, value)
        }

        // Android 12 ve öncesi
        @Deprecated("Android 13 öncesi")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            @Suppress("DEPRECATION")
            route(characteristic.uuid, characteristic.value ?: return)
        }
    }

    private fun route(uuid: UUID, value: ByteArray) {
        when (uuid) {
            KilyaProtocol.RESPONSE -> {
                Timber.tag(TAG).d("yanıt: %s", value.toHex())
                commands.onResponse(value)
            }
            KilyaProtocol.DATA -> onData(value)
        }
    }

    private fun fail(error: BleError): BleResult.Err {
        on(BleEvent.Failure(error))
        return BleResult.Err(error)
    }

    companion object {
        private const val TAG = "KilyaBle"
        private const val STATS_LOG_INTERVAL_NANOS = 30_000_000_000L
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val CONNECT_ATTEMPTS = 3
        private val CONNECT_TIMEOUT = 10.seconds
        private val OP_TIMEOUT = 5.seconds
        private val RETRY_DELAY = 1.seconds
        private val RECONNECT_FIRST = 1.seconds
        private val RECONNECT_MAX = 30.seconds
        private const val GATT_NOT_STARTED = -1
        private const val GATT_TIMEOUT = -2
        private const val GATT_DISCONNECTED = -3

        /** Ad dilden bağımsız: Türkçe telefonda `uppercase()` "KİLYA" verirdi. */
        internal fun isKilya(name: String?, serviceUuids: List<UUID>): Boolean =
            name?.startsWith(KilyaProtocol.DEVICE_NAME_PREFIX, ignoreCase = true) == true ||
                KilyaProtocol.SERVICE in serviceUuids
    }
}

private fun ByteArray.toHex(): String = joinToString(" ") { (it.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase(java.util.Locale.ROOT) }
