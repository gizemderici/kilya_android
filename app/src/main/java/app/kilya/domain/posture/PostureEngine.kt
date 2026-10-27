package app.kilya.domain.posture

import kotlin.math.abs

/**
 * Cihazın takılış yönünü düzeltir: hedef **öne eğilme = +pitch, sağa eğilme =
 * +roll**. Değerlerin öğrenilmesi ve saklanması İş 6.4'te; o gelene kadar
 * [IDENTITY] kullanılır.
 */
data class Orientation(
    /** `true`: cihazın pitch ve roll eksenleri yer değiştirmiş. */
    val swap: Boolean = false,
    val pitchSign: Int = 1,
    val rollSign: Int = 1,
) {
    init {
        require(pitchSign == 1 || pitchSign == -1) { "pitchSign ±1 olmalı" }
        require(rollSign == 1 || rollSign == -1) { "rollSign ±1 olmalı" }
    }

    fun apply(pitch: Double, roll: Double): Angles {
        val (p, r) = if (swap) roll to pitch else pitch to roll
        return Angles(pitch = p * pitchSign, roll = r * rollSign)
    }

    companion object {
        val IDENTITY = Orientation()
    }
}

data class Angles(val pitch: Double, val roll: Double)

/** Tek örneğin hükmü. */
enum class PostureState { GOOD, BAD, IGNORED }

/** Neden sayılmadı? Arayüzde "önce kalibre et" gibi uyarılar için. */
enum class IgnoreReason { NOT_CALIBRATED, MOVING, NO_ANGLES }

/**
 * Motorun bir örnek için çıktısı. [seconds] bu örneğe düşen süre (önceki örnekle
 * arası); [angles] yön düzeltmesinden sonraki açılar (yoksa `null`).
 */
data class ClassifiedSample(
    val state: PostureState,
    val seconds: Double,
    val angles: Angles?,
    val ignoreReason: IgnoreReason? = null,
)

/** Motorun girdisi; BLE paketinden bağımsız (testte elle kurulur). */
data class PostureInput(
    /** Örneğin zamanı (ms). Cihaz zamanı ya da telefonun monotonik saati; yalnızca farkı kullanılır. */
    val timeMs: Long,
    val pitch: Double?,
    val roll: Double?,
    val calibrated: Boolean,
    val moving: Boolean,
)

/**
 * Her örnek için iyi/kötü kararı (İş 7.2). Saf Kotlin, Android'e bağlı değil.
 *
 * - Kötü: düzeltilmiş `pitch > eşik` ya da `|roll| > eşik`.
 * - Histerezis: kötüye geçince iyiye dönmek için açıların eşiğin [hysteresisDeg]
 *   altına inmesi gerekir; eşik çevresinde gidip gelen ölçüm durumu titretmez.
 * - Kalibre edilmemiş ve hareketli örnekler sayılmaz (Ek C #26): hareket
 *   sırasında açı ölçümü güvenilmez.
 * - Süre: önceki örnekle arası, en fazla iki periyot. Bağlantı koparsa
 *   [reset] çağrılır; aradaki süre sayılmaz.
 */
class PostureEngine(
    private val thresholdDeg: Double,
    private val periodMs: Int,
    private val orientation: Orientation = Orientation.IDENTITY,
    private val hysteresisDeg: Double = DEFAULT_HYSTERESIS_DEG,
) {
    private var lastTimeMs: Long? = null
    private var bad = false

    init {
        require(thresholdDeg > 0) { "eşik pozitif olmalı" }
        require(periodMs > 0) { "periyot pozitif olmalı" }
    }

    fun classify(input: PostureInput): ClassifiedSample {
        val seconds = durationSeconds(input.timeMs)
        val reason = when {
            input.pitch == null || input.roll == null -> IgnoreReason.NO_ANGLES
            !input.calibrated -> IgnoreReason.NOT_CALIBRATED
            input.moving -> IgnoreReason.MOVING
            else -> null
        }
        if (reason != null || input.pitch == null || input.roll == null) {
            val angles = if (input.pitch != null && input.roll != null) orientation.apply(input.pitch, input.roll) else null
            return ClassifiedSample(PostureState.IGNORED, seconds, angles, reason)
        }
        val angles = orientation.apply(input.pitch, input.roll)
        bad = if (bad) {
            angles.pitch > thresholdDeg - hysteresisDeg || abs(angles.roll) > thresholdDeg - hysteresisDeg
        } else {
            angles.pitch > thresholdDeg || abs(angles.roll) > thresholdDeg
        }
        return ClassifiedSample(if (bad) PostureState.BAD else PostureState.GOOD, seconds, angles)
    }

    /** Bağlantı koptuğunda ya da akış yeniden başladığında: süre zinciri ve histerezis sıfırlanır. */
    fun reset() {
        lastTimeMs = null
        bad = false
    }

    private fun durationSeconds(timeMs: Long): Double {
        val previous = lastTimeMs
        lastTimeMs = timeMs
        if (previous == null) return 0.0
        val delta = timeMs - previous
        // Geri giden zaman (cihaz yeniden başladı, sayaç taştı): bu örneğe süre yazılmaz
        if (delta <= 0) return 0.0
        return minOf(delta, 2L * periodMs) / 1000.0
    }

    companion object {
        const val DEFAULT_HYSTERESIS_DEG = 2.0
    }
}
