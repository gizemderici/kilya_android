package app.kilya.domain.alert

import app.kilya.domain.model.VibrationMode
import app.kilya.domain.posture.PostureState
import app.kilya.domain.posture.PostureState.BAD
import app.kilya.domain.posture.PostureState.GOOD
import app.kilya.domain.posture.PostureState.IGNORED
import java.time.Instant
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** İş 11.1: kesintisiz kötü duruşta bir kez uyarı, düzelince yeniden kurulma. */
class AlertRuleTest {

    private val t0 = Instant.parse("2026-10-31T10:00:00Z")

    /** 0,4 sn'lik örneklerle bir dizi durum; uyarı verilen örneklerin zamanları (sn). */
    private fun AlertRule.run(states: List<PostureState>, startSec: Double = 0.0, quiet: Boolean = false): List<Double> {
        val alerts = mutableListOf<Double>()
        states.forEachIndexed { i, s ->
            val at = startSec + i * 0.4
            if (onSample(s, 0.4, t0.plusMillis((at * 1000).toLong()), quiet)) alerts += at
        }
        return alerts
    }

    private fun rule(hold: Int = 5, mode: VibrationMode = VibrationMode.SOFT) = AlertRule(AlertSettings(hold, mode))

    @Test
    fun tenSecondsOfBadPostureAlertsExactlyOnce() {
        val alerts = rule().run(List(25) { BAD }) // 10 sn
        assertEquals(1, alerts.size)
        assertEquals(4.8, alerts.single(), 1e-9) // 13. örnekte toplam 5,2 sn ≥ 5
    }

    @Test
    fun goodPostureRearmsAfterCooldown() {
        val r = rule()
        assertEquals(1, r.run(List(25) { BAD }).size)
        r.run(List(10) { GOOD }, startSec = 10.0)
        assertTrue("bekleme süresi dolmadan ikinci uyarı yok", r.run(List(25) { BAD }, startSec = 14.0).isEmpty())
        r.run(List(10) { GOOD }, startSec = 24.0)
        assertEquals(1, r.run(List(25) { BAD }, startSec = 70.0).size)
    }

    @Test
    fun interruptionsResetTheStreak() {
        val r = rule()
        // 4 sn kötü, bir iyi örnek, 4 sn kötü: kesintisiz 5 sn olmadı
        assertTrue(r.run(List(10) { BAD } + GOOD + List(10) { BAD }).isEmpty())
        // Hareket (sayılmayan örnek) de keser
        assertTrue(rule().run(List(10) { BAD } + IGNORED + List(10) { BAD }).isEmpty())
    }

    @Test
    fun offModeAndQuietHoursGiveNoAlert() {
        assertTrue(rule(mode = VibrationMode.OFF).run(List(50) { BAD }).isEmpty())
        assertTrue(rule().run(List(50) { BAD }, quiet = true).isEmpty())
    }

    @Test
    fun quietHoursWrapMidnight() {
        val night = QuietHours.NIGHT
        assertTrue(night.contains(LocalTime.of(23, 30)))
        assertTrue(night.contains(LocalTime.of(6, 59)))
        assertFalse(night.contains(LocalTime.of(7, 0)))
        assertFalse(night.contains(LocalTime.of(12, 0)))
        assertTrue(QuietHours(LocalTime.of(13, 0), LocalTime.of(14, 0)).contains(LocalTime.of(13, 30)))
    }
}
