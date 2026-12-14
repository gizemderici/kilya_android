package app.kilya.data.ble.fake

import kotlin.math.sin
import kotlin.random.Random

/**
 * Sahte cihazın o anki ölçümü (montaj eğimi düşülmüş, kalibre edilmiş değerler).
 * [accel] ivme büyüklüğü (g): durgunken 1; serbest düşmede ~0, çarpmada 1'in çok üstü.
 */
data class FakeReading(val pitch: Double, val roll: Double, val moving: Boolean = false, val accel: Double = 1.0)

/**
 * Sahte cihazın ne ölçtüğü. [index] akış başından beri kaçıncı örnek,
 * [elapsedMs] akış başından beri geçen süre.
 */
fun interface Scenario {
    fun reading(index: Int, elapsedMs: Long): FakeReading

    companion object {
        /** Dik oturuş: pitch ~5°, küçük titreşimle. */
        fun good(seed: Int = 1): Scenario = noisy(seed) { _ -> FakeReading(pitch = 5.0, roll = 1.0) }

        /** Öne eğik (kötü) duruş: pitch ~28°. */
        fun bad(seed: Int = 2): Scenario = noisy(seed) { _ -> FakeReading(pitch = 28.0, roll = -4.0) }

        /** Yürüme/hareket: açılar hızla değişir, `moving` bayrağı açık. */
        fun moving(): Scenario = Scenario { _, elapsedMs ->
            val t = elapsedMs / 1000.0
            FakeReading(pitch = 10 + 8 * sin(t * 6), roll = 6 * sin(t * 4), moving = true)
        }

        /**
         * Gerçekçi döngü: 30 sn iyi → 15 sn kötü → 5 sn hareket, tekrar.
         * Uyarı (İş 11.1) ve dakika özeti (İş 7.3) bununla denenebilir.
         */
        fun mixed(): Scenario {
            val good = good()
            val bad = bad()
            val moving = moving()
            return Scenario { index, elapsedMs ->
                when ((elapsedMs / 1000) % 50) {
                    in 0 until 30 -> good.reading(index, elapsedMs)
                    in 30 until 45 -> bad.reading(index, elapsedMs)
                    else -> moving.reading(index, elapsedMs)
                }
            }
        }

        /**
         * Öne eğilip dönme tekrarları (Ek C #40, fuzzy kas katılımı): 5 sn'de
         * [peakDeg]'e kadar öne, 5 sn'de dik duruşa, sonra 5 sn dik ve hareketsiz.
         * Hareket sırasında `moving` açık; duruş için sayılmaz ama kas modeline girer.
         */
        fun exercise(peakDeg: Double = 60.0): Scenario = Scenario { _, elapsedMs ->
            val t = (elapsedMs % 15_000) / 1000.0
            when {
                t < 5 -> FakeReading(pitch = peakDeg * t / 5, roll = 0.5, moving = true)
                t < 10 -> FakeReading(pitch = peakDeg * (10 - t) / 5, roll = 0.5, moving = true)
                else -> FakeReading(pitch = 3.0, roll = 0.5)
            }
        }

        /**
         * Düşme (Aşama 13): ilk çağrıdan itibaren 5 örnek dik oturuş, 1 örnek serbest
         * düşme, 1 örnek çarpma, sonra yerde yan yatar hâlde hareketsiz. Çalışırken
         * atanabilir; düşme atandığı andan sayılır.
         */
        fun fall(seed: Int = 3): Scenario {
            val random = Random(seed)
            var start: Int? = null
            return Scenario { index, _ ->
                val i = index - (start ?: index.also { start = it })
                val jitter = random.nextDouble(-1.0, 1.0)
                when {
                    i < 5 -> FakeReading(pitch = 5.0 + jitter, roll = 1.0)
                    i == 5 -> FakeReading(pitch = 30.0, roll = 10.0, moving = true, accel = 0.1)
                    i == 6 -> FakeReading(pitch = 70.0, roll = 20.0, moving = true, accel = 3.2)
                    else -> FakeReading(pitch = 80.0 + jitter, roll = 15.0)
                }
            }
        }

        private fun noisy(seed: Int, base: (Long) -> FakeReading): Scenario {
            val random = Random(seed)
            return Scenario { _, elapsedMs ->
                val r = base(elapsedMs)
                r.copy(pitch = r.pitch + random.nextDouble(-1.5, 1.5), roll = r.roll + random.nextDouble(-1.0, 1.0))
            }
        }
    }
}

/**
 * PC istemcisinin kaydettiği CSV'yi örnek örnek tekrar oynatır, sona gelince
 * baştan başlar. Kullanılan sütunlar: `pitch_dev_deg`, `roll_dev_deg`, `moving`
 * (yoksa `false`). Diğer sütunlar yok sayılır.
 */
class CsvScenario private constructor(private val rows: List<FakeReading>) : Scenario {

    val size: Int get() = rows.size

    override fun reading(index: Int, elapsedMs: Long): FakeReading = rows[Math.floorMod(index, rows.size)]

    companion object {
        fun parse(text: String): CsvScenario {
            val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            require(lines.size >= 2) { "CSV en az başlık ve bir satır içermeli" }
            val header = lines.first().split(',').map { it.trim() }
            val pitchCol = header.indexOf("pitch_dev_deg")
            val rollCol = header.indexOf("roll_dev_deg")
            val movingCol = header.indexOf("moving")
            require(pitchCol >= 0 && rollCol >= 0) { "CSV'de pitch_dev_deg ve roll_dev_deg sütunları olmalı" }

            val rows = lines.drop(1).mapNotNull { line ->
                val cells = line.split(',').map { it.trim() }
                val pitch = cells.getOrNull(pitchCol)?.toDoubleOrNull() ?: return@mapNotNull null
                val roll = cells.getOrNull(rollCol)?.toDoubleOrNull() ?: return@mapNotNull null
                val moving = cells.getOrNull(movingCol)?.let { it == "1" || it.equals("true", ignoreCase = true) } ?: false
                FakeReading(pitch, roll, moving)
            }
            require(rows.isNotEmpty()) { "CSV'de okunabilir satır yok" }
            return CsvScenario(rows)
        }
    }
}
