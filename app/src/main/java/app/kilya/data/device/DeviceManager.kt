package app.kilya.data.device

import app.kilya.data.ble.BleClient
import app.kilya.data.ble.BleConnectionState
import app.kilya.data.ble.BleError
import app.kilya.data.ble.BleResult
import app.kilya.data.ble.DeviceKind
import app.kilya.data.ble.ScannedDevice
import app.kilya.data.ble.fake.FakeBleDevice
import app.kilya.data.local.DeviceEntity
import app.kilya.data.local.DeviceDao
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import app.kilya.data.tracking.TrackingController
import app.kilya.data.tracking.TrackingState
import app.kilya.data.tracking.TrackingPreference
import app.kilya.data.tracking.TrackingTarget
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.Device
import app.kilya.domain.model.DeviceSettings
import app.kilya.domain.model.VibrationMode
import app.kilya.domain.repository.DeviceRepository
import javax.inject.Inject
import javax.inject.Singleton

/** Ön plan servisini başlatır; testte sahtesi verilir (servis Android ister). */
fun interface TrackingLauncher {
    fun start(target: TrackingTarget)
}

/** Eşleştirmenin sonucu (İş 6.1). */
sealed interface PairOutcome {
    data class Paired(val device: Device) : PairOutcome
    /** 409: cihaz başka bir hesaba bağlı. */
    data object TakenByOther : PairOutcome
    data class BleFailed(val error: BleError) : PairOutcome
    data class Failed(val error: AppError) : PairOutcome
}

/**
 * Kullanıcının cihazı (Aşama 6): bağlanma ve hesaba kaydetme, yerel kopya,
 * ayarlarla izlemeyi başlatma, ad değiştirme ve eşleştirmeyi kaldırma. Bir
 * kullanıcının tek cihazı olduğu varsayılıyor (ilk cihaz kullanılır).
 *
 * Donanım kimliği BLE adresidir (Ek C #6). Sahte cihazın adresi sabit olduğu için
 * kimliği kullanıcıya özel yapılır (`FAKE-<kullanıcı>`); yoksa ikinci test hesabı
 * aynı sahte cihazı "başka hesaba bağlı" (409) bulurdu.
 */
