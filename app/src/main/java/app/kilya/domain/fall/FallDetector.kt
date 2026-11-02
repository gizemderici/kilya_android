package app.kilya.domain.fall

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Algılayıcıya giden örnek: ivme (g, sensör ekseni) ve zaman (ms, tekdüze saat). */
data class FallSample(val timeMs: Long, val ax: Double, val ay: Double, val az: Double, val moving: Boolean) {
    val magnitude: Double get() = sqrt(ax * ax + ay * ay + az * az)
}

/** Algılanan düşme: tetiklenme anı ve 0–1 güven. */
data class FallDetection(val atMs: Long, val confidence: Double)

/**
 * Deneysel düşme algılama (Aşama 13): ivme büyüklüğünden basit bir kural, tıbbi
 * iddia yok. Sıra:
 *
 * 1. **Tetik:** ivme serbest düşme eşiğinin altına iner ya da çarpma eşiğini aşar.
 * 2. **Yerleşme:** [Config.settleMs] içinde vücut durulur (ivme ~1 g, hareket yok).
 * 3. **Hareketsizlik:** [Config.stillMs] boyunca durgun kalır.
 * 4. **Duruş değişimi:** tetikten önceki yerçekimi yönüyle sonraki arasındaki açı en
 *    az [Config.minTiltDeg]; oturup kalkmak ya da cihazı masaya bırakmak elenir.
 *
 * Varsayılan akış (400 ms) kısa serbest düşmeyi ve çarpma tepesini kaçırabilir;
 * gerçek kartla eşikler ve periyot ayarlanacak (İş 14.4).
 */
class FallDetector(private val config: Config = Config()) {

    data class Config(
        val freeFallG: Double = 0.5,
        val impactG: Double = 2.5,
        /** Durgun sayılmak için 1 g'den en fazla sapma. */
        val calmToleranceG: Double = 0.15,
        /** Tetikten önceki yerçekimi yönünün ortalaması alınan süre. */
        val baselineMs: Long = 2_000,
        /** Tetikten sonra durgunluğun başlaması gereken süre. */
        val settleMs: Long = 3_000,
        val stillMs: Long = 10_000,
        val minTiltDeg: Double = 45.0,
        /** Bir olaydan sonra yeni olay aranmayan süre. */
        val cooldownMs: Long = 60_000,
    )

    private class Vector(var x: Double = 0.0, var y: Double = 0.0, var z: Double = 0.0) {
        fun add(s: FallSample) { x += s.ax; y += s.ay; z += s.az }
        fun angleTo(o: Vector): Double {
            val n = sqrt(x * x + y * y + z * z) * sqrt(o.x * o.x + o.y * o.y + o.z * o.z)
            if (n == 0.0) return 0.0
            return Math.toDegrees(acos(((x * o.x + y * o.y + z * o.z) / n).coerceIn(-1.0, 1.0)))
        }
    }

    private class Trigger(val atMs: Long, val baseline: Vector?, var freeFall: Boolean, var impact: Boolean)

    private val calmHistory = ArrayDeque<FallSample>()
    private var trigger: Trigger? = null
    private var stillSince: Long? = null
    private var stillSum = Vector()
    private var cooldownUntil = Long.MIN_VALUE

    fun onSample(s: FallSample): FallDetection? {
        val calm = !s.moving && abs(s.magnitude - 1.0) <= config.calmToleranceG
        val t = trigger
        if (t == null) {
            if (s.timeMs < cooldownUntil) return null
            if (isSpike(s)) {
                trigger = Trigger(s.timeMs, baseline(), freeFall = (s.magnitude < config.freeFallG), impact = (s.magnitude > config.impactG))
                stillSince = null
            } else if (calm) {
                calmHistory.addLast(s)
                while (calmHistory.first().timeMs < s.timeMs - config.baselineMs) calmHistory.removeFirst()
            }
            return null
        }

        if (!calm) {
            if (s.magnitude < config.freeFallG) t.freeFall = true
            if (s.magnitude > config.impactG) t.impact = true
            // Durulmadan yerleşme süresi geçti: kalktı, yürüyor ya da sallanıyor
            if (s.timeMs - t.atMs > config.settleMs) reset() else stillSince = null
            return null
        }
        val since = stillSince ?: s.timeMs.also {
            if (it - t.atMs > config.settleMs) { reset(); return null }
            stillSince = it
            stillSum = Vector()
        }
        stillSum.add(s)
        if (s.timeMs - since < config.stillMs) return null

        val tilt = t.baseline?.angleTo(stillSum)
        reset()
        // Öncesi bilinmiyorsa (yeni bağlandı) duruş değişimi doğrulanamaz
        if (tilt == null || tilt < config.minTiltDeg) return null
        cooldownUntil = s.timeMs + config.cooldownMs
        return FallDetection(t.atMs, confidence(t, tilt))
    }

    /** Bağlantı kopunca ya da izleme durunca. */
    fun reset() {
        trigger = null
        stillSince = null
        calmHistory.clear()
    }

    private fun isSpike(s: FallSample) = s.magnitude < config.freeFallG || s.magnitude > config.impactG

    private fun baseline(): Vector? {
        if (calmHistory.isEmpty()) return null
        return Vector().also { v -> calmHistory.forEach(v::add) }
    }

    /** 0,5 taban; serbest düşme + çarpma birlikte ve büyük duruş değişimi güveni artırır. */
    private fun confidence(t: Trigger, tilt: Double): Double {
        var c = 0.5
        if (t.freeFall && t.impact) c += 0.25
        c += 0.2 * ((tilt - config.minTiltDeg) / 45.0).coerceIn(0.0, 1.0)
        return (c.coerceAtMost(0.95) * 100).roundToInt() / 100.0
    }
}
