package app.kilya.domain.fuzzy

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Yön, ω ve faz (PC `tests/test_fuzzy.py` → `TestKinematics`). */
class FuzzyPipelineTest {

    private val model = FuzzyModelTest.loadModel()
    private val tmax = ThetaMax(forward = 80.0, backward = 30.0, right = 35.0, left = 35.0)
    private fun pipeline() = FuzzyPipeline(model, tmax)

    @Test
    fun disabledWithoutThetaMax() {
        val p = FuzzyPipeline(model)
        assertNull(p.update(1000, 10.0, 0.0))
        assertNull(p.update(1100, 12.0, 0.0))
    }

    @Test
    fun directionAndSign() {
        val p = pipeline()
        mapOf(
            Direction.FORWARD to (40.0 to 0.0),
            Direction.BACKWARD to (-20.0 to 0.0),
            Direction.RIGHT to (0.0 to 20.0),
            Direction.LEFT to (0.0 to -20.0),
        ).forEach { (direction, angles) ->
            p.reset()
            var frame: FuzzyFrame? = null
            repeat(4) { frame = p.update(1000L + 100 * it, angles.first, angles.second) }
            assertEquals(direction, frame!!.direction)
        }
    }

    @Test
    fun directionNeedsTwoPacketsToChange() {
        val p = pipeline()
        p.update(0, 40.0, 0.0)
        assertEquals(Direction.FORWARD, p.update(100, 40.0, 0.0)!!.direction)
        assertEquals("tek paket yetmez", Direction.FORWARD, p.update(200, 0.0, 30.0)!!.direction)
        assertEquals(Direction.RIGHT, p.update(300, 0.0, 30.0)!!.direction)
    }

    @Test
    fun omegaAwayFromNeutralIsPositive() {
        val p = pipeline()
        mapOf(
            Direction.FORWARD to (2.0 to 0.0),
            Direction.BACKWARD to (-1.0 to 0.0),
            Direction.RIGHT to (0.0 to 1.0),
            Direction.LEFT to (0.0 to -1.0),
        ).forEach { (direction, step) ->
            p.reset()
            var frame: FuzzyFrame? = null
            repeat(4) { i -> frame = p.update(1000L + 100 * i, 10 * step.first + i * step.first, 10 * step.second + i * step.second) }
            assertTrue("$direction", frame!!.omegaN > 0)
            assertEquals("$direction", Phase.AWAY, frame!!.phase)
        }
    }

    @Test
    fun lateOrDuplicatePacketIsIgnored() {
        val p = pipeline()
        repeat(3) { p.update(1000L + 100 * it, 10.0 + it, 0.0) }
        assertNull("geç gelen paket", p.update(1150, 11.5, 0.0))
        assertNotNull("geçmiş korunur", p.update(1300, 13.0, 0.0))
    }

    /** Ek C #40 kararı: statik eğik duruşta (ω ≈ 0) bölge değeri yok. */
    @Test
    fun staticBentPostureGivesNoRegionValues() {
        val p = pipeline()
        var frame: FuzzyFrame? = null
        repeat(10) { frame = p.update(1000L + 100 * it, 40.0, 0.0) }
        assertEquals(Phase.TRANSITION, frame!!.phase)
        assertTrue(frame!!.inference.transition)
        assertTrue(frame!!.inference.regions.isEmpty())
    }

    /**
     * PC'deki `FuzzyPipeline`'ın 12 sentetik tekrardaki (4 yön × 3 tohum, 10 Hz)
     * her karesiyle aynı: yön, faz, θn, ωn (`kinematics_parity.txt`).
     */
    @Test
    fun matchesPcPipelineFrameByFrame() {
        var frames = 0
        for ((key, packets) in repetitions()) {
            val p = pipeline()
            for (packet in packets) {
                val got = p.update(packet.tMs, packet.pitch, packet.roll)
                val want = packet.expected
                if (want == null) {
                    assertNull("$key ${packet.tMs}", got)
                    continue
                }
                val label = "$key ${packet.tMs}"
                assertEquals(label, want[0], got!!.direction.code)
                assertEquals(label, want[1], got.phase.code)
                assertEquals(label, want[2].toDouble(), got.thetaN, 1e-5)
                assertEquals(label, want[3].toDouble(), got.omegaN, 1e-5)
                frames++
            }
        }
        assertTrue(frames > 1300)
    }

    /** PC `test_phase_detection_10hz`: protokol temposundaki tekrarlarda 10 Hz'de faz doğru. */
    @Test
    fun phaseDetectionAt10Hz() {
        for ((key, packets) in repetitions()) {
            val direction = Direction.of(key.dropLast(1))
            val p = pipeline()
            var hit = 0
            var total = 0
            var wrongDirection = 0
            var turn: Double? = null
            for (packet in packets) {
                val frame = p.update(packet.tMs, packet.pitch, packet.roll) ?: continue
                val expected = expectedPhase(packet.tCenter)
                if (expected == Phase.AWAY || expected == Phase.RETURN) {
                    total++
                    if (frame.phase == expected) hit++
                }
                if (turn == null && frame.phase == Phase.RETURN && packet.tCenter > 3.0) turn = packet.tCenter
                if (frame.thetaN > 0.2 && frame.direction != direction) wrongDirection++
            }
            val agreement = hit.toDouble() / total
            val turnError = turn?.minus(5.0) ?: Double.POSITIVE_INFINITY
            assertTrue("$key uyum $agreement", agreement >= 0.99)
            assertTrue("$key dönüş hatası $turnError", abs(turnError) < 0.25)
            assertEquals(key, 0, wrongDirection)
        }
    }

    /** Protokolün beklediği faz: tekrarın başından bu yana [t] saniye (PC `expected_phase`). */
    private fun expectedPhase(t: Double, tolerance: Double = 0.5, tInis: Double = 5.0): Phase? = when {
        t < tolerance || t > 2 * tInis + tolerance -> null
        t < tInis - tolerance -> Phase.AWAY
        t < tInis + tolerance -> Phase.TRANSITION
        t < 2 * tInis - tolerance -> Phase.RETURN
        else -> null
    }

    private class Packet(val tMs: Long, val pitch: Double, val roll: Double, val expected: List<String>?) {
        /**
         * Tekrar başından paket penceresinin ortasına kadar geçen süre: tekrar
         * 50 000 ms'de başlar, paket 108 Hz'de 11 örneğin ortalaması (PC'deki üretici).
         */
        val tCenter: Double get() = (tMs - 50_000) / 1000.0 - 11 / 108.0 / 2
    }

    /** "on0" → paketler; PC'deki `synthetic_repetition` ile üretildi. */
    private fun repetitions(): Map<String, List<Packet>> =
        javaClass.getResource("/fuzzy/kinematics_parity.txt")!!.readText(Charsets.UTF_8).lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line ->
                val (input, output) = line.split("|")
                val (key, t, pitch, roll) = input.split(";")
                key to Packet(t.toLong(), pitch.toDouble(), roll.toDouble(), output.takeIf { it != "-" }?.split(";"))
            }
            .groupBy({ it.first }, { it.second })
}
