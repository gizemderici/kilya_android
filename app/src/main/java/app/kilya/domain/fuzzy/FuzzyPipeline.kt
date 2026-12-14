package app.kilya.domain.fuzzy

import kotlin.math.abs

/*
 * Paket → yön, θ, ω, faz → fuzzy çıkarım. PC'deki `kilya_client/fuzzy/kinematics.py`.
 *
 * İşaret kuralı (S3 firmware, iki adımlı kalibrasyon): pitch > 0 öne, < 0 geriye;
 * roll > 0 sağa, < 0 sola. ω, BLE gecikmesi türeve girmesin diye **cihazın**
 * zaman damgalarıyla ardışık açılardan hesaplanır.
 */

/** Kişinin her yönde eğilebildiği en büyük açı (derece, pozitif). */
data class ThetaMax(
    val forward: Double? = null,
    val backward: Double? = null,
    val right: Double? = null,
    val left: Double? = null,
) {
    val complete: Boolean get() = listOf(forward, backward, right, left).all { it != null && it > 0 }

    fun of(direction: Direction): Double = when (direction) {
        Direction.FORWARD -> forward
        Direction.BACKWARD -> backward
        Direction.RIGHT -> right
        Direction.LEFT -> left
        Direction.NEUTRAL -> null
    } ?: error("θmax yok: $direction")
}

/** Hareket fazı: nötr, nötrden uzaklaşma (iniş), geçiş, nötre dönüş. */
enum class Phase(val code: String) {
    NEUTRAL("notr"),
    AWAY("inis"),
    TRANSITION("gecis"),
    RETURN("donus"),
}

fun pitchDirection(pitch: Double) = if (pitch >= 0) Direction.FORWARD else Direction.BACKWARD
fun rollDirection(roll: Double) = if (roll >= 0) Direction.RIGHT else Direction.LEFT

/** (nötr dahil yön, nötr bölge yok sayılınca baskın yön). */
fun detectDirection(pitch: Double, roll: Double, thetaMax: ThetaMax, neutralThetaN: Double): Pair<Direction, Direction> {
    val dp = pitchDirection(pitch)
    val dr = rollDirection(roll)
    val np = abs(pitch) / thetaMax.of(dp)
    val nr = abs(roll) / thetaMax.of(dr)
    val dominant = if (np >= nr) dp else dr
    return (if (maxOf(np, nr) < neutralThetaN) Direction.NEUTRAL else dominant) to dominant
}

/** Yeni yön ancak [hold] paket üst üste kazanınca kabul edilir. */
class DirectionTracker(hold: Int = 2) {
    private val hold = hold.coerceAtLeast(1)
    var current: Direction? = null
        private set
    private var pending: Direction? = null
    private var count = 0

    fun reset() {
        current = null
        pending = null
        count = 0
    }

    fun update(candidate: Direction): Direction {
        val now = current
        if (now == null || candidate == now) {
            current = now ?: candidate
            pending = null
            count = 0
            return current!!
        }
        if (candidate == pending) count++ else {
            pending = candidate
            count = 1
        }
        if (count >= hold) {
            current = candidate
            pending = null
            count = 0
        }
        return current!!
    }
}

/** Son [window] paketin pitch ve roll eğimi (°/s), en küçük kareler. */
class OmegaEstimator(window: Int = 3) {
    private val window = window.coerceAtLeast(2)
    private val buf = ArrayDeque<DoubleArray>()

    fun reset() = buf.clear()

    /** (ωpitch, ωroll) ya da henüz yoksa / paket yok sayıldıysa `null`. */
    fun add(tS: Double, pitch: Double, roll: Double): Pair<Double, Double>? {
        buf.lastOrNull()?.let { last ->
            val dt = tS - last[0]
            if (dt >= -MAX_GAP_S && dt <= 0) return null // kopya ya da geç gelen paket: geçmiş korunur
            if (dt <= 0 || dt > MAX_GAP_S) buf.clear() // cihaz yeniden başladı, saat atladı ya da uzun boşluk
        }
        buf.addLast(doubleArrayOf(tS, pitch, roll))
        if (buf.size > window) buf.removeFirst()
        if (buf.size < 2) return null
        val mean = buf.sumOf { it[0] } / buf.size
        var den = 0.0
        var wp = 0.0
        var wr = 0.0
        for (b in buf) {
            val t = b[0] - mean
            den += t * t
            wp += t * b[1]
            wr += t * b[2]
        }
        if (den <= 0) return null
        return wp / den to wr / den
    }

    private companion object {
        /** Daha uzun boşlukta (kayıp paket, yeniden bağlanma) baştan başlanır. */
        const val MAX_GAP_S = 1.0
    }
}

data class FuzzyFrame(
    /** Nötr dahil yön. */
    val direction: Direction,
    /** Yönün ekseninde işaretli açı (°). */
    val thetaDeg: Double,
    val thetaN: Double,
    /** O eksende işaretli hız (°/s). */
    val omegaDps: Double,
    /** > 0 nötrden uzaklaşma. */
    val omegaN: Double,
    val phase: Phase,
    val inference: Inference,
)

/** Her paket verilir; θmax tamsa ve ω hesaplanabildiyse bir kare döner. */
class FuzzyPipeline(val model: FuzzyModel, val thetaMax: ThetaMax = ThetaMax()) {
    private val tracker = DirectionTracker(model.params.directionHoldPackets)
    private val omega = OmegaEstimator(model.params.omegaWindowPackets)

    val enabled: Boolean get() = thetaMax.complete

    fun reset() {
        tracker.reset()
        omega.reset()
    }

    fun phase(thetaN: Double, omegaN: Double): Phase {
        val mt = model.thetaMemberships(thetaN)
        val mw = model.omegaMemberships(omegaN)
        return when {
            thetaN < model.params.neutralThetaN && mw.getValue("sifir") >= model.params.neutralZeroMin -> Phase.NEUTRAL
            model.isTransition(mt, mw) -> Phase.TRANSITION
            omegaN > 0 -> Phase.AWAY
            else -> Phase.RETURN
        }
    }

    /** [tMs] cihaz zamanı (açılıştan beri ms). */
    fun update(tMs: Long, pitch: Double, roll: Double): FuzzyFrame? {
        val rates = omega.add(tMs / 1000.0, pitch, roll)
        if (rates == null || !enabled) return null
        val (candidate, dominant) = detectDirection(pitch, roll, thetaMax, model.params.neutralThetaN)
        val direction = tracker.update(candidate)

        val axisDirection = if (direction == Direction.NEUTRAL) dominant else direction
        val pitchAxis = axisDirection == Direction.FORWARD || axisDirection == Direction.BACKWARD
        val theta = if (pitchAxis) pitch else roll
        val w = if (pitchAxis) rates.first else rates.second
        val max = thetaMax.of(if (pitchAxis) pitchDirection(theta) else rollDirection(theta))
        val (thetaN, omegaN) = model.normalize(theta, w, max)

        val inference = model.infer(direction, thetaN, omegaN)
        return FuzzyFrame(direction, theta, thetaN, w, omegaN, phase(thetaN, omegaN), inference)
    }
}
