package app.kilya.domain.fuzzy

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ek C #40: PC'deki fuzzy modelle birebir aynı sonuç (Kilya_Client `tests/test_fuzzy.py`). */
class FuzzyModelTest {

    private val model = loadModel()

    private fun resource(name: String): List<String> =
        javaClass.getResource("/fuzzy/$name")!!.readText(Charsets.UTF_8).lines()

    @Test
    fun configMatchesPcClient() {
        assertEquals("0.1-ornek+r3", model.version)
        assertEquals(14, model.rules.size)
        assertEquals(8, RegionSide.ALL.size)
        assertEquals("orta_bel_sag", RegionSide(BodyRegion.MID_BACK, Side.RIGHT).id)
    }

    /** Araştırma devrindeki 11 vektör (`tests/reference/test_vectors.txt`). */
    @Test
    fun elevenReferenceVectors() {
        val head = Regex("""^### \('(\w+)', ([-\d.]+), ([-\d.]+), ([-\d.]+)\)\s+θn=([\d.]+) ωn=([-\d.]+) → (\w+)""")
        val row = Regex("""^\s+(\w+)\s+(sag|sol)\s+(\w+)\s+güç=([\d.]+)\s+katılım=([\d.]+)""")
        data class Case(val input: List<String>, val thetaN: Double, val omegaN: Double, val kind: String, val expected: MutableMap<String, Triple<String, Double, Double>>)
        val cases = mutableListOf<Case>()
        for (line in resource("test_vectors.txt")) {
            head.find(line)?.let { m ->
                val g = m.groupValues
                cases += Case(g.subList(1, 5), g[5].toDouble(), g[6].toDouble(), g[7], mutableMapOf())
            } ?: row.find(line)?.let { m ->
                val g = m.groupValues
                cases.last().expected["${g[1]}_${g[2]}"] = Triple(g[3], g[4].toDouble(), g[5].toDouble())
            }
        }
        assertEquals(11, cases.size)

        for (c in cases) {
            val label = c.input.toString()
            val (thetaN, omegaN) = model.normalize(c.input[1].toDouble(), c.input[2].toDouble(), c.input[3].toDouble())
            assertEquals(label, c.thetaN, thetaN, 0.0005)
            assertEquals(label, c.omegaN, omegaN, 0.0051) // dosyada 2 basamak
            val res = model.infer(Direction.of(c.input[0]), thetaN, omegaN)
            assertEquals(label, c.kind == "gecis", res.transition)
            if (res.transition) {
                assertTrue(res.regions.isEmpty())
                continue
            }
            for (rs in RegionSide.ALL) {
                // Referansın listelemediği bölgede kural ateşlenmedi: pasif, 0
                val (type, strength, part) = c.expected[rs.id] ?: Triple("pasif", 0.0, 0.0)
                val got = res.regions.getValue(rs)
                assertEquals("$label ${rs.id}", type, got.type.code)
                assertEquals("$label ${rs.id}", strength, got.strength, 0.001)
                assertEquals("$label ${rs.id}", part, got.participation, 0.01)
            }
        }
    }

    /** Elle kontrol (PC `test_hand_check_vector_1`): R2a, R1'i yener. */
    @Test
    fun handCheckVectorOne() {
        val mt = model.thetaMemberships(0.675)
        assertEquals(0.125, mt.getValue("orta"), 1e-9)
        assertEquals(0.625, mt.getValue("yuksek"), 1e-9)
        val r = model.infer(Direction.FORWARD, 0.675, 0.75).regions.getValue(RegionSide(BodyRegion.MID_BACK, Side.RIGHT))
        assertEquals(ContractionType.PASSIVE, r.type)
        assertEquals(setOf("R1", "R2a"), r.rules.toSet())
    }

    /**
     * Referans uygulamanın rastgele 600 girdi ve 3 eşit güç durumundaki sonucu
     * (`reference_parity.txt`, Kilya_Client `kilya_fuzzy_ref.py` ile üretildi).
     */
    @Test
    fun matchesReferenceOnRandomInputs() {
        val lines = resource("reference_parity.txt").filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(603, lines.size)
        for (line in lines) {
            val (input, kind, regions) = line.split("|")
            val (dir, theta, omega, tmax) = input.split(";")
            val (thetaN, omegaN) = model.normalize(theta.toDouble(), omega.toDouble(), tmax.toDouble())
            val got = model.infer(Direction.of(dir), thetaN, omegaN)
            assertEquals(line, kind == "gecis", got.transition)
            if (regions.isEmpty()) continue
            for (r in regions.split(",")) {
                val (region, side, type, strength, part) = r.split(":")
                val g = got.regions.getValue(RegionSide(BodyRegion.of(region), if (side == "sag") Side.RIGHT else Side.LEFT))
                if (type == "-") {
                    assertEquals(line, RegionResult.NONE, g)
                    continue
                }
                assertEquals("$line $region $side", type, g.type.code)
                assertEquals("$line $region $side", strength.toDouble(), g.strength, 0.0006)
                assertEquals("$line $region $side", part.toDouble(), g.participation, 0.0051)
            }
        }
    }

    companion object {
        /** Uygulamanın kullandığı dosyalar: `app/src/main/assets/fuzzy/`. */
        fun loadModel(): FuzzyModel {
            val dir = File("src/main/assets/fuzzy")
            return FuzzyModel.fromJson(
                File(dir, "fuzzy_params.json").readText(Charsets.UTF_8),
                File(dir, "fuzzy_rules.json").readText(Charsets.UTF_8),
            )
        }
    }
}
