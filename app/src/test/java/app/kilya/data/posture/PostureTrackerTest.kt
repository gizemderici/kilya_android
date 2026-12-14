package app.kilya.data.posture

import app.kilya.data.ble.BleSample
import app.kilya.data.ble.protocol.OrientPacket
import app.kilya.data.ble.protocol.RawPacket
import app.kilya.domain.fuzzy.FuzzyModelTest
import app.kilya.domain.fuzzy.FuzzyPipeline
import app.kilya.domain.fuzzy.ThetaMax
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.posture.IgnoreReason
import app.kilya.domain.posture.PostureEngine
import app.kilya.domain.posture.PostureState
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** BLE örneğinden dakikalık satıra kadar zincir (İş 7.2–7.4). */
class PostureTrackerTest {

    private class TestClock(var now: Instant, var nanos: Long = 0) : AppClock {
        override fun now() = now
        override fun elapsedNanos() = nanos
        fun advanceMs(ms: Long) {
            now = now.plusMillis(ms)
            nanos += ms * 1_000_000
        }
    }

    private fun orient(pitch: Double, tMs: Long = 0, calibrated: Boolean = true, moving: Boolean = false) =
        OrientPacket(seq = 0, tMs = tMs, pitch = pitch, roll = 0.0, ax = 0.0, ay = 0.0, az = 1.0, calibrated = calibrated, moving = moving)

    @Test
    fun dummySamplesUsePhoneTimeAndProduceMinutes() = runTest {
        val clock = TestClock(Instant.parse("2026-10-27T09:15:00Z"))
        val rows = mutableListOf<PostureMinute>()
        val tracker = PostureTracker(PostureEngine(20.0, 400), clock, { rows += it })

        // Dummy kart: sıra numarası ve cihaz zamanı yok (tMs hep 0), alış anı sayılır
        repeat(300) { i ->
            val pitch = if (i < 150) 5.0 else 30.0
            tracker.onSample(BleSample(clock.elapsedNanos(), orient(pitch), hasSequence = false))
            clock.advanceMs(400)
        }
        tracker.stop()

        assertEquals(2, rows.size)
        assertEquals(60, rows[0].goodSeconds + rows[0].badSeconds)
        assertEquals(100, rows[0].score)
        assertEquals(0, rows[1].score)
        assertEquals(Instant.parse("2026-10-27T09:16:00Z"), rows[1].minuteStart)
    }

    @Test
    fun deviceTimeIsUsedWhenCardHasSequence() {
        val clock = TestClock(Instant.parse("2026-10-27T09:15:00Z"), nanos = 5_000_000_000)
        val sample = BleSample(clock.elapsedNanos(), orient(5.0, tMs = 1234))
        assertEquals(1234, sample.toPostureInput().timeMs)
        assertEquals(5000, BleSample(clock.elapsedNanos(), orient(5.0, tMs = 1234), hasSequence = false).toPostureInput().timeMs)
        val raw = RawPacket(0, 10, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, calibrated = true, moving = false)
        assertNull(BleSample(0, raw).toPostureInput().pitch)
    }

    @Test
    fun uncalibratedDeviceProducesNoRowsButReportsWhy() = runTest {
        val clock = TestClock(Instant.parse("2026-10-27T09:15:00Z"))
        val rows = mutableListOf<PostureMinute>()
        val tracker = PostureTracker(PostureEngine(20.0, 400), clock, { rows += it })
        repeat(200) { i ->
            tracker.onSample(BleSample(0, orient(5.0, tMs = 400L * i, calibrated = false)))
            clock.advanceMs(400)
        }
        assertEquals(PostureState.IGNORED, tracker.last!!.state)
        assertEquals(IgnoreReason.NOT_CALIBRATED, tracker.last!!.ignoreReason)
        tracker.stop()
        assertEquals(emptyList<PostureMinute>(), rows)
    }

    /**
     * Ek C #40: kas bölgeleri fuzzy modelden, yalnızca hareket anlarında. Öne
     * eğilip dönülen 10 Hz'lik tekrarlar dakikaya bölge değeri yazar; hareketli
     * örnekler (cihazın `moving` bayrağı) duruş için sayılmasa da modele girer.
     * Aynı dakikada dik ve hareketsiz kalınan süre satırın yazılmasını sağlar.
     */
    @Test
    fun movementMinutesCarryFuzzyRegionLoads() = runTest {
        val clock = TestClock(Instant.parse("2026-10-27T09:15:00Z"))
        val rows = mutableListOf<PostureMinute>()
        val tracker = PostureTracker(PostureEngine(20.0, 100), clock, { rows += it })
        tracker.fuzzy = FuzzyPipeline(FuzzyModelTest.loadModel(), ThetaMax(80.0, 30.0, 35.0, 35.0))

        var t = 0L
        fun angleAt(ms: Long): Double {
            val s = (ms % 10_000) / 1000.0 // 5 sn öne 60°, 5 sn dönüş
            return if (s < 5) 12.0 * s else 12.0 * (10 - s)
        }
        // 30 sn tekrar (hareketli), 30 sn dik ve hareketsiz
        repeat(600) { i ->
            val moving = i < 300
            val pitch = if (moving) angleAt(t) else 2.0
            tracker.onSample(BleSample(0, orient(pitch, tMs = t, moving = moving)))
            clock.advanceMs(100)
            t += 100
        }
        // İkinci dakika: yalnızca dik ve hareketsiz
        repeat(300) {
            tracker.onSample(BleSample(0, orient(2.0, tMs = t)))
            clock.advanceMs(100)
            t += 100
        }
        tracker.stop()

        assertEquals(2, rows.size)
        val loads = rows[0].regionLoads!!
        assertEquals(8, loads.size)
        assertTrue("öne eğilmede orta bel çalışır: $loads", loads.getValue("orta_bel_sag") > 0.5)
        assertEquals(loads.getValue("orta_bel_sag"), loads.getValue("orta_bel_sol"), 1e-9)
        assertTrue("karın pasif: $loads", loads.getValue("karin_on_sag") < 0.2)
        assertEquals("duruş için yalnızca hareketsiz 30 sn sayılır", 30, rows[0].goodSeconds + rows[0].badSeconds)
        assertNull("statik dakikada bölge değeri yok", rows[1].regionLoads)
    }

    @Test
    fun withoutThetaMaxThereAreNoRegionLoads() = runTest {
        val clock = TestClock(Instant.parse("2026-10-27T09:15:00Z"))
        val rows = mutableListOf<PostureMinute>()
        val tracker = PostureTracker(PostureEngine(20.0, 100), clock, { rows += it })
        repeat(300) { i ->
            tracker.onSample(BleSample(0, orient(if (i % 50 < 25) 30.0 else 5.0, tMs = 100L * i)))
            clock.advanceMs(100)
        }
        tracker.stop()
        assertNull(rows.single().regionLoads)
    }
}
