package app.kilya.data.ble

import app.kilya.data.ble.fake.FakeBleDevice
import app.kilya.data.ble.protocol.DeviceResponse
import app.kilya.data.ble.protocol.StreamModeCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn

/**
 * Gerçek kart ile sahte cihaz arasında seçim (İş 5.9 "Sahte cihaz kullan"). Bağlanılan
 * adrese göre: [FakeBleDevice.ADDRESS] sahte cihaza, diğer her adres gerçek istemciye
 * gider. Taramada sahte cihaz yalnızca [includeFake] açıkken (debug) listelenir;
 * emülatörde Bluetooth olmadığı için gerçek tarama boş döner, sahte cihaz kalır.
 *
 * Durum, örnekler ve kalibrasyon olayları o an etkin istemciden okunur.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RoutingBleClient(
    private val real: BleClient,
    val fake: FakeBleDevice,
    private val includeFake: Boolean,
    scope: CoroutineScope,
) : BleClient {

    private val active = MutableStateFlow(real)

    override val state: StateFlow<BleConnectionState> =
        active.flatMapLatest { it.state }.stateIn(scope, SharingStarted.Eagerly, real.state.value)

    override val samples: SharedFlow<BleSample> =
        active.flatMapLatest { it.samples }.shareIn(scope, SharingStarted.Eagerly)

    override val calibrationEvents: SharedFlow<CalibrationEvent> =
        active.flatMapLatest { it.calibrationEvents }.shareIn(scope, SharingStarted.Eagerly)

    override val supportsCommands: Boolean get() = active.value.supportsCommands

    override fun scan(): Flow<List<ScannedDevice>> {
        val realScan = real.scan().onStart { emit(emptyList()) }
        if (!includeFake) return realScan
        val fakeScan = fake.scan().onStart { emit(emptyList()) }
        return combine(realScan, fakeScan) { r, f -> (r + f).sortedByDescending { it.rssi } }
    }

    override suspend fun connect(address: String): BleResult<DeviceResponse.DeviceInfo?> {
        val target = clientFor(address)
        if (active.value !== target) {
            active.value.disconnect()
            active.value = target
        }
        return target.connect(address)
    }

    override suspend fun disconnect() = active.value.disconnect()
    override suspend fun getInfo() = active.value.getInfo()
    override suspend fun startStream(periodMs: Int, mode: StreamModeCode) = active.value.startStream(periodMs, mode)
    override suspend fun stopStream() = active.value.stopStream()
    override suspend fun startCalibration(seconds: Int) = active.value.startCalibration(seconds)
    override suspend fun clearCalibration() = active.value.clearCalibration()

    internal fun clientFor(address: String): BleClient = if (address == FakeBleDevice.ADDRESS) fake else real
}
