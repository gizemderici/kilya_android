package app.kilya.domain.fall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Aşama 13: tetik → yerleşme → hareketsizlik → duruş değişimi. */
class FallDetectorTest {

    private val detector = FallDetector()
    private var t = 0L
    private val period = 400L

    /** Dik: yerçekimi z ekseninde. */
    private fun upright(n: Int) = feed(n, 0.0, 0.0, 1.0)
    /** Yan yatmış: yerçekimi x ekseninde (90° değişim). */
    private fun lying(n: Int) = feed(n, 1.0, 0.0, 0.0)
    private fun freeFall() = feed(1, 0.05, 0.05, 0.1, moving = true)
    private fun impact() = feed(1, 2.0, 0.5, 2.0, moving = true)
    private fun walking(n: Int) = feed(n, 0.3, 0.2, 1.4, moving = true)

    private fun feed(n: Int, x: Double, y: Double, z: Double, moving: Boolean = false): List<FallDetection> =
        (1..n).mapNotNull {
            t += period
            detector.onSample(FallSample(t, x, y, z, moving))
        }

    @Test
    fun fullFallIsDetectedAtTheTrigger() {
        upright(5)
        freeFall()
        val triggerAt = t
        impact()
        val detections = lying(30)
        val d = detections.single()
        assertEquals(triggerAt, d.atMs)
        assertEquals("serbest düşme + çarpma + 90°", 0.95, d.confidence, 1e-9)
    }

    @Test
    fun impactAloneGivesLowerConfidence() {
        upright(5)
        impact()
        assertEquals(0.7, lying(30).single().confidence, 1e-9)
    }

    @Test
    fun needsTenSecondsOfStillness() {
        upright(5)
        freeFall()
        assertNull("9,6 sn yeterli değil", lying(25).firstOrNull())
        assertNotNull(lying(1).firstOrNull())
    }

    @Test
    fun sittingDownHardIsNotAFall() {
        upright(5)
        impact()
        assertEquals("duruş değişmedi", emptyList<FallDetection>(), upright(40))
    }

    @Test
    fun gettingUpAndWalkingCancels() {
        upright(5)
        freeFall()
        impact()
        lying(3)
        walking(12) // yerleşme süresi geçti, hâlâ hareket
        assertEquals(emptyList<FallDetection>(), lying(30))
    }

    @Test
    fun shortMovementWhileSettlingIsTolerated() {
        upright(5)
        freeFall()
        walking(2) // 0,8 sn, yerleşme süresi içinde
        assertEquals(1, lying(30).size)
    }

    @Test
    fun unknownBaselineIsNotReported() {
        freeFall() // bağlanır bağlanmaz: öncesi yok
        assertEquals(emptyList<FallDetection>(), lying(30))
    }

    @Test
    fun cooldownPreventsDuplicates() {
        upright(5); freeFall(); assertEquals(1, lying(30).size)
        upright(5); freeFall(); assertEquals("60 sn içinde ikinci olay yok", 0, lying(30).size)
        upright(150) // 60 sn bekleme bitti
        freeFall(); assertEquals(1, lying(30).size)
    }

    @Test
    fun resetForgetsTheBaseline() {
        upright(5)
        detector.reset()
        freeFall()
        assertEquals(emptyList<FallDetection>(), lying(30))
    }
}
