package app.kilya.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.kilya.domain.model.GoalProgress
import app.kilya.domain.model.TodayStats
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Önbellekteki "bugün" ve ne zaman alındığı. */
data class CachedToday(val stats: TodayStats, val fetchedAt: Instant)

/**
 * Son `GET /stats/today` yanıtı (İş 8.5): çevrimdışıyken ana ekran boş kalmasın,
 * "Son güncelleme" etiketiyle gösterilsin. Kullanıcı kimliğiyle saklanır; başka
 * hesapla girilince eskisi gösterilmez.
 */
interface TodayStore {
    suspend fun load(userId: String): CachedToday?
    suspend fun save(userId: String, value: CachedToday)
    suspend fun clear()
}

private val Context.cacheDataStore: DataStore<Preferences> by preferencesDataStore(name = "kilya_cache")

@Singleton
class DataStoreTodayCache @Inject constructor(@ApplicationContext context: Context) : TodayStore {
    private val store = context.cacheDataStore
    private val key = stringPreferencesKey("today")

    override suspend fun load(userId: String): CachedToday? {
        val text = store.data.first()[key] ?: return null
        val entry = runCatching { Json.decodeFromString<Entry>(text) }.getOrNull() ?: return null
        return if (entry.userId == userId) entry.toCached() else null
    }

    override suspend fun save(userId: String, value: CachedToday) {
        store.edit { it[key] = Json.encodeToString(Entry.of(userId, value)) }
    }

    override suspend fun clear() {
        store.edit { it.remove(key) }
    }

    @Serializable
    private data class Entry(
        val userId: String,
        val fetchedAtMs: Long,
        val date: String,
        val score: Int?,
        val wearMinutes: Int,
        val goodRatio: Double?,
        val vibrationCount: Int,
        val goalTarget: Int?,
        val goalGood: Int?,
        val regionLoads: Map<String, Double>,
    ) {
        fun toCached() = CachedToday(
            stats = TodayStats(
                date = LocalDate.parse(date),
                score = score,
                wearMinutes = wearMinutes,
                goodRatio = goodRatio,
                vibrationCount = vibrationCount,
                goalProgress = if (goalTarget != null && goalGood != null) GoalProgress(goalTarget, goalGood) else null,
                regionLoads = regionLoads,
            ),
            fetchedAt = Instant.ofEpochMilli(fetchedAtMs),
        )

        companion object {
            fun of(userId: String, v: CachedToday) = Entry(
                userId = userId,
                fetchedAtMs = v.fetchedAt.toEpochMilli(),
                date = v.stats.date.toString(),
                score = v.stats.score,
                wearMinutes = v.stats.wearMinutes,
                goodRatio = v.stats.goodRatio,
                vibrationCount = v.stats.vibrationCount,
                goalTarget = v.stats.goalProgress?.targetMinutes,
                goalGood = v.stats.goalProgress?.goodMinutes,
                regionLoads = v.stats.regionLoads,
            )
        }
    }
}
