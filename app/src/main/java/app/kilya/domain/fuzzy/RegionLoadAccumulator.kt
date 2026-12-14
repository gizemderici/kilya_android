package app.kilya.domain.fuzzy

/**
 * Bir dakikanın kas bölgesi değerleri (Ek C #40): fuzzy karelerinden, yalnızca
 * **hareket** fazlarında (nötrden uzaklaşma ve dönüş) beklenen katılımın
 * süreyle ağırlıklı ortalaması. Statik duruşta (nötr ya da geçiş) değer
 * alınmaz; dakikada hiç hareket yoksa sonuç `null` ve dakikada `regionLoads`
 * gönderilmez.
 */
class RegionLoadAccumulator {
    private val sums = DoubleArray(RegionSide.ALL.size)
    private var weight = 0.0

    fun add(frame: FuzzyFrame, seconds: Double) {
        if (seconds <= 0.0 || frame.inference.transition || frame.phase !in MOVING) return
        RegionSide.ALL.forEachIndexed { i, rs ->
            sums[i] += (frame.inference.regions[rs]?.participation ?: 0.0) * seconds
        }
        weight += seconds
    }

    /** Bölge kimliği (ör. `orta_bel_sag`) → 0–1, 2 ondalık; hareket yoksa `null`. */
    fun result(): Map<String, Double>? {
        if (weight <= 0.0) return null
        return RegionSide.ALL.withIndex().associate { (i, rs) ->
            rs.id to (Math.round(sums[i] / weight * 100.0) / 100.0).coerceIn(0.0, 1.0)
        }
    }

    fun reset() {
        sums.fill(0.0)
        weight = 0.0
    }

    private companion object {
        val MOVING = setOf(Phase.AWAY, Phase.RETURN)
    }
}
