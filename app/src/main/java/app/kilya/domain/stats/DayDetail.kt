package app.kilya.domain.stats

import app.kilya.domain.model.StoredPostureMinute
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** Günün bir dakikası (İş 10.2): gece yarısından bu yana dakika, skor, iyi mi. */
data class MinutePoint(val minuteOfDay: Int, val score: Int, val good: Boolean)

/**
 * Bir günün dakika ayrıntısı (`GET /posture/minutes`). Dakikası olmayan zaman
 * cihazın takılı olmadığı zaman; grafikte boşluk.
 */
data class DayDetail(
    val date: LocalDate,
    val points: List<MinutePoint>,
    /** Günün dakika sayısı; yaz saati geçişinde 1380 ya da 1500 olabilir. */
    val dayMinutes: Int,
    /**
     * Takılı süre, ölçülen saniyelerden (iyi + kötü), sunucunun günlük istatistiğiyle
     * aynı. Dakika kaydı sayısı değil: kısmen dolu dakikalar süreyi şişirir, oran tutmaz.
     */
    val wearMinutes: Int,
    val goodMinutes: Int,
    /** İyi duruş oranı (%), saniyelerden (yuvarlanmış dakikalardan değil); veri yoksa `null`. */
    val goodPercent: Int?,
) {

    companion object {
        /**
         * Sunucu dakikalarını güne yerleştirir. İki cihaz aynı dakikayı göndermişse
         * daha çok saniyesi olan alınır (kullanıcı aynı anda iki cihaz takmaz).
         */
        fun of(date: LocalDate, zone: ZoneId, minutes: List<StoredPostureMinute>): DayDetail {
            val start = date.atStartOfDay(zone).toInstant()
            val end = date.plusDays(1).atStartOfDay(zone).toInstant()
            val dayMinutes = Duration.between(start, end).toMinutes().toInt()
            val chosen = minutes.map { it.minute }
                .filter { it.minuteStart >= start && it.minuteStart < end }
                .groupBy { it.minuteStart }
                .map { (_, same) -> same.maxBy { it.goodSeconds + it.badSeconds } }
                .sortedBy { it.minuteStart }
            val goodSeconds = chosen.sumOf { it.goodSeconds }
            val wornSeconds = chosen.sumOf { it.goodSeconds + it.badSeconds }
            return DayDetail(
                date = date,
                points = chosen.map {
                    MinutePoint(
                        minuteOfDay = Duration.between(start, it.minuteStart).toMinutes().toInt(),
                        score = it.score,
                        good = it.goodSeconds >= it.badSeconds,
                    )
                },
                dayMinutes = dayMinutes,
                wearMinutes = (wornSeconds / 60.0).roundToInt(),
                goodMinutes = (goodSeconds / 60.0).roundToInt(),
                goodPercent = if (wornSeconds == 0) null else (goodSeconds * 100.0 / wornSeconds).roundToInt(),
            )
        }

        /**
         * Günün istek aralıkları. Sunucu en fazla 24 saat kabul ediyor; yaz saatine
         * geçilen 25 saatlik gün iki istekle alınır.
         */
        fun windows(date: LocalDate, zone: ZoneId): List<Pair<Instant, Instant>> {
            val start = date.atStartOfDay(zone).toInstant()
            val end = date.plusDays(1).atStartOfDay(zone).toInstant()
            val max = Duration.ofHours(24)
            return generateSequence(start) { it.plus(max) }
                .takeWhile { it < end }
                .map { it to minOf(it.plus(max), end) }
                .toList()
        }
    }
}
