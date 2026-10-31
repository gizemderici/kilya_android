package app.kilya.domain.stats

import app.kilya.domain.model.DailyStat
import app.kilya.domain.model.WeeklyStat
import java.time.LocalDate
import kotlin.math.roundToInt

/** Günlük grafiğin tarih aralığı (İş 10.1); sunucu en fazla 366 gün kabul eder. */
enum class StatsRange(val days: Int) {
    WEEK(7), MONTH(30), QUARTER(90);

    /** Bugün dahil son [days] gün; gün kullanıcının saat dilimine göre. */
    fun dates(today: LocalDate): ClosedRange<LocalDate> = today.minusDays(days - 1L)..today
}

/**
 * Aralığın özeti. Ortalama skor takılı dakikayla ağırlıklı (çok takılan gün daha
 * çok sayılır); verisi olmayan günler ortalamaya girmez.
 */
data class StatsSummary(
    val avgScore: Int?,
    val totalWearMinutes: Int,
    val totalVibrations: Int,
    val daysWithData: Int,
    /** Önceki eşit uzunlukta aralığa göre skor farkı; karşılaştırılacak veri yoksa `null`. */
    val scoreChange: Int?,
) {
    companion object {
        fun of(days: List<DailyStat>, previous: List<DailyStat> = emptyList()): StatsSummary {
            val avg = weightedScore(days)
            val prev = weightedScore(previous)
            return StatsSummary(
                avgScore = avg,
                totalWearMinutes = days.sumOf { it.wearMinutes },
                totalVibrations = days.sumOf { it.vibrationCount },
                daysWithData = days.count { it.score != null },
                scoreChange = if (avg != null && prev != null) avg - prev else null,
            )
        }

        private fun weightedScore(days: List<DailyStat>): Int? {
            val withData = days.filter { it.score != null && it.wearMinutes > 0 }
            val weight = withData.sumOf { it.wearMinutes }
            if (weight == 0) return null
            return (withData.sumOf { it.score!! * it.wearMinutes }.toDouble() / weight).roundToInt()
        }
    }
}

/** Grafikte bir gün: verisi yoksa değerler `null` (çizgide boşluk). */
data class DayPoint(
    val date: LocalDate,
    val score: Int?,
    /** İyi duruşta geçen dakika: takılı süre × iyi oran. */
    val goodMinutes: Int?,
    val wearMinutes: Int,
)

/**
 * Sunucu yanıtını aralığın her günü için bir noktaya çevirir. Sunucu veri olmayan
 * günleri de `null`'larla döner; yine de eksik gün olursa boş nokta eklenir.
 */
fun dayPoints(range: ClosedRange<LocalDate>, days: List<DailyStat>): List<DayPoint> {
    val byDate = days.associateBy { it.date }
    return generateSequence(range.start) { it.plusDays(1) }
        .takeWhile { it <= range.endInclusive }
        .map { date ->
            val d = byDate[date]
            DayPoint(
                date = date,
                score = d?.score,
                goodMinutes = d?.goodRatio?.let { (it * d.wearMinutes).roundToInt() },
                wearMinutes = d?.wearMinutes ?: 0,
            )
        }
        .toList()
}

/** Haftalık özetin ortalaması: veri olan haftaların ortalama skoru. */
fun weeklyAverage(weeks: List<WeeklyStat>): Int? =
    weeks.mapNotNull { it.avgScore }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
