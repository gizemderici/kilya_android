package app.kilya.domain

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Katman kuralı: `domain/` ve BLE protokol çözücüsü (`data/ble/protocol/`) saf
 * Kotlin kalır, Android sınıflarına bağlanmaz. Böylece PostureEngine,
 * MinuteAggregator ve paket çözücü telefonsuz test edilir.
 */
class DomainLayerTest {

    private val forbidden = listOf("import android.", "import androidx.")

    @Test
    fun domainDoesNotImportAndroid() = assertPureKotlin("src/main/java/app/kilya/domain")

    @Test
    fun bleProtocolDoesNotImportAndroid() = assertPureKotlin("src/main/java/app/kilya/data/ble/protocol")

    private fun assertPureKotlin(path: String) {
        // Birim testleri modül klasöründe (app/) çalışır
        val dir = File(path)
        assertTrue("klasör bulunamadı: ${dir.absolutePath}", dir.isDirectory)

        val violations = dir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { i, line ->
                    val trimmed = line.trim()
                    if (forbidden.any { trimmed.startsWith(it) }) {
                        "${file.relativeTo(dir)}:${i + 1}  $trimmed"
                    } else {
                        null
                    }
                }
            }
            .toList()

        assertTrue(
            "$path Android'e bağlanmamalı:\n" + violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }
}
