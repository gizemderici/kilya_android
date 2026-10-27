package app.kilya.domain.posture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** İş 7.2: sabit açı dizileri için beklenen iyi/kötü süreleri. */
class PostureEngineTest {

    private fun engine(orientation: Orientation = Orientation.IDENTITY) =
        PostureEngine(thresholdDeg = 20.0, periodMs = 400, orientation = orientation)

    private fun input(t: Long, pitch: Double, roll: Double = 0.0, calibrated: Boolean = true, moving: Boolean = false) =
        PostureInput(t, pitch, roll, calibrated, moving)

    /** Diziyi verir; durum başına toplam saniye. */
    private fun PostureEngine.run(vararg samples: PostureInput): Map<PostureState, Double> =
        samples.map { classify(it) }.groupBy { it.state }.mapValues { (_, v) -> v.sumOf { it.seconds } }

    @Test
    fun steadyGoodThenBad() {
        val e = engine()
        val totals = e.run(
            input(0, 5.0), input(400, 5.0), input(800, 5.0),        // iyi: 0 + 0,4 + 0,4
            input(1200, 30.0), input(1600, 30.0), input(2000, 30.0), // kötü: 1,2
        )
        assertEquals(0.8, totals.getValue(PostureState.GOOD), 1e-9)
        assertEquals(1.2, totals.getValue(PostureState.BAD), 1e-9)
    }

    @Test
    fun rollBadOnBothSidesButBackwardPitchIsGood() {
        val e = engine()
        assertEquals(PostureState.BAD, e.classify(input(0, 0.0, roll = -25.0)).state)
        e.reset()
        assertEquals(PostureState.BAD, e.classify(input(0, 0.0, roll = 25.0)).state)
        e.reset()
        assertEquals(PostureState.GOOD, e.classify(input(0, -30.0)).state)
    }

    @Test
    fun hysteresisPreventsFlickerAroundThreshold() {
        val e = engine()
        val states = listOf(19.0, 21.0, 19.5, 18.5, 17.9, 19.5, 20.5).mapIndexed { i, p ->
            e.classify(input(i * 400L, p)).state
        }
        assertEquals(
            listOf(
                PostureState.GOOD, PostureState.BAD,
                PostureState.BAD, PostureState.BAD, // 18 altına inmeden iyiye dönmez
                PostureState.GOOD,
                PostureState.GOOD, // 20'yi geçmeden kötüye dönmez
                PostureState.BAD,
            ),
            states,
        )
    }

    @Test
    fun movingAndUncalibratedSamplesAreNotCounted() {
        val e = engine()
        val moving = e.classify(input(400, 40.0, moving = true))
        val raw = e.classify(input(800, 40.0, calibrated = false))
        assertEquals(PostureState.IGNORED, moving.state)
        assertEquals(IgnoreReason.MOVING, moving.ignoreReason)
        assertEquals(IgnoreReason.NOT_CALIBRATED, raw.ignoreReason)
        assertEquals(IgnoreReason.NO_ANGLES, e.classify(PostureInput(1200, null, null, true, false)).ignoreReason)
    }

    @Test
    fun durationIsCappedAtTwoPeriodsAndResetDropsGap() {
        val e = engine()
        e.classify(input(0, 0.0))
        assertEquals(0.8, e.classify(input(10_000, 0.0)).seconds, 1e-9) // 10 sn boşluk → 2 periyot
        e.reset()
        assertEquals(0.0, e.classify(input(60_000, 0.0)).seconds, 1e-9)  // bağlantı sonrası ilk örnek
        assertEquals(0.0, e.classify(input(100, 0.0)).seconds, 1e-9)    // geri giden zaman
    }

    @Test
    fun orientationIsAppliedBeforeDecision() {
        // Ters takılı cihaz: öne eğilme -pitch olarak geliyor
        val e = engine(Orientation(pitchSign = -1))
        val c = e.classify(input(0, -30.0))
        assertEquals(PostureState.BAD, c.state)
        assertEquals(30.0, c.angles!!.pitch, 1e-9)

        val swapped = Orientation(swap = true, rollSign = -1).apply(pitch = 10.0, roll = 25.0)
        assertEquals(Angles(pitch = 25.0, roll = -10.0), swapped)
        assertNull(e.classify(PostureInput(400, null, null, true, false)).angles)
    }
}
