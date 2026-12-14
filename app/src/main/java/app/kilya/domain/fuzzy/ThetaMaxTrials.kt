package app.kilya.domain.fuzzy

import app.kilya.domain.posture.Angles

/**
 * θmax ölçümü (PC `kilya_client/theta_max.py`): kişi her yönde yavaşça
 * olabildiğince eğilir. Yön başına son [TRIALS] deneme tutulur, en büyüğü θmax
 * olur. [MIN_VALID_DEG] altındaki deneme büyük olasılıkla tam eğilinmemiştir;
 * kabul edilir ama kullanıcı uyarılır.
 */
data class ThetaMaxTrials(val trials: Map<Direction, List<Double>> = emptyMap()) {

    fun of(direction: Direction): List<Double> = trials[direction].orEmpty()

    fun value(direction: Direction): Double? = of(direction).maxOrNull()

    fun add(direction: Direction, deg: Double): ThetaMaxTrials =
        copy(trials = trials + (direction to (of(direction) + Math.round(deg * 10.0) / 10.0).takeLast(TRIALS)))

    /** Her yönde sunucunun kabul ettiği (1–90°) bir değer var mı. */
    val complete: Boolean get() = DIRECTIONS.all { d -> value(d)?.let { it >= MIN_SAVED_DEG } == true }

    /** Sunucu 1–90° kabul eder; yana yatınca roll 90'ı aşabilir. */
    fun toThetaMax(): ThetaMax {
        fun v(d: Direction) = value(d)?.coerceAtMost(MAX_SAVED_DEG)
        return ThetaMax(v(Direction.FORWARD), v(Direction.BACKWARD), v(Direction.RIGHT), v(Direction.LEFT))
    }

    companion object {
        const val TRIALS = 2
        const val MIN_VALID_DEG = 10.0
        const val MIN_SAVED_DEG = 1.0
        const val MAX_SAVED_DEG = 90.0
        val DIRECTIONS = listOf(Direction.FORWARD, Direction.BACKWARD, Direction.RIGHT, Direction.LEFT)

        /** Kayıtlı θmax ekranda tek deneme olarak görünür; yeniden ölçülen yön üstüne yazar. */
        fun from(thetaMax: ThetaMax?): ThetaMaxTrials {
            if (thetaMax == null) return ThetaMaxTrials()
            val values = mapOf(
                Direction.FORWARD to thetaMax.forward,
                Direction.BACKWARD to thetaMax.backward,
                Direction.RIGHT to thetaMax.right,
                Direction.LEFT to thetaMax.left,
            )
            return ThetaMaxTrials(values.mapNotNull { (d, v) -> v?.let { d to listOf(it) } }.toMap())
        }

        /** O yöne eğilince pozitif açı (öne = +pitch, sağa = +roll). */
        fun directedAngle(direction: Direction, angles: Angles): Double = when (direction) {
            Direction.FORWARD -> angles.pitch
            Direction.BACKWARD -> -angles.pitch
            Direction.RIGHT -> angles.roll
            Direction.LEFT -> -angles.roll
            Direction.NEUTRAL -> 0.0
        }
    }
}
