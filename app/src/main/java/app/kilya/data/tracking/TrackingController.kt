package app.kilya.data.tracking

import app.kilya.core.di.ApplicationScope
import app.kilya.data.alert.AlertPreferences
import app.kilya.data.alert.AlertSink
import app.kilya.data.ble.BleClient
import app.kilya.data.ble.BleConnectionState
import app.kilya.data.ble.BleError
import app.kilya.data.ble.BleResult
import app.kilya.data.ble.protocol.KilyaProtocol
import app.kilya.data.fuzzy.FuzzySource
import app.kilya.data.local.PostureStore
import app.kilya.data.posture.PostureTracker
import app.kilya.data.sync.SyncScheduler
import app.kilya.domain.alert.AlertRule
import app.kilya.domain.alert.AlertSettings
import app.kilya.domain.alert.QuietHours
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.VibrationMode
import app.kilya.domain.posture.ClassifiedSample
import app.kilya.domain.posture.Orientation
import app.kilya.domain.posture.PostureEngine
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/** Neyin izleneceği: sunucudaki cihaz kimliği, BLE adresi ve cihaz ayarları. */
data class TrackingTarget(
    val deviceId: String,
    val address: String,
    val periodMs: Int = KilyaProtocol.DEFAULT_PERIOD_MS,
    val thresholdDeg: Double = DEFAULT_THRESHOLD_DEG,
    val orientation: Orientation = Orientation.IDENTITY,
    /** Kötü duruş bu kadar saniye sürerse uyarı (İş 11.1). */
    val holdSeconds: Int = DEFAULT_HOLD_SECONDS,
    val vibrationMode: VibrationMode = VibrationMode.SOFT,
) {
    companion object {
        /** Sunucudaki varsayılanlar (`angleThresholdDeg`, `holdSeconds`). */
        const val DEFAULT_THRESHOLD_DEG = 20.0
        const val DEFAULT_HOLD_SECONDS = 5
    }
}

sealed interface TrackingState {
    data object Idle : TrackingState
    data class Active(val target: TrackingTarget) : TrackingState
    data class Failed(val reason: BleError) : TrackingState
}

/**
 * Duruş izlemenin sahibi (İş 7.1): bağlanır, akışı başlatır, örnekleri
 * [PostureTracker]'a verir, dakikaları Room'a yazar. Ön plan servisi bunu
 * başlatıp durdurur; arayüz yalnızca [state] ve [live]'ı gözlemler.
 *
 * Bağlantı koparsa kısmi dakika yazılır; cihaz yeniden bağlanınca (akış kapalı
 * gelir) akış yeniden başlatılır. Yeniden bağlanmanın kendisi BLE istemcisinde
 * (İş 5.7).
 */
@Singleton
class TrackingController @Inject constructor(
    private val ble: BleClient,
    private val store: PostureStore,
    private val scheduler: SyncScheduler,
    private val clock: AppClock,
    private val alerts: AlertSink,
    private val alertPreferences: AlertPreferences,
    @ApplicationScope private val scope: CoroutineScope,
    /** Kas katılımı (Ek C #40); θmax ölçülmediyse boş. */
    private val fuzzy: FuzzySource = FuzzySource.NONE,
) {
    private val _state = MutableStateFlow<TrackingState>(TrackingState.Idle)
    val state: StateFlow<TrackingState> = _state.asStateFlow()

    private val _live = MutableStateFlow<ClassifiedSample?>(null)
    /** Son örneğin hükmü: anlık duruş ve "önce kalibre et" uyarısı için (Aşama 9). */
    val live: StateFlow<ClassifiedSample?> = _live.asStateFlow()

    private val lock = Mutex()
    private var jobs: List<Job> = emptyList()
    private var tracker: PostureTracker? = null
    @Volatile private var nightQuiet = true

    suspend fun start(target: TrackingTarget): Boolean = lock.withLock {
        val current = _state.value
        if (current is TrackingState.Active && current.target == target) return true
        // Ayar değişikliğinde izleme sürerken yeniden başlıyor: arada "boşta" görünmesin, yoksa
        // ön plan servisi izlemenin bittiğini sanıp kapanır ve bu başlatmayı yarıda keser
        stopLocked(publishIdle = current !is TrackingState.Active)

        val t = PostureTracker(
            engine = PostureEngine(target.thresholdDeg, target.periodMs, target.orientation),
            clock = clock,
            onMinute = { minute ->
                store.save(target.deviceId, minute)
                scheduler.onMinuteSaved()
            },
        )
        tracker = t
        val rule = AlertRule(AlertSettings(target.holdSeconds, target.vibrationMode))
        _state.value = TrackingState.Active(target)
        jobs = listOf(
            scope.launch {
                ble.samples.collect { sample ->
                    lock.withLock {
                        t.onSample(sample)
                        val last = t.last ?: return@withLock
                        val now = clock.now()
                        val quiet = nightQuiet && QuietHours.NIGHT.contains(now.atZone(ZoneId.systemDefault()).toLocalTime())
                        if (rule.onSample(last.state, last.seconds, now, quiet)) {
                            alerts.alert(target.vibrationMode)
                            t.recordAlert()
                        }
                    }
                    _live.value = t.last
                }
            },
            scope.launch { watchConnection(target, t, rule) },
            scope.launch { alertPreferences.nightQuiet.collect { nightQuiet = it } },
            // θmax ölçülünce ya da değişince izleme durmadan yeni model devreye girer
            scope.launch { fuzzy.pipelines().collect { p -> lock.withLock { t.fuzzy = p } } },
        )
        // Akışı bağlantı izleyicisi başlatır (bağlı durum görülünce)
        when (ble.state.value) {
            // Akış eski ayarla açık (ör. ölçüm aralığı değişti): durdur, izleyici yeni ayarla başlatır
            is BleConnectionState.Streaming -> ble.stopStream()
            is BleConnectionState.Connected -> Unit
            else -> (ble.connect(target.address) as? BleResult.Err)?.let { return fail(it.error) }
        }
        true
    }

    suspend fun stop() = lock.withLock {
        stopLocked()
        if (isConnected(ble.state.value)) {
            ble.stopStream()
            ble.disconnect()
        }
    }

    /** Akış durunca kısmi dakikayı yaz; yeniden bağlanınca akışı yeniden başlat. */
    private suspend fun watchConnection(target: TrackingTarget, t: PostureTracker, rule: AlertRule) {
        var wasStreaming = false
        ble.state.collect { s ->
            val streaming = s is BleConnectionState.Streaming
            if (wasStreaming && !streaming) {
                Timber.i("Akış durdu (%s): kısmi dakika yazılıyor", s)
                lock.withLock {
                    t.stop()
                    rule.reset()
                }
                _live.value = null
            }
            if (s is BleConnectionState.Connected && _state.value is TrackingState.Active) {
                (ble.startStream(target.periodMs) as? BleResult.Err)?.let { Timber.w("Akış yeniden başlamadı: %s", it.error) }
            }
            wasStreaming = streaming
        }
    }

    private suspend fun stopLocked(publishIdle: Boolean = true) {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        tracker?.stop()
        tracker = null
        _live.value = null
        if (publishIdle) _state.value = TrackingState.Idle
    }

    private suspend fun fail(error: BleError): Boolean {
        stopLocked()
        _state.value = TrackingState.Failed(error)
        return false
    }

    private fun isConnected(s: BleConnectionState) =
        s is BleConnectionState.Connected || s is BleConnectionState.Streaming
}
