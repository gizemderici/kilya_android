package app.kilya.domain

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Katman kuralı: `domain/` saf Kotlin kalır, Android sınıflarına bağlanmaz.
 * Böylece PostureEngine, MinuteAggregator gibi sınıflar telefonsuz test edilir.
 */
class DomainLayerTest {

    private val forbidden = listOf("import android.", "import androidx.")

    @Test
    fun domainDoesNotImportAndroid() {
        // Birim testleri modül klasöründe (app/) çalışır
        val domainDir = File("src/main/java/app/kilya/domain")
        assertTrue("domain klasörü bulunamadı: ${domainDir.absolutePath}", domainDir.isDirectory)

        val violations = domainDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { i, line ->
                    val trimmed = line.trim()
                    if (forbidden.any { trimmed.startsWith(it) }) {
                        "${file.relativeTo(domainDir)}:${i + 1}  $trimmed"
                    } else {
                        null
                    }
                }
            }
            .toList()

        assertTrue(
            "domain/ Android'e bağlanmamalı:\n" + violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }
}
