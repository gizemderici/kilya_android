package app.kilya.data.fall

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.kilya.MainActivity
import app.kilya.R
import app.kilya.core.di.ApplicationScope
import app.kilya.data.ble.BleClient
import app.kilya.data.ble.BleSample
import app.kilya.data.ble.protocol.OrientPacket
import app.kilya.data.ble.protocol.RawPacket
import app.kilya.data.tracking.TrackingController
import app.kilya.data.tracking.TrackingState
import app.kilya.domain.fall.FallDetector
import app.kilya.domain.fall.FallSample
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.FallStatus
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * İzleme sürerken ve kullanıcı açtıysa örnekleri [FallDetector]'a verir (Aşama 13).
 * Duruş hattından ayrı: izleme kodu düşmeyi bilmez, algılama kapalıyken hiç çalışmaz.
 */
@Singleton
class FallMonitor @Inject constructor(
    private val ble: BleClient,
    private val tracking: TrackingController,
    private val preferences: FallPreferences,
    private val recorder: FallRecorder,
    private val clock: AppClock,
    @ApplicationScope private val scope: CoroutineScope,
) {
    /** Uygulama açılışında bir kez. */
    fun start() {
        scope.launch {
            combine(tracking.state, preferences.enabled) { s, on -> (s as? TrackingState.Active)?.target?.deviceId?.takeIf { on } }
                .distinctUntilChanged()
                .collectLatest { deviceId -> if (deviceId != null) watch(deviceId) }
        }
    }

    private suspend fun watch(deviceId: String) {
        val detector = FallDetector()
        var lastMs: Long? = null
        ble.samples.collect { sample ->
            val s = sample.toFallSample() ?: return@collect
            // Örnek arası boşluk (bağlantı koptu): öncesiyle sonrası karşılaştırılamaz
            if (lastMs?.let { s.timeMs - it > MAX_GAP_MS } == true) detector.reset()
            lastMs = s.timeMs
            val detection = detector.onSample(s) ?: return@collect
            val agoMs = clock.elapsedNanos() / 1_000_000 - detection.atMs
            Timber.i("Düşme algılandı (güven %.2f)", detection.confidence)
            recorder.record(deviceId, clock.now().minusMillis(agoMs.coerceAtLeast(0)), detection.confidence)
        }
    }

    private fun BleSample.toFallSample(): FallSample? = when (val p = packet) {
        is OrientPacket -> FallSample(receivedAtNanos / 1_000_000, p.ax, p.ay, p.az, p.moving)
        is RawPacket -> FallSample(receivedAtNanos / 1_000_000, p.ax, p.ay, p.az, p.moving)
    }

    private companion object {
        const val MAX_GAP_MS = 5_000L
    }
}

/** Yüksek öncelikli, sesli bildirim; "Evet" / "Yanlış alarm" düğmeleriyle. */
@Singleton
class AndroidFallNotifier @Inject constructor(@ApplicationContext private val context: Context) : FallNotifier {

    override fun show(event: LocalFall) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.fall_channel_name), NotificationManager.IMPORTANCE_HIGH),
            )
        }
        val open = PendingIntent.getActivity(context, 3, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_error_outline)
            .setContentTitle(context.getString(R.string.fall_notif_title))
            .setContentText(context.getString(R.string.fall_notif_body))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.fall_notif_body)))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, context.getString(R.string.fall_answer_yes), answerIntent(event.clientEventId, FallStatus.CONFIRMED))
            .addAction(0, context.getString(R.string.fall_answer_no), answerIntent(event.clientEventId, FallStatus.DISMISSED))
            .build()
        manager.notify(event.clientEventId, NOTIFICATION_ID, notification)
    }

    override fun cancel(clientEventId: String) {
        context.getSystemService(NotificationManager::class.java).cancel(clientEventId, NOTIFICATION_ID)
    }

    private fun answerIntent(id: String, status: FallStatus): PendingIntent {
        val intent = Intent(context, FallResponseReceiver::class.java)
            .setAction(FallResponseReceiver.ACTION)
            .putExtra(FallResponseReceiver.EXTRA_ID, id)
            .putExtra(FallResponseReceiver.EXTRA_STATUS, status.name)
        // Her olay ve yanıt için ayrı istek kodu: aksi hâlde bir önceki olayın niyeti kullanılır
        return PendingIntent.getBroadcast(context, (id + status.name).hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        const val CHANNEL_ID = "fall-alerts"
        private const val NOTIFICATION_ID = 3
    }
}

/** Bildirimdeki yanıt düğmeleri. */
@AndroidEntryPoint
class FallResponseReceiver : BroadcastReceiver() {

    @Inject lateinit var recorder: FallRecorder
    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val status = intent.getStringExtra(EXTRA_STATUS)?.let { runCatching { FallStatus.valueOf(it) }.getOrNull() } ?: return
        val pending = goAsync()
        scope.launch {
            try {
                recorder.answer(id, status)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION = "app.kilya.FALL_ANSWER"
        const val EXTRA_ID = "id"
        const val EXTRA_STATUS = "status"
    }
}
