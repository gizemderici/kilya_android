package app.kilya.data.alert

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import app.kilya.MainActivity
import app.kilya.R
import app.kilya.domain.alert.QuietHours
import app.kilya.domain.model.VibrationMode
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Uyarının verildiği yer (İş 11.1). Firmware titreşimi desteklemediği için şimdilik
 * telefon; protokol v2'de cihaza komut gönderen ikinci uygulama eklenir (İş 11.2),
 * kural ve toplayıcı değişmez.
 */
fun interface AlertSink {
    fun alert(mode: VibrationMode)
}

/** Telefon titreşimi + sessiz, kendiliğinden kapanan bildirim. */
@Singleton
class PhoneAlertSink @Inject constructor(@ApplicationContext private val context: Context) : AlertSink {

    override fun alert(mode: VibrationMode) {
        if (mode == VibrationMode.OFF) return
        vibrator()?.vibrate(effectOf(mode))
        notifyUser()
    }

    /** VibratorManager Android 12+ (API 31); minSdk 29 için eski servis. */
    private fun vibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }

    private fun notifyUser() {
        // Android 13+ izni yoksa yalnızca titreşim
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.alert_channel_name), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val open = PendingIntent.getActivity(context, 2, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bluetooth_searching)
            .setContentTitle(context.getString(R.string.alert_title))
            .setContentText(context.getString(R.string.alert_body))
            .setContentIntent(open)
            .setAutoCancel(true)
            // Titreşimi biz verdik; bildirim ayrıca ses/titreşim yapmasın
            .setSilent(true)
            .setTimeoutAfter(NOTIFICATION_TIMEOUT_MS)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    companion object {
        const val CHANNEL_ID = "posture-alerts"
        private const val NOTIFICATION_ID = 2
        private const val NOTIFICATION_TIMEOUT_MS = 15_000L

        /** Ayardaki moda karşılık gelen titreşim. */
        fun effectOf(mode: VibrationMode): VibrationEffect = when (mode) {
            VibrationMode.SOFT -> VibrationEffect.createOneShot(150, 80)
            VibrationMode.STRONG -> VibrationEffect.createOneShot(400, 255)
            VibrationMode.PATTERN -> VibrationEffect.createWaveform(
                longArrayOf(0, 120, 100, 120, 100, 300),
                intArrayOf(0, 200, 0, 200, 0, 255),
                -1,
            )
            VibrationMode.OFF -> VibrationEffect.createOneShot(1, 1)
        }
    }
}

/** Telefona özel uyarı tercihi: gece sessiz saatleri (sunucuda alan yok). */
interface AlertPreferences {
    /** Açıksa [QuietHours.NIGHT] saatlerinde uyarı yok. */
    val nightQuiet: Flow<Boolean>
    suspend fun setNightQuiet(enabled: Boolean)
}

private val Context.prefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "kilya_prefs")

@Singleton
class DataStoreAlertPreferences @Inject constructor(@ApplicationContext context: Context) : AlertPreferences {
    private val store = context.prefsDataStore
    private val key = booleanPreferencesKey("night_quiet")

    /** Varsayılan açık: gece uyuyan kullanıcıyı titreşimle uyandırmayalım. */
    override val nightQuiet: Flow<Boolean> = store.data.map { it[key] ?: true }

    override suspend fun setNightQuiet(enabled: Boolean) {
        store.edit { it[key] = enabled }
    }
}
