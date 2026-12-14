package app.kilya.domain.fuzzy

import app.kilya.domain.posture.Angles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** θmax ölçümü (PC `theta_max.py`): son iki deneme, büyüğü. */
class ThetaMaxTrialsTest {

    @Test
    fun keepsLastTwoTrialsAndTakesTheLargest() {
        val t = ThetaMaxTrials()
            .add(Direction.FORWARD, 50.04)
            .add(Direction.FORWARD, 62.46)
            .add(Direction.FORWARD, 58.0)
        assertEquals(listOf(62.5, 58.0), t.of(Direction.FORWARD))
        assertEquals(62.5, t.value(Direction.FORWARD)!!, 0.0)
    }

    @Test
    fun completeOnlyWhenEveryDirectionMeasured() {
        var t = ThetaMaxTrials()
        ThetaMaxTrials.DIRECTIONS.dropLast(1).forEach { t = t.add(it, 30.0) }
        assertFalse(t.complete)
        assertFalse("1°'nin altı sunucuya gidemez", t.add(Direction.LEFT, 0.4).complete)
        t = t.add(Direction.LEFT, 25.0)
        assertTrue(t.complete)
        assertEquals(ThetaMax(30.0, 30.0, 30.0, 25.0), t.toThetaMax())
    }

    @Test
    fun valuesAboveNinetyAreCappedForServer() {
        val t = ThetaMaxTrials().add(Direction.RIGHT, 104.0)
        assertEquals(90.0, t.toThetaMax().right!!, 0.0)
        assertEquals("ekranda gerçek değer", 104.0, t.value(Direction.RIGHT)!!, 0.0)
    }

    @Test
    fun directedAngleFollowsSignConvention() {
        val a = Angles(pitch = 40.0, roll = -20.0)
        assertEquals(40.0, ThetaMaxTrials.directedAngle(Direction.FORWARD, a), 0.0)
        assertEquals(-40.0, ThetaMaxTrials.directedAngle(Direction.BACKWARD, a), 0.0)
        assertEquals(-20.0, ThetaMaxTrials.directedAngle(Direction.RIGHT, a), 0.0)
        assertEquals(20.0, ThetaMaxTrials.directedAngle(Direction.LEFT, a), 0.0)
    }

    @Test
    fun storedValueBecomesOneTrial() {
        val t = ThetaMaxTrials.from(ThetaMax(62.5, 24.0, 31.0, null))
        assertEquals(listOf(62.5), t.of(Direction.FORWARD))
        assertEquals(emptyList<Double>(), t.of(Direction.LEFT))
        assertFalse(t.complete)
        assertEquals(ThetaMaxTrials(), ThetaMaxTrials.from(null))
    }
}