@Singleton
class DeviceManager @Inject constructor(
    private val ble: BleClient,
    private val devices: DeviceRepository,
    private val dao: DeviceDao,
    private val session: SessionManager,
    private val tracking: TrackingController,
    private val launcher: TrackingLauncher,
    private val preference: TrackingPreference,
) {
    /** Yerel kopya; yoksa sunucudan (yeni telefonda giriş) alınıp saklanır. */
    suspend fun current(): Device? {
        dao.all().firstOrNull()?.let { return it.toDomain() }
        val remote = (devices.list() as? AppResult.Ok)?.value?.firstOrNull() ?: return null
        dao.upsert(remote.toEntity())
        return remote
    }

    /** Taramada bulunan cihaza bağlanır, bilgisini okur ve hesaba kaydeder. */
    suspend fun pair(scanned: ScannedDevice): PairOutcome {
        val state = ble.state.value
        val alreadyConnected = (state is BleConnectionState.Connected && state.address == scanned.address) ||
            (state is BleConnectionState.Streaming && state.address == scanned.address)
        val info = if (alreadyConnected) {
            (ble.getInfo() as? BleResult.Ok)?.value
        } else {
            when (val r = ble.connect(scanned.address)) {
                is BleResult.Err -> return PairOutcome.BleFailed(r.error)
                is BleResult.Ok -> r.value
            }
        }
        val userId = (session.session.value as? Session.SignedIn)?.user?.id
        val hardwareId = if (scanned.kind == DeviceKind.FAKE && userId != null) "$FAKE_PREFIX$userId" else scanned.address
        return when (val r = devices.pair(hardwareId, scanned.name, info?.firmwareVersion, info?.protocolVersion)) {
            is AppResult.Ok -> {
                dao.clear()
                dao.upsert(r.value.toEntity())
                PairOutcome.Paired(r.value)
            }
            is AppResult.Err -> {
                ble.disconnect()
                if (r.error == AppError.Conflict) PairOutcome.TakenByOther else PairOutcome.Failed(r.error)
            }
        }
    }

    /**
     * Cihaz ayarlarıyla (İş 6.2) izlemeyi başlatır. Ayarlar alınamazsa (çevrimdışı)
     * varsayılanlarla başlar; izleme internetsiz de çalışmalı.
     */
    suspend fun startTracking(): Boolean {
        val device = current() ?: return false
        val settings = (devices.getSettings(device.id) as? AppResult.Ok)?.value
        preference.setEnabled(true)
        launcher.start(targetOf(device, settings))
        return true
    }

    /**
     * Açılışta, telefon yeniden başlayınca ya da servis geri gelince (İş 7.5):
     * kullanıcı izlemeyi bildirimden durdurduysa başlatmaz.
     */
    suspend fun resumeTracking(): Boolean = preference.isEnabled() && startTracking()

    suspend fun rename(name: String): AppResult<Device> {
        val device = current() ?: return AppResult.Err(AppError.NotFound)
        val r = devices.rename(device.id, name)
        if (r is AppResult.Ok) dao.upsert(r.value.toEntity())
        return r
    }

    /**
     * Eşleştirmeyi kaldırır (İş 6.5): izleme durur, sunucuda cihaz pasifleşir (duruş
     * geçmişi korunur), yerel kopya silinir. Sunucu cihazı zaten bilmiyorsa (404) de
     * yerelde kaldırılır.
     */
    suspend fun unpair(): AppResult<Unit> {
        val device = current() ?: return AppResult.Ok(Unit)
        val r = devices.unpair(device.id)
        if (r is AppResult.Err && r.error != AppError.NotFound) return r
        tracking.stop()
        dao.delete(device.id)
        return AppResult.Ok(Unit)
    }

    suspend fun settings(): AppResult<DeviceSettings> {
        val device = current() ?: return AppResult.Err(AppError.NotFound)
        return devices.getSettings(device.id)
    }

    /** Ayarları kaydeder; izleme sürüyorsa yeni ayarlarla yeniden başlar. */
    suspend fun saveSettings(settings: DeviceSettings): AppResult<DeviceSettings> {
        val device = current() ?: return AppResult.Err(AppError.NotFound)
        val r = devices.putSettings(device.id, settings)
        if (r is AppResult.Ok && tracking.state.value is TrackingState.Active) {
            launcher.start(targetOf(device, r.value))
        }
        return r
    }

    companion object {
        const val FAKE_PREFIX = "FAKE-"

        /** Sahte cihazın kimliği kullanıcıya özel, adresi sabit. */
        fun addressOf(device: Device): String =
            if (device.hardwareId.startsWith(FAKE_PREFIX)) FakeBleDevice.ADDRESS else device.hardwareId

        fun targetOf(device: Device, settings: DeviceSettings?) = TrackingTarget(
            deviceId = device.id,
            address = addressOf(device),
            periodMs = settings?.streamPeriodMs ?: TrackingTarget(device.id, "").periodMs,
            thresholdDeg = settings?.angleThresholdDeg ?: TrackingTarget.DEFAULT_THRESHOLD_DEG,
            holdSeconds = settings?.holdSeconds ?: TrackingTarget.DEFAULT_HOLD_SECONDS,
            vibrationMode = settings?.vibrationMode ?: VibrationMode.SOFT,
        )
    }
}

internal fun Device.toEntity() = DeviceEntity(id, hardwareId, name, firmwareVersion, protocolVersion, lastSeenAt)

internal fun DeviceEntity.toDomain() = Device(id, hardwareId, name, firmwareVersion, protocolVersion, lastSeenAt)
