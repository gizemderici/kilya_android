package app.kilya

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import app.kilya.core.logging.Logging
import app.kilya.data.fall.FallFeature
import app.kilya.data.fall.FallMonitor
import app.kilya.core.di.ApplicationScope
import app.kilya.data.ble.BluetoothPower
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import app.kilya.data.sync.SyncScheduler
import app.kilya.data.tracking.TrackingWatchdog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Uygulamanın giriş noktası. Hilt bağımlılık grafiği burada kurulur;
 * manifest'te `android:name=".KilyaApp"` ile bağlanır. WorkManager Hilt'in
 * fabrikasıyla kurulur (manifest'te varsayılan başlatıcı kapalı).
 */
@HiltAndroidApp
class KilyaApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var syncScheduler: SyncScheduler
    @Inject lateinit var fallMonitor: FallMonitor
    @Inject lateinit var trackingWatchdog: TrackingWatchdog
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope
    @Inject lateinit var bluetooth: BluetoothPower

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        Logging.init(debug = BuildConfig.DEBUG)
        syncScheduler.start()
        if (FallFeature.AVAILABLE) fallMonitor.start()
        // Süreç hangi sebeple başlarsa başlasın (çökmeden sonra WorkManager işi gibi):
        // izleme açık ama servis yoksa geri gelsin
        appScope.launch { trackingWatchdog.heal("süreç başladı") }
        // Bluetooth kapalıyken izleme başlayamadıysa açılınca kendiliğinden başlasın
        appScope.launch {
            bluetooth.on.drop(1).filter { it }.collect { trackingWatchdog.heal("Bluetooth açıldı") }
        }
    }
}
