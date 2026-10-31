package app.kilya.data.local

import androidx.room.withTransaction
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.posture.MinuteAggregator
import app.kilya.domain.posture.ScoreCalculator
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

/**
 * Dakikaların yerel deposu; senkron ([app.kilya.data.sync.PostureSync]) bu
 * arayüzle çalışır, testte sahtesi verilir.
 */
interface PostureStore {
    /** Dakikayı yazar; aynı dakika varsa birleştirir ([MinuteMerge]). */
    suspend fun save(deviceId: String, minute: PostureMinute)

    suspend fun pendingCounts(): Map<String, Int>

    /** Toplam bekleyen dakika sayısı; yazma ve gönderimde değişir. */
    fun observePendingCount(): Flow<Int>

    /** En eskiden yeniye, [notBefore]..[notAfter] arasında en fazla [limit] bekleyen dakika. */
    suspend fun pending(deviceId: String, notBefore: Instant, notAfter: Instant, limit: Int): List<PostureMinute>

    /** Tüm cihazların [from]..[to) aralığında gönderilmemiş dakikaları. */
    suspend fun pendingBetween(from: Instant, to: Instant): List<PostureMinute>

    suspend fun mark(deviceId: String, minuteStarts: List<Instant>, state: SyncState, at: Instant)

    /** [before]'dan eski bekleyenleri "süresi doldu" yapar; kaç satır. */
    suspend fun expireOlderThan(before: Instant): Int

    suspend fun deleteFinishedBefore(before: Instant): Int
}

/**
 * Aynı dakikanın iki parçası: bağlantı dakika ortasında kopup geri gelirse
 * toplayıcı aynı dakika için ikinci bir kısmi satır üretir. Üzerine yazmak ilk
 * parçayı silerdi; süreler toplanır, açılar süreyle ağırlıklı birleşir.
 */
object MinuteMerge {
    fun merge(a: PostureMinute, b: PostureMinute, scores: ScoreCalculator = ScoreCalculator.GOOD_RATIO): PostureMinute {
        require(a.minuteStart == b.minuteStart) { "farklı dakikalar birleştirilemez" }
        val wa = (a.goodSeconds + a.badSeconds).toDouble()
        val wb = (b.goodSeconds + b.badSeconds).toDouble()
        val (good, bad) = MinuteAggregator.roundSeconds(
            (a.goodSeconds + b.goodSeconds).toDouble(),
            (a.badSeconds + b.badSeconds).toDouble(),
        )
        val w = (wa + wb).coerceAtLeast(1.0)
        val ra = Math.toRadians(a.avgRoll)
        val rb = Math.toRadians(b.avgRoll)
        val roll = Math.toDegrees(atan2(sin(ra) * wa + sin(rb) * wb, cos(ra) * wa + cos(rb) * wb))
        return a.copy(
            goodSeconds = good,
            badSeconds = bad,
            avgPitch = MinuteAggregator.round2((a.avgPitch * wa + b.avgPitch * wb) / w),
            avgRoll = MinuteAggregator.round2(roll),
            score = scores.score(good, bad) ?: a.score,
            vibrationCount = listOfNotNull(a.vibrationCount, b.vibrationCount).takeIf { it.isNotEmpty() }?.sum()?.coerceAtMost(60),
        )
    }
}

internal fun PostureMinute.toEntity(deviceId: String) = PostureMinuteEntity(
    deviceId = deviceId,
    minuteStart = minuteStart,
    goodSeconds = goodSeconds,
    badSeconds = badSeconds,
    avgPitch = avgPitch,
    avgRoll = avgRoll,
    score = score,
    vibrationCount = vibrationCount,
    regionLoadsJson = regionLoads?.let { Json.encodeToString(it) },
)

internal fun PostureMinuteEntity.toDomain() = PostureMinute(
    minuteStart = minuteStart,
    goodSeconds = goodSeconds,
    badSeconds = badSeconds,
    avgPitch = avgPitch,
    avgRoll = avgRoll,
    score = score,
    vibrationCount = vibrationCount,
    regionLoads = regionLoadsJson?.let { Json.decodeFromString<Map<String, Double>>(it) },
)

@Singleton
class RoomPostureStore @Inject constructor(private val db: KilyaDatabase) : PostureStore {
    private val dao = db.postureMinutes()

    override suspend fun save(deviceId: String, minute: PostureMinute) = db.withTransaction {
        val existing = dao.find(deviceId, minute.minuteStart)
        when {
            existing == null -> dao.insert(minute.toEntity(deviceId))
            // Gönderilmemişse birleştir; gönderildiyse sunucu ikinciyi kopya sayar,
            // ikinci parça kaybolur (Ek C #27)
            existing.syncState == SyncState.PENDING ->
                dao.update(MinuteMerge.merge(existing.toDomain(), minute).toEntity(deviceId))
            else -> Unit
        }
    }

    override suspend fun pendingCounts(): Map<String, Int> = dao.pendingCounts().associate { it.deviceId to it.count }

    override fun observePendingCount(): Flow<Int> = dao.observePendingCount()

    override suspend fun pending(deviceId: String, notBefore: Instant, notAfter: Instant, limit: Int) =
        dao.pending(deviceId, notBefore, notAfter, limit).map { it.toDomain() }

    override suspend fun pendingBetween(from: Instant, to: Instant) = dao.pendingBetween(from, to).map { it.toDomain() }

    override suspend fun mark(deviceId: String, minuteStarts: List<Instant>, state: SyncState, at: Instant) {
        // SQLite parametre sınırına takılmamak için parçalı
        minuteStarts.chunked(500).forEach { dao.setState(deviceId, it, state, at) }
    }

    override suspend fun expireOlderThan(before: Instant) = dao.expireOlderThan(before)

    override suspend fun deleteFinishedBefore(before: Instant) = dao.deleteFinishedBefore(before)
}
