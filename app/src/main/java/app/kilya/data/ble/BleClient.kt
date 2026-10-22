package app.kilya.data.ble

import app.kilya.data.ble.protocol.DevicePacket
import app.kilya.data.ble.protocol.DeviceResponse
import app.kilya.data.ble.protocol.DeviceStatus
import app.kilya.data.ble.protocol.StreamModeCode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Uygulamanın cihazla konuştuğu tek kapı. Uygulamaları:
 *
 * ```
 * BleClient
 *  ├── AndroidBleClient    → gerçek protokol v1 (7a1b…)        — kart güncellenince
 *  ├── DummyTextBleClient  → dummy kart (4b49…, metin)         — gerçek telefonda
 *  └── FakeBleDevice       → BLE'siz, her şeyi taklit eder     — emülatörde (İş 5.9)
 * ```
 *
 * Arayüz yalnızca [state]'i gözlemler (İş 5.8); bağlantının sahibi ileride ön plan
 * servisi olacak (İş 7.1). Komutlar istisna fırlatmaz, [BleResult] döner.
 */
interface BleClient {
    val state: StateFlow<BleConnectionState>

    /** Akış açıkken gelen örnekler. */
    val samples: SharedFlow<BleSample>

    /** Kalibrasyon olayları; komuta bağlı değil, asenkron gelir (İş 5.5). */
    val calibrationEvents: SharedFlow<CalibrationEvent>

    /** Cihaz komut kabul ediyor mu? Dummy kartta yok (Ek B). */
    val supportsCommands: Boolean

    /** Toplanırken tarar, bulunanları sinyal gücüne göre sıralı yayınlar; toplama bitince durur. */
    fun scan(): Flow<List<ScannedDevice>>

    suspend fun connect(address: String): BleResult<DeviceResponse.DeviceInfo?>

    suspend fun disconnect()

    suspend fun getInfo(): BleResult<DeviceResponse.DeviceInfo>

    suspend fun startStream(periodMs: Int, mode: StreamModeCode = StreamModeCode.ORIENT): BleResult<Unit>

    suspend fun stopStream(): BleResult<Unit>

    /** Cihaz kabul ederse olaylar [calibrationEvents]'ten gelir. Kullanıcı dik ve hareketsiz durmalı. */
    suspend fun startCalibration(seconds: Int = 2): BleResult<Unit>

    suspend fun clearCalibration(): BleResult<Unit>
}

data class ScannedDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val kind: DeviceKind,
)

enum class DeviceKind { KILYA, DUMMY, FAKE }

/**
 * Cihazdan gelen tek örnek. [receivedAtNanos] telefonun monotonik saati: örnekler
 * arası süre bundan ölçülebilir (dummy kartta cihaz zamanı yok; Ek C #18).
 */
data class BleSample(
    val receivedAtNanos: Long,
    val packet: DevicePacket,
    /** `false`: kartın sıra numarası yok (dummy); kaçan paket sayılamaz. */
    val hasSequence: Boolean = true,
)

sealed interface CalibrationEvent {
    data class Progress(val percent: Int) : CalibrationEvent
    data class Done(val result: DeviceResponse.CalibrationDone) : CalibrationEvent
}

sealed interface BleError {
    data object NotConnected : BleError
    data object Timeout : BleError
    /** Bu kart komut desteklemiyor (dummy). */
    data object Unsupported : BleError
    /** Cihaz komutu reddetti (ör. meşgul, hatalı parametre). */
    data class Rejected(val status: DeviceStatus, val rawStatus: Int) : BleError
    data object BluetoothOff : BleError
    data object PermissionDenied : BleError
    data class Io(val message: String?) : BleError
}

sealed interface BleResult<out T> {
    data class Ok<out T>(val value: T) : BleResult<T>
    data class Err(val error: BleError) : BleResult<Nothing>
}
