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
import app.kilya.domain.repository.StatsRepository
import app.kilya.domain.repository.UserRepository
import app.kilya.domain.stats.DayPoint
import app.kilya.domain.stats.StatsRange
import app.kilya.domain.stats.StatsSummary
import app.kilya.domain.stats.dayPoints
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class StatsTab { DAILY, WEEKLY }

data class StatsState(
    val loading: Boolean = true,
    val tab: StatsTab = StatsTab.DAILY,
    val range: StatsRange = StatsRange.WEEK,
    val days: List<DayPoint> = emptyList(),
    val summary: StatsSummary? = null,
    val weeks: List<WeeklyStat> = emptyList(),
    /** Duruş hedefi (dk); grafikte hedef çizgisi. Hedef yoksa `null`. */
    val goalMinutes: Int? = null,
    val error: AppError? = null,
)

/** İstatistikler (İş 10.1): günlük aralık ve 8 haftalık özet. */
@HiltViewModel
class StatsViewModel @Inject constructor(
    private val stats: StatsRepository,
    private val users: UserRepository,
    private val session: SessionManager,
    private val clock: AppClock,
) : ViewModel() {

    private val _state = MutableStateFlow(StatsState())
    val state: StateFlow<StatsState> = _state.asStateFlow()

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

    fun load() {
        val range = _state.value.range
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            // Gün kullanıcının saat dilimine göre; sunucu da öyle hesaplıyor
            val zone = (session.session.value as? Session.SignedIn)?.user?.timezone
                ?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
            val today = clock.now().atZone(zone).toLocalDate()
            val dates = range.dates(today)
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
            _state.update { it.copy(loading = false) }
        }
    }

    private companion object {
        const val WEEKS = 8
    }
}
