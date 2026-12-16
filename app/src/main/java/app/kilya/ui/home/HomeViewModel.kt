package app.kilya.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilya.data.ble.BleClient
import app.kilya.data.ble.BleConnectionState
import app.kilya.data.device.DeviceManager
import app.kilya.data.local.CachedToday
import app.kilya.data.local.PostureStore
import app.kilya.data.local.TodayStore
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import app.kilya.data.sync.PostureSync
import app.kilya.data.sync.SyncOutcome
import app.kilya.data.tracking.TrackingController
import app.kilya.data.tracking.TrackingState
import app.kilya.domain.home.GroupLoad
import app.kilya.domain.home.ProvisionalToday
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.Recommendation
import app.kilya.domain.model.TodayStats
import app.kilya.domain.posture.IgnoreReason
import app.kilya.domain.posture.PostureState
import app.kilya.domain.repository.DeviceRepository
import app.kilya.domain.repository.StatsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import app.kilya.domain.model.Gender
import app.kilya.ui.components.CharacterPose
import kotlinx.coroutines.flow.map
import app.kilya.data.ble.BluetoothPower
import app.kilya.data.ble.BleError
import app.kilya.domain.posture.ClassifiedSample
import app.kilya.data.ble.BleEnvironment
import app.kilya.ui.components.PoseSelector

/** Ana ekranın tek seferde göstermesi gereken her şey (İş 9.1–9.4). */
data class HomeState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val displayName: String? = null,
    val today: TodayStats? = null,
    /** Bugünün gönderilmemiş dakikalarıyla geçici değer; varsa ekranda "eşitlenmedi". */
    val provisional: ProvisionalToday? = null,
    val groups: List<GroupLoad> = emptyList(),
    /** Bölge kimliği → günün ortalama katılımı; vücut haritası için (Ek C #40). */
    val regionLoads: Map<String, Double> = emptyMap(),
    val recommendations: List<Recommendation> = emptyList(),
    /** Sunucudan son başarılı alış zamanı (önbellekten gelebilir). */
    val lastSyncedAt: Instant? = null,
    val hasDevice: Boolean? = null,
    val problem: HomeProblem? = null,
) {
    val score: Int? get() = provisional?.score ?: today?.score
    val hasData: Boolean get() = score != null
}

/** Ekranda bir mesaj ve sonraki adımla gösterilen durum (İş 9.4). */
enum class HomeProblem { OFFLINE, CONSENT_REQUIRED, SERVER }

/** Şu anki duruş, cihazdan anlık (İş 9.1). */
enum class LiveStatus { NOT_TRACKING, BLUETOOTH_OFF, PERMISSION_MISSING, CONNECTING, RECONNECTING, WAITING, GOOD, BAD, MOVING, NEEDS_CALIBRATION }

/**
 * Anlık durum. Bluetooth kapalıysa (izleme başlayamadı ya da bağlantı bu yüzden
 * koptu) sebep açıkça söylenir; Bluetooth açılınca izleme kendiliğinden döner.
 */
