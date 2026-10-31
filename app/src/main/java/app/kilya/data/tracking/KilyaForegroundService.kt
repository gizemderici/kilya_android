package app.kilya.data.tracking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.kilya.MainActivity
import app.kilya.R
import app.kilya.data.ble.BleClient
import app.kilya.data.ble.BleConnectionState
import app.kilya.data.device.DeviceManager
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import app.kilya.domain.model.VibrationMode
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Duruş takibi uygulama kapalıyken de sürsün diye ön plan servisi (İş 7.1),
 * tür `connectedDevice`. BLE bağlantısının sahibi [TrackingController]; servis
 * onu başlatır, kalıcı bildirimi bağlantı durumuna göre günceller ve çıkışta,
 * "İzlemeyi durdur"da ya da izleme bitince kendini kapatır.
 */
@AndroidEntryPoint
class KilyaForegroundService : Service() {

    @Inject lateinit var controller: TrackingController
    @Inject lateinit var ble: BleClient
    @Inject lateinit var session: SessionManager
    @Inject lateinit var devices: DeviceManager
    @Inject lateinit var preference: TrackingPreference

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                scope.launch {
                    // Kullanıcının kararı: açılışta ya da yeniden başlatmada izleme geri gelmez
                    preference.setEnabled(false)
                    controller.stop()
                    shutDown()
                }
                return START_NOT_STICKY
            }
            // Sistem servisi öldürüp geri getirdi (START_STICKY): kaldığı yerden sürdür
            null -> {
                goForeground(ble.state.value)
                scope.launch { if (!devices.resumeTracking()) shutDown() }
                return START_STICKY
            }
            ACTION_START -> {
                val target = intent.toTarget() ?: return START_NOT_STICKY.also { stopSelf() }
                // İzleme zaten sürüyorsa (açılış, ayar değişikliği) bildirim gerçek durumu göstersin
                goForeground(if (observing) ble.state.value else BleConnectionState.Connecting(target.address))
                observe()
                scope.launch {
                    if (!controller.start(target)) shutDown()
                }
            }
        }
        // Sistem öldürürse servis boş niyetle geri gelir ve izlemeyi sürdürür (İş 7.5)
        return START_STICKY
    }

    private fun observe() {
        if (observing) return
        observing = true
        scope.launch {
            ble.state.collect { notify(it) }
        }
        scope.launch {
            // Çıkışta izleme durur (İş 7.1); oturum düşünce de
            session.session.first { it is Session.SignedOut }
            controller.stop()
            shutDown()
        }
        scope.launch {
            // İzleme başladıktan sonra biterse (durduruldu, bağlanamadı) servis de kapanır
            controller.state.first { it is TrackingState.Active }
            controller.state.first { it !is TrackingState.Active }
            shutDown()
        }
    }

    private fun goForeground(state: BleConnectionState) {
        ensureChannel(this)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(state),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
    }

    private fun notify(state: BleConnectionState) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(state))
    }

    private fun notification(state: BleConnectionState): Notification {
        val text = when (state) {
            is BleConnectionState.Streaming -> R.string.tracking_notification_streaming
            is BleConnectionState.Connecting, is BleConnectionState.Connected -> R.string.tracking_notification_connecting
            is BleConnectionState.Reconnecting -> R.string.tracking_notification_reconnecting
            else -> R.string.tracking_notification_disconnected
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, KilyaForegroundService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bluetooth_searching)
            .setContentTitle(getString(R.string.tracking_notification_title))
            .setContentText(getString(text))
            .setContentIntent(open)
            .addAction(0, getString(R.string.tracking_stop), stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun shutDown() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START = "app.kilya.tracking.START"
        private const val ACTION_STOP = "app.kilya.tracking.STOP"
        private const val EXTRA_DEVICE_ID = "deviceId"
        private const val EXTRA_ADDRESS = "address"
        private const val EXTRA_PERIOD_MS = "periodMs"
        private const val EXTRA_THRESHOLD = "thresholdDeg"
        private const val EXTRA_HOLD = "holdSeconds"
        private const val EXTRA_VIBRATION = "vibrationMode"
        private const val CHANNEL_ID = "tracking"
        private const val NOTIFICATION_ID = 1

        /** Arayüzden (ön plandayken) çağrılır; Android 12+ arka plandan ön plan servisi başlatmaz. */
        fun start(context: Context, target: TrackingTarget) {
            val intent = Intent(context, KilyaForegroundService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_DEVICE_ID, target.deviceId)
                .putExtra(EXTRA_ADDRESS, target.address)
                .putExtra(EXTRA_PERIOD_MS, target.periodMs)
                .putExtra(EXTRA_THRESHOLD, target.thresholdDeg)
                .putExtra(EXTRA_HOLD, target.holdSeconds)
                .putExtra(EXTRA_VIBRATION, target.vibrationMode.name)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, KilyaForegroundService::class.java).setAction(ACTION_STOP))
        }

        private fun Intent.toTarget(): TrackingTarget? {
            val deviceId = getStringExtra(EXTRA_DEVICE_ID) ?: return null
            val address = getStringExtra(EXTRA_ADDRESS) ?: return null
            return TrackingTarget(
                deviceId = deviceId,
                address = address,
                periodMs = getIntExtra(EXTRA_PERIOD_MS, TrackingTarget(deviceId, address).periodMs),
                thresholdDeg = getDoubleExtra(EXTRA_THRESHOLD, TrackingTarget.DEFAULT_THRESHOLD_DEG),
                holdSeconds = getIntExtra(EXTRA_HOLD, TrackingTarget.DEFAULT_HOLD_SECONDS),
                vibrationMode = getStringExtra(EXTRA_VIBRATION)?.let { runCatching { VibrationMode.valueOf(it) }.getOrNull() }
                    ?: VibrationMode.SOFT,
            )
        }

        private fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.tracking_channel_name), NotificationManager.IMPORTANCE_LOW),
            )
        }
    }
}
