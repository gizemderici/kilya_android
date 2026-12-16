package app.kilya.data.tracking

import app.kilya.data.ble.BluetoothPower
import app.kilya.data.device.DeviceManager
import app.kilya.domain.repository.AuthRepository
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber
import app.kilya.data.ble.BleEnvironment

/**
 * İzleme açık ama servis çalışmıyorsa geri getirir (İş 7.5, 14.4).
 *
 * Android çöken ön plan servisini `START_STICKY` ile kendisi yeniden başlatır;
 * ancak bazı üreticiler (Xiaomi/MIUI "Otomatik başlatma" kapalıyken) bunu yapmaz.
 * Uygulamanın süreci başka bir sebeple (WorkManager işi, açılış) başladığında bu
 * bekçi çağrılır; böylece izleme en geç bir sonraki eşitleme işinde geri gelir.
 *
 * Android 12+ arka plandan ön plan servisi başlatmayı kısıtlar (pil optimizasyonu
 * kapalıysa serbest); izin verilmezse çökmez, yalnızca kayda yazar.
 */
fun interface TrackingHealer {
    /** `true`: izleme yeniden başlatıldı. */
    suspend fun heal(reason: String): Boolean
}

@Singleton
class TrackingWatchdog @Inject constructor(
    private val auth: AuthRepository,
    private val preference: TrackingPreference,
    private val controller: TrackingController,
    private val devices: DeviceManager,
    private val bluetooth: BluetoothPower,
    private val bleEnv: BleEnvironment,
) : TrackingHealer {
    override suspend fun heal(reason: String): Boolean {
        if (!auth.hasSession || !preference.isEnabled()) return false
        // Bluetooth kapalıyken izleme başlayamaz; açılınca bu bekçi yeniden çağrılır
        if (!bluetooth.on.value) return false
        // İzin yokken başlayamaz; ana ekran izin istemeyi gösteriyor
        if (!bleEnv.hasPermissions) return false
        if (controller.state.value is TrackingState.Active) return false
        return try {
            devices.resumeTracking().also { if (it) Timber.i("İzleme geri getirildi (%s)", reason) }
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException (Android 12+, arka plan kısıtı)
            Timber.w(e, "İzleme arka plandan başlatılamadı (%s)", reason)
            false
        }
    }
}
