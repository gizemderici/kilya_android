package app.kilya.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.GoalType
import app.kilya.domain.model.WeeklyStat
import app.kilya.domain.repository.PostureRepository
import app.kilya.domain.repository.StatsRepository
import app.kilya.domain.repository.UserRepository
import app.kilya.domain.stats.DayDetail
import app.kilya.domain.stats.DayPoint
import app.kilya.domain.stats.StatsRange
import app.kilya.domain.stats.StatsSummary
import app.kilya.domain.stats.dayPoints
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class StatsTab { DAILY, WEEKLY }

data class StatsState(
    val loading: Boolean = true,
    /** Veri ekranda dururken yeniden çekiliyor (geri dönüş ya da aşağı çekme). */
    val refreshing: Boolean = false,
    val tab: StatsTab = StatsTab.DAILY,
    val range: StatsRange = StatsRange.WEEK,
    val days: List<DayPoint> = emptyList(),
    val summary: StatsSummary? = null,
    val weeks: List<WeeklyStat> = emptyList(),
    /** Duruş hedefi (dk); grafikte hedef çizgisi. Hedef yoksa `null`. */
    val goalMinutes: Int? = null,
    val error: AppError? = null,
    /** Dakika ayrıntısı gösterilen gün (İş 10.2); ilk yüklemeye kadar `null`. */
    val detailDate: LocalDate? = null,
    val detail: DayDetail? = null,
    val detailLoading: Boolean = false,
    val detailError: Boolean = false,
) {
    /** Ayrıntıda geri/ileri gidilebilir mi: seçili aralığın içinde, bugüne kadar. */
    val canGoBack: Boolean get() = detailDate != null && days.isNotEmpty() && detailDate > days.first().date
    val canGoForward: Boolean get() = detailDate != null && days.isNotEmpty() && detailDate < days.last().date
}

/** İstatistikler (İş 10.1): günlük aralık, 8 haftalık özet ve bir günün dakikaları (İş 10.2). */
@HiltViewModel
class StatsViewModel @Inject constructor(
    private val stats: StatsRepository,
    private val posture: PostureRepository,
    private val users: UserRepository,
    private val session: SessionManager,
    private val clock: AppClock,
) : ViewModel() {

    private val _state = MutableStateFlow(StatsState())
    val state: StateFlow<StatsState> = _state.asStateFlow()
    private var detailJob: Job? = null
    private var shown = false
    /** Son yüklemedeki "bugün"; gece yarısı geçince ayrıntının yeni güne kayması için. */
    private var lastToday: LocalDate? = null

    init {
        load()
        viewModelScope.launch {
            val goal = (users.getGoals() as? AppResult.Ok)?.value?.firstOrNull { it.type == GoalType.POSTURE }
            _state.update { it.copy(goalMinutes = goal?.dailyTargetMinutes) }
        }
    }

    fun selectTab(tab: StatsTab) = _state.update { it.copy(tab = tab) }

    fun selectRange(range: StatsRange) {
        if (range == _state.value.range) return
        _state.update { it.copy(range = range) }
        load()
    }

    /**
     * Ekran her görününce çağrılır. İlk açılışta `init` zaten yükledi; sonrakilerde
     * (başka sekmeden ya da arka plandan dönüş) yeni gönderilen dakikalar görünsün.
     */
    fun onShown() {
        if (shown) refresh() else shown = true
    }

    /** Ekrandaki veriyi silmeden yeniden çek (aşağı çekince de). */
    fun refresh() {
        val s = _state.value
        if (s.loading || s.refreshing) return
        load(silent = true)
    }

    fun load(silent: Boolean = false) {
        val range = _state.value.range
        _state.update { if (silent) it.copy(refreshing = true, error = null) else it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val today = clock.now().atZone(zone()).toLocalDate()
            val dates = range.dates(today)
            // Kullanıcı bugündeyken gün değiştiyse yeni güne geç; başka bir güne gittiyse
            // o gün korunur. Aralığın dışında kaldıysa (aralık kısaldı) bugüne dön.
            val selected = _state.value.detailDate?.takeIf { it != lastToday }
            val detailDate = selected?.takeIf { it in dates } ?: today
            lastToday = today
            loadDetail(detailDate)
            val previous = dates.start.minusDays(range.days.toLong())..dates.start.minusDays(1)

            val weekly = async { stats.weekly(WEEKS) }
            val prev = async { stats.daily(previous.start, previous.endInclusive) }
            when (val r = stats.daily(dates.start, dates.endInclusive)) {
                is AppResult.Ok -> {
                    val prevDays = (prev.await() as? AppResult.Ok)?.value.orEmpty()
                    _state.update {
                        it.copy(days = dayPoints(dates, r.value), summary = StatsSummary.of(r.value, prevDays))
                    }
                }
                is AppResult.Err -> _state.update { it.copy(error = r.error) }
            }
            (weekly.await() as? AppResult.Ok)?.let { ok -> _state.update { it.copy(weeks = ok.value) } }
            _state.update { it.copy(loading = false, refreshing = false) }
        }
    }

    /** Ayrıntıda önceki (-1) ya da sonraki (+1) gün. */
    fun shiftDetail(days: Long) {
        val s = _state.value
        if (days < 0 && !s.canGoBack || days > 0 && !s.canGoForward) return
        s.detailDate?.let { loadDetail(it.plusDays(days)) }
    }

    fun retryDetail() {
        _state.value.detailDate?.let(::loadDetail)
    }

    private fun loadDetail(date: LocalDate) {
        detailJob?.cancel()
        _state.update { it.copy(detailDate = date, detailLoading = true, detailError = false, detail = it.detail?.takeIf { d -> d.date == date }) }
        detailJob = viewModelScope.launch {
            val zone = zone()
            val parts = DayDetail.windows(date, zone).map { (from, to) -> async { posture.getMinutes(from, to) } }.awaitAll()
            if (parts.any { it !is AppResult.Ok }) {
                _state.update { it.copy(detailLoading = false, detailError = true) }
                return@launch
            }
            val minutes = parts.flatMap { (it as AppResult.Ok).value }
            _state.update { it.copy(detail = DayDetail.of(date, zone, minutes), detailLoading = false) }
        }
    }

    /** Gün kullanıcının saat dilimine göre; sunucu da öyle hesaplıyor. */
    private fun zone(): ZoneId = (session.session.value as? Session.SignedIn)?.user?.timezone
        ?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()

    private companion object {
        const val WEEKS = 8
    }
}
