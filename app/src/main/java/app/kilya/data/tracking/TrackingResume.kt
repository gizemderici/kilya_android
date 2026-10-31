package app.kilya.data.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import app.kilya.core.di.ApplicationScope
import app.kilya.data.device.DeviceManager
import app.kilya.data.local.prefsDataStore
import app.kilya.domain.repository.AuthRepository
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Kullanıcı izlemeyi açık mı bıraktı (İş 7.5). Bildirimden "İzlemeyi durdur"
 * denince kapanır; açılışta, telefon yeniden başlayınca ya da servis sistem
 * tarafından öldürülüp geri gelince izleme yalnızca açıksa sürdürülür.
 */
interface TrackingPreference {
    suspend fun isEnabled(): Boolean
    suspend fun setEnabled(enabled: Boolean)
}

@Singleton
class DataStoreTrackingPreference @Inject constructor(@ApplicationContext context: Context) : TrackingPreference {
    private val store = context.prefsDataStore
    private val key = booleanPreferencesKey("tracking_enabled")

    /** Hiç yazılmadıysa açık: kurulumu bitiren kullanıcının izlemesi sürer. */
    override suspend fun isEnabled(): Boolean = store.data.map { it[key] ?: true }.first()

    override suspend fun setEnabled(enabled: Boolean) {
        store.edit { it[key] = enabled }
    }
}

/**
 * Telefon yeniden başlayınca ve uygulama güncellenince izlemeyi geri getirir.
 * `connectedDevice` ön plan servisi `BOOT_COMPLETED`'tan başlatılabiliyor (Android
 * 15'in yasakladığı türlerden değil); Bluetooth izni kurulumda verilmiş olmalı.
 */
@AndroidEntryPoint
class TrackingResumeReceiver : BroadcastReceiver() {

    @Inject lateinit var auth: AuthRepository
    @Inject lateinit var devices: DeviceManager
    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!auth.hasSession) return
        val pending = goAsync()
        scope.launch {
            try {
                devices.resumeTracking()
            } finally {
                pending.finish()
            }
        }
    }
}