internal fun liveStatusOf(
    tracking: TrackingState,
    ble: BleConnectionState,
    sample: ClassifiedSample?,
    bluetoothOn: Boolean,
    permissionsOk: Boolean = true,
): LiveStatus = when {
    !bluetoothOn && ble !is BleConnectionState.Streaming -> LiveStatus.BLUETOOTH_OFF
    tracking is TrackingState.Failed && tracking.reason == BleError.BluetoothOff -> LiveStatus.BLUETOOTH_OFF
    // İzin yokken "yeniden bağlan" işe yaramaz; sebep söylenir
    !permissionsOk && ble !is BleConnectionState.Streaming -> LiveStatus.PERMISSION_MISSING
    tracking is TrackingState.Failed && tracking.reason == BleError.PermissionDenied -> LiveStatus.PERMISSION_MISSING
    tracking !is TrackingState.Active -> LiveStatus.NOT_TRACKING
    ble is BleConnectionState.Reconnecting -> LiveStatus.RECONNECTING
    ble !is BleConnectionState.Streaming -> LiveStatus.CONNECTING
    sample == null -> LiveStatus.WAITING
    sample.ignoreReason == IgnoreReason.NOT_CALIBRATED -> LiveStatus.NEEDS_CALIBRATION
    sample.ignoreReason == IgnoreReason.MOVING -> LiveStatus.MOVING
    sample.state == PostureState.BAD -> LiveStatus.BAD
    sample.state == PostureState.GOOD -> LiveStatus.GOOD
    else -> LiveStatus.WAITING
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val stats: StatsRepository,
    private val devices: DeviceRepository,
    private val sync: PostureSync,
    private val store: PostureStore,
    private val cache: TodayStore,
    private val session: SessionManager,
    private val clock: AppClock,
    private val deviceManager: DeviceManager,
    tracking: TrackingController,
    ble: BleClient,
    bluetooth: BluetoothPower,
    private val bleEnv: BleEnvironment,
) : ViewModel() {

    /** Bluetooth izinleri; ekran her göründüğünde yenilenir (ayarlardan dönüş). */
    private val permissionsOk = MutableStateFlow(bleEnv.hasPermissions)

    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    val live: StateFlow<LiveStatus> = combine(tracking.state, ble.state, tracking.live, bluetooth.on, permissionsOk) { t, b, sample, on, perms ->
        liveStatusOf(t, b, sample, on, perms)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LiveStatus.NOT_TRACKING)

    /**
     * Duruş karakterinin pozu: anlık öne ve yana eğilmeye göre; hareket hâlinde de
     * (egzersiz) eğilmeyi gösterir. İzleme yoksa ya da kalibrasyonsuzken dik.
     */
    private val poseSelector = PoseSelector()

    val characterPose: StateFlow<CharacterPose> = combine(tracking.state, tracking.live) { t, sample ->
        val angles = sample?.angles
        if (t !is TrackingState.Active || angles == null || sample.ignoreReason == IgnoreReason.NOT_CALIBRATED) {
            poseSelector.reset()
            CharacterPose.UPRIGHT
        } else {
            // Gerçek açıya en yakın 3°'lik kare; sınırda titremesin
            poseSelector.next(angles.pitch, angles.roll)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CharacterPose.UPRIGHT)

    /** Karakterin kadın mı erkek mi olacağı (profil); profil değişince güncellenir. */
    val gender: StateFlow<Gender?> = session.session
        .map { (it as? Session.SignedIn)?.user?.gender }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val user get() = (session.session.value as? Session.SignedIn)?.user

    init {
        viewModelScope.launch {
            user?.let { u -> cache.load(u.id)?.let { show(it) } }
            refresh()
        }
        // Dakika yazıldıkça ya da gönderildikçe geçici değer güncellensin
        viewModelScope.launch {
            store.observePendingCount().drop(1).collect { updateProvisional() }
        }
    }

    /** Açılışta ve aşağı çekince: önce bekleyen veriyi gönder, sonra bugünü çek (İş 9.1). */
    fun refresh() {
        if (_state.value.refreshing) return
        _state.update { it.copy(refreshing = true, displayName = user?.displayName) }
        viewModelScope.launch {
            var problem: HomeProblem? = null
            when (sync.run()) {
                SyncOutcome.ConsentRequired -> problem = HomeProblem.CONSENT_REQUIRED
                else -> Unit
            }
            val recs = async { stats.recommendationsToday() }
            val deviceList = async { devices.list() }
            when (val r = stats.today()) {
                is AppResult.Ok -> {
                    val cached = CachedToday(r.value, clock.now())
                    user?.let { cache.save(it.id, cached) }
                    show(cached)
                }
                is AppResult.Err -> problem = problem ?: problemOf(r.error)
            }
            (recs.await() as? AppResult.Ok)?.let { ok -> _state.update { it.copy(recommendations = ok.value) } }
            (deviceList.await() as? AppResult.Ok)?.let { ok -> _state.update { it.copy(hasDevice = ok.value.isNotEmpty()) } }
            updateProvisional()
            _state.update { it.copy(loading = false, refreshing = false, problem = problem) }
        }
    }

    /** "Yeniden bağlan": kayıtlı cihazla izlemeyi başlatır. */
    fun startTracking() {
        viewModelScope.launch { deviceManager.startTracking() }
    }

    /** Ekran göründükçe: izin yeni verildiyse (ayarlardan dönüş) izleme kendiliğinden başlar. */
    fun onShown() {
        val before = permissionsOk.value
        permissionsOk.value = bleEnv.hasPermissions
        if (!before && permissionsOk.value) viewModelScope.launch { deviceManager.resumeTracking() }
    }

    private fun show(cached: CachedToday) = _state.update {
        it.copy(
            loading = false,
            today = cached.stats,
            groups = GroupLoad.from(cached.stats.regionLoads),
            regionLoads = cached.stats.regionLoads,
            lastSyncedAt = cached.fetchedAt,
        )
    }

    private suspend fun updateProvisional() {
        val zone = user?.timezone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
        val now = clock.now()
        val localDate = now.atZone(zone).toLocalDate()
        val pending = store.pendingBetween(localDate.atStartOfDay(zone).toInstant(), now.plusSeconds(60))
        // Önbellekte dünün özeti kaldıysa bugüne karıştırma
        _state.update { s -> s.copy(provisional = ProvisionalToday.combine(s.today?.takeIf { it.date == localDate }, pending)) }
    }

    private fun problemOf(error: AppError): HomeProblem = when (error) {
        AppError.Network -> HomeProblem.OFFLINE
        AppError.ConsentRequired -> HomeProblem.CONSENT_REQUIRED
        else -> HomeProblem.SERVER
    }

}
