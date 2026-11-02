package app.kilya.data.ble.fake

import app.kilya.data.ble.BleClient
import app.kilya.data.ble.BleConnectionState
import app.kilya.data.ble.BleError
import app.kilya.data.ble.BleEvent
import app.kilya.data.ble.BleResult
import app.kilya.data.ble.BleSample
import app.kilya.data.ble.CalibrationEvent
import app.kilya.data.ble.DeviceKind
import app.kilya.data.ble.ScannedDevice
import app.kilya.data.ble.protocol.DeviceResponse
import app.kilya.data.ble.protocol.DeviceStatus
import app.kilya.data.ble.protocol.KilyaProtocol
import app.kilya.data.ble.protocol.OrientPacket
import app.kilya.data.ble.protocol.RawPacket
import app.kilya.data.ble.protocol.StreamModeCode
import app.kilya.data.ble.reduce
import app.kilya.domain.model.AppClock
import kotlin.math.cos
import kotlin.math.sin
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * BLE olmadan cihazın gerçek protokol v1 davranışını taklit eder (İş 5.9):
 * GET_INFO, akış (ORIENT/RAW, 16 bit sıra numarası taşması dahil), kalibrasyon
 * ilerleme/sonuç olayları, "meşgul" ve "hareket algılandı" reddi, bağlantı kopması.
 * Emülatörde ekranları ve dummy kartın yapamadığı işleri (İş 5.5, Aşama 6)
 * geliştirmek için. Zamanlama coroutine `delay` ile; testte sanal saatle çalışır.
 *
 * @param scope akış ve kalibrasyon işlerinin çalıştığı kapsam
 * @param scenario ne ölçüldüğü; çalışırken değiştirilebilir
 * @param latency bağlanma ve komut yanıtı gecikmesi
 */
