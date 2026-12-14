package app.kilya.domain.posture

import app.kilya.domain.fuzzy.FuzzyFrame
import app.kilya.domain.fuzzy.RegionLoadAccumulator
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.minuteStart
import java.time.Instant
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Skor formülü tek yerde (İş 7.4); sonradan değiştirilebilsin diye arayüz.
 * İki süre de 0 ise skor yoktur ve o dakika yazılmaz.
 */
fun interface ScoreCalculator {
    fun score(goodSeconds: Int, badSeconds: Int): Int?

    companion object {
        /** Başlangıç formülü: iyi duruşun oranı, 0–100. */
        val GOOD_RATIO = ScoreCalculator { good, bad ->
            val total = good + bad
            if (total <= 0) null else (100.0 * good / total).roundToInt()
        }
    }
}

/**
 * Sınıflandırılmış örneklerden sunucunun kabul ettiği dakikalık özet üretir
 * (İş 7.3, `POST /posture/batch` kuralları).
 *
 * - Dakika, örneğin geldiği andaki **telefonun UTC saatine** göre; cihaz zamanı
 *   saat olarak kullanılmaz.
 * - Yalnızca sayılan (iyi/kötü) örnekler toplanır; hiç sayılan örnek yoksa satır
 *   yok (bağlantısız süre takılı süre sayılmaz).
 * - Açı ortalamaları süreyle ağırlıklı; roll ±180'de sardığı için dairesel.
 * - Kas bölgeleri fuzzy karelerinden, yalnızca hareket anlarında
 *   ([RegionLoadAccumulator]); hareketli örnekler duruş için sayılmasa da
 *   buraya girer. Dakikada sayılan (iyi/kötü) süre yoksa satır yazılmadığından
 *   o dakikanın bölge değeri de gönderilmez.
 *
 * Saf Kotlin; zamanı çağıran verir. Dakika dolunca [add] satırı döner; bağlantı
 * kopunca ya da servis durunca [flush] kısmi dakikayı (gerçek saniyelerle) verir.
 */
class MinuteAggregator(
    private val scores: ScoreCalculator = ScoreCalculator.GOOD_RATIO,
) {
    private var minute: Instant? = null
    private var good = 0.0
    private var bad = 0.0
    private var pitchSum = 0.0
    private var rollSin = 0.0
    private var rollCos = 0.0
    private var weight = 0.0
    private var alerts = 0
    private val loads = RegionLoadAccumulator()

    /**
     * Örneği ekler; dakika değiştiyse biten dakikanın satırını döner. [frame]:
     * aynı örneğin fuzzy karesi (θmax yoksa ya da ω henüz hesaplanmadıysa yok).
     */
    fun add(sample: ClassifiedSample, at: Instant, frame: FuzzyFrame? = null): PostureMinute? {
        val start = at.minuteStart()
        // Saat geri alınsa da ileri gitse de dakika değişti sayılır
        val finished = if (minute != null && minute != start) flush() else null
        minute = start
        frame?.let { loads.add(it, sample.seconds) }
        if (sample.state == PostureState.IGNORED || sample.seconds <= 0.0) return finished
        val angles = sample.angles ?: return finished
        when (sample.state) {
            PostureState.GOOD -> good += sample.seconds
            PostureState.BAD -> bad += sample.seconds
            PostureState.IGNORED -> Unit
        }
        val w = sample.seconds
        pitchSum += angles.pitch * w
        val rad = Math.toRadians(angles.roll)
        rollSin += sin(rad) * w
        rollCos += cos(rad) * w
        weight += w
        return finished
    }

    /** Bu dakikada verilen uyarı (İş 11.1); dakikalık `vibrationCount`'a yazılır. */
    fun recordAlert() {
        if (minute != null) alerts++
    }

    /** Biriken (kısmi olabilir) dakikayı satıra çevirir ve sıfırlar; sayılan süre yoksa `null`. */
    fun flush(): PostureMinute? {
        val start = minute
        val row = if (start != null && weight > 0.0) toMinute(start) else null
        minute = null
        good = 0.0; bad = 0.0; pitchSum = 0.0; rollSin = 0.0; rollCos = 0.0; weight = 0.0; alerts = 0
        loads.reset()
        return row
    }

    private fun toMinute(start: Instant): PostureMinute? {
        val (goodSeconds, badSeconds) = roundSeconds(good, bad)
        val score = scores.score(goodSeconds, badSeconds) ?: return null
        val avgRoll = Math.toDegrees(atan2(rollSin, rollCos))
        return PostureMinute(
            minuteStart = start,
            goodSeconds = goodSeconds,
            badSeconds = badSeconds,
            avgPitch = round2((pitchSum / weight).coerceIn(-90.0, 90.0)),
            avgRoll = round2(avgRoll.coerceIn(-180.0, 180.0)),
            score = score.coerceIn(0, 100),
            vibrationCount = alerts.takeIf { it > 0 }?.coerceAtMost(SECONDS_PER_MINUTE),
            regionLoads = loads.result(),
        )
    }

    companion object {
        const val SECONDS_PER_MINUTE = 60

        /**
         * Tam sayıya yuvarlar; toplam 60'ı aşmaz. Dakika sınırına denk gelen
         * örnekler yüzünden toplam biraz taşabilir; o zaman oran korunarak kısılır.
         */
        internal fun roundSeconds(good: Double, bad: Double): Pair<Int, Int> {
            val total = (good + bad).roundToInt().coerceAtMost(SECONDS_PER_MINUTE)
            if (total == 0) return 0 to 0
            val goodSeconds = (good / (good + bad) * total).roundToInt().coerceIn(0, total)
            return goodSeconds to total - goodSeconds
        }

        /** En fazla 2 ondalık (sunucu kuralı). */
        internal fun round2(value: Double): Double = Math.round(value * 100.0) / 100.0
    }
}
