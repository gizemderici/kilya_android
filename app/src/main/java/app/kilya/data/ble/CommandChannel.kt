package app.kilya.data.ble

import app.kilya.data.ble.protocol.Commands
import app.kilya.data.ble.protocol.DeviceResponse
import app.kilya.data.ble.protocol.KilyaProtocol
import app.kilya.data.ble.protocol.PacketDecoder
import app.kilya.data.ble.protocol.StreamModeCode
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Komut / yanıt katmanı (İş 5.5). Saf Kotlin; GATT'tan bağımsız. Gerçek istemci
 * (İş 5.4) Command karakteristiğine yazmayı [write] olarak verir, Response
 * bildirimlerini [onResponse]'a, bağlantı kopmasını [onDisconnected]'a iletir.
 *
 * - Komutlar tek sırada: Android GATT aynı anda tek işlem kabul eder ve yanıtlar
 *   yalnızca komut koduyla eşleşir; aynı anda iki komut beklenirse karışırdı.
 * - Yanıt [timeout] içinde gelmezse [BleError.Timeout]; uygulama donmaz.
 * - Kalibrasyon olayları (0x90, 0x91) komuta bağlı değil: [calibrationEvents].
 * - Eşleşmeyen yanıt (geç gelmiş, istenmemiş) yok sayılır.
 *
 * @param write komutu cihaza yazar; yazılamazsa `false`
 */
class CommandChannel(
    private val write: suspend (ByteArray) -> Boolean,
    private val timeout: Duration = 3.seconds,
) {
    private class Pending(val opcode: Int, val response: CompletableDeferred<DeviceResponse?>)

    private val mutex = Mutex()
    @Volatile private var pending: Pending? = null

    private val _calibrationEvents = MutableSharedFlow<CalibrationEvent>(extraBufferCapacity = 16)
    val calibrationEvents: SharedFlow<CalibrationEvent> = _calibrationEvents.asSharedFlow()

    /** Komutu gönderir ve aynı komut koduna gelen yanıtı bekler. */
    suspend fun send(command: ByteArray): BleResult<DeviceResponse> = mutex.withLock {
        require(command.isNotEmpty()) { "boş komut" }
        val waiting = Pending(command[0].toInt() and 0xFF, CompletableDeferred())
        pending = waiting
        try {
            if (!write(command)) return@withLock BleResult.Err(BleError.Io("komut yazılamadı"))
            val response = withTimeoutOrNull(timeout) { waiting.response.await() }
                ?: return@withLock if (waiting.response.isCompleted) {
                    BleResult.Err(BleError.NotConnected) // bekleme sırasında bağlantı koptu
                } else {
                    BleResult.Err(BleError.Timeout)
                }
            if (response is DeviceResponse.CommandResult && !response.ok) {
                BleResult.Err(BleError.Rejected(response.status, response.rawStatus))
            } else {
                BleResult.Ok(response)
            }
        } finally {
            pending = null
        }
    }

    /** Response karakteristiğinden gelen bildirim (GATT iş parçacığından çağrılabilir). */
    fun onResponse(bytes: ByteArray) {
        when (val response = PacketDecoder.decodeResponse(bytes) ?: return) {
            is DeviceResponse.CalibrationProgress -> _calibrationEvents.tryEmit(CalibrationEvent.Progress(response.percent))
            is DeviceResponse.CalibrationDone -> _calibrationEvents.tryEmit(CalibrationEvent.Done(response))
            is DeviceResponse.DeviceInfo -> complete(KilyaProtocol.CMD_GET_INFO, response)
            is DeviceResponse.CommandResult -> complete(response.opcode, response)
        }
    }

    /** Bekleyen komut "bağlı değil" hatasıyla hemen döner. */
    fun onDisconnected() {
        pending?.response?.complete(null)
    }

    private fun complete(opcode: Int, response: DeviceResponse) {
        val waiting = pending ?: return
        if (waiting.opcode == opcode) waiting.response.complete(response)
    }

    // ---- Tipli kısayollar ----

    suspend fun getInfo(): BleResult<DeviceResponse.DeviceInfo> = when (val r = send(Commands.getInfo())) {
        is BleResult.Err -> r
        is BleResult.Ok -> (r.value as? DeviceResponse.DeviceInfo)?.let { BleResult.Ok(it) }
            // GET_INFO başarılı ama kısa geldiyse ayrıntı çözülemedi
            ?: BleResult.Err(BleError.Io("GET_INFO yanıtı eksik"))
    }

    suspend fun startCalibration(seconds: Int = KilyaProtocol.DEFAULT_CAL_SECONDS): BleResult<Unit> =
        send(Commands.calStart(seconds)).asUnit()

    suspend fun clearCalibration(): BleResult<Unit> = send(Commands.calClear()).asUnit()

    suspend fun startStream(periodMs: Int, mode: StreamModeCode): BleResult<Unit> =
        send(Commands.streamStart(periodMs, mode)).asUnit()

    suspend fun stopStream(): BleResult<Unit> = send(Commands.streamStop()).asUnit()

    private fun BleResult<DeviceResponse>.asUnit(): BleResult<Unit> = when (this) {
        is BleResult.Ok -> BleResult.Ok(Unit)
        is BleResult.Err -> this
    }
}