class FakeBleDevice(
    private val scope: CoroutineScope,
    private val clock: AppClock,
    @Volatile var scenario: Scenario = Scenario.mixed(),
    private val latency: Duration = 300.milliseconds,
    initialSeq: Int = 0,
) : BleClient {

    private val _state = MutableStateFlow<BleConnectionState>(BleConnectionState.Idle)
    override val state: StateFlow<BleConnectionState> = _state.asStateFlow()

    private val _samples = MutableSharedFlow<BleSample>(extraBufferCapacity = 64)
    override val samples: SharedFlow<BleSample> = _samples.asSharedFlow()

    private val _calibrationEvents = MutableSharedFlow<CalibrationEvent>(extraBufferCapacity = 16)
    override val calibrationEvents: SharedFlow<CalibrationEvent> = _calibrationEvents.asSharedFlow()

    override val supportsCommands: Boolean = true

    @Volatile var calibrated: Boolean = false
        private set

    private var streamJob: Job? = null
    private var calibrationJob: Job? = null
    private var periodMs = KilyaProtocol.DEFAULT_PERIOD_MS
    private var mode = StreamModeCode.ORIENT
    private var seq = initialSeq
    private val bootNanos = clock.elapsedNanos()
    private var streamStartedAtMs = 0L
    private var sampleIndex = 0

    private fun on(event: BleEvent) = _state.update { it.reduce(event) }

    private val connected: Boolean
        get() = _state.value.let { it is BleConnectionState.Connected || it is BleConnectionState.Streaming }

    override fun scan(): Flow<List<ScannedDevice>> = flow {
        emit(emptyList())
        delay(latency * 2)
        emit(listOf(ScannedDevice(ADDRESS, NAME, rssi = -55, kind = DeviceKind.FAKE)))
        delay(SCAN_DURATION)
    }
        .onStart { on(BleEvent.ScanStarted) }
        .onCompletion { on(BleEvent.ScanFinished) }

    override suspend fun connect(address: String): BleResult<DeviceResponse.DeviceInfo?> {
        if (address != ADDRESS) {
            on(BleEvent.Failure(BleError.Timeout))
            return BleResult.Err(BleError.Timeout)
        }
        on(BleEvent.ConnectRequested(address))
        delay(latency)
        val info = info()
        on(BleEvent.ConnectSucceeded(info))
        return BleResult.Ok(info)
    }

    override suspend fun disconnect() {
        stopJobs()
        on(BleEvent.Disconnected)
    }

    override suspend fun getInfo(): BleResult<DeviceResponse.DeviceInfo> = command { BleResult.Ok(info()) }

    override suspend fun startStream(periodMs: Int, mode: StreamModeCode): BleResult<Unit> = command {
        if (periodMs !in 20..5000) return@command rejected(DeviceStatus.BAD_PARAMETER)
        this.periodMs = periodMs
        this.mode = mode
        streamJob?.cancel()
        streamStartedAtMs = deviceTimeMs()
        sampleIndex = 0
        streamJob = scope.launch {
            while (true) {
                delay(this@FakeBleDevice.periodMs.toLong())
                emitSample()
            }
        }
        on(BleEvent.StreamStarted)
        BleResult.Ok(Unit)
    }

    override suspend fun stopStream(): BleResult<Unit> = command {
        streamJob?.cancel()
        streamJob = null
        on(BleEvent.StreamStopped)
        BleResult.Ok(Unit)
    }

    override suspend fun startCalibration(seconds: Int): BleResult<Unit> = command {
        if (seconds !in 1..255) return@command rejected(DeviceStatus.BAD_PARAMETER)
        if (calibrationJob?.isActive == true) return@command rejected(DeviceStatus.BUSY)
        calibrationJob = scope.launch { runCalibration(seconds) }
        BleResult.Ok(Unit)
    }

    override suspend fun clearCalibration(): BleResult<Unit> = command {
        if (calibrationJob?.isActive == true) return@command rejected(DeviceStatus.BUSY)
        calibrated = false
        BleResult.Ok(Unit)
    }

    /** Test ve geliştirme için: bağlantı beklenmedik koparsa ne olur (İş 5.7). */
    suspend fun simulateLinkLoss(reconnectAfter: Duration = latency) {
        if (!connected) return
        stopJobs()
        on(BleEvent.LinkLost)
        delay(reconnectAfter)
        // Gerçek cihaz gibi: yeniden bağlanınca akış kapalı, istemci yeniden başlatmalı
        on(BleEvent.ConnectSucceeded(info()))
    }

    private suspend fun runCalibration(seconds: Int) {
        val steps = 4
        val stepDelay = (seconds * 1000L / steps).milliseconds
        var sawMovement = false
        _calibrationEvents.emit(CalibrationEvent.Progress(0))
        for (step in 1..steps) {
            delay(stepDelay)
            if (currentReading().moving) sawMovement = true
            _calibrationEvents.emit(CalibrationEvent.Progress(step * 100 / steps))
        }
        val result = if (sawMovement) {
            DeviceResponse.CalibrationDone(DeviceStatus.MOVING, DeviceStatus.MOVING.code, null, null, null, null)
        } else {
            calibrated = true
            DeviceResponse.CalibrationDone(DeviceStatus.OK, 0, MOUNT_TILT, BIAS_X, BIAS_Y, BIAS_Z)
        }
        _calibrationEvents.emit(CalibrationEvent.Done(result))
    }

    private suspend fun emitSample() {
        seq = (seq + 1) and 0xFFFF
        val reading = scenario.reading(sampleIndex++, deviceTimeMs() - streamStartedAtMs)
        val packet = when (mode) {
            StreamModeCode.ORIENT -> {
                val pitchRad = Math.toRadians(reading.pitch)
                val rollRad = Math.toRadians(reading.roll)
                OrientPacket(
                    seq = seq,
                    tMs = deviceTimeMs(),
                    pitch = round2(reading.pitch),
                    roll = round2(reading.roll),
                    ax = round3(-sin(pitchRad) * reading.accel),
                    ay = round3(sin(rollRad) * cos(pitchRad) * reading.accel),
                    az = round3(cos(rollRad) * cos(pitchRad) * reading.accel),
                    calibrated = calibrated,
                    moving = reading.moving,
                )
            }
            StreamModeCode.RAW -> RawPacket(
                seq = seq,
                tMs = deviceTimeMs(),
                ax = round3(-sin(Math.toRadians(reading.pitch)) * reading.accel),
                ay = 0.0,
                az = round3(cos(Math.toRadians(reading.pitch)) * reading.accel),
                gx = if (reading.moving) 35.0 else 0.2,
                gy = 0.0,
                gz = 0.0,
                calibrated = calibrated,
                moving = reading.moving,
            )
        }
        _samples.emit(BleSample(receivedAtNanos = clock.elapsedNanos(), packet = packet))
    }

    private fun currentReading(): FakeReading = scenario.reading(sampleIndex, deviceTimeMs() - streamStartedAtMs)

    private fun info() = DeviceResponse.DeviceInfo(
        protocolVersion = 1,
        firmwareVersion = FIRMWARE,
        calibrated = calibrated,
        streaming = streamJob?.isActive == true,
        periodMs = periodMs,
        mode = mode,
    )

    /** Bağlı değilse komut gönderilemez; gerçek cihaz gibi yanıt [latency] sonra gelir. */
    private suspend fun <T> command(block: suspend () -> BleResult<T>): BleResult<T> {
        if (!connected) return BleResult.Err(BleError.NotConnected)
        delay(latency / 3)
        return block()
    }

    private fun rejected(status: DeviceStatus) = BleResult.Err(BleError.Rejected(status, status.code))

    private fun stopJobs() {
        streamJob?.cancel()
        calibrationJob?.cancel()
        streamJob = null
        calibrationJob = null
    }

    /** Cihazın açılıştan beri geçen süresi (uint32 ms gibi taşar). */
    private fun deviceTimeMs(): Long = ((clock.elapsedNanos() - bootNanos) / 1_000_000) and 0xFFFFFFFFL

    private fun round2(v: Double) = Math.round(v * 100) / 100.0
    private fun round3(v: Double) = Math.round(v * 1000) / 1000.0

    companion object {
        const val ADDRESS = "FA:KE:00:00:00:01"
        const val NAME = "Kilya-Sahte"
        const val FIRMWARE = "0.0.0"
        const val MOUNT_TILT = 3.5
        const val BIAS_X = -0.42
        const val BIAS_Y = 0.18
        const val BIAS_Z = 0.05
        private val SCAN_DURATION = 10_000.milliseconds
    }
}
