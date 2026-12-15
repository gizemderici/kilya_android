package app.kilya.ui.profile

import app.kilya.data.ble.protocol.KilyaProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cihaz ayarlarında ölçüm aralığı: kayıtlı değer her zaman bir seçenekte görünür. */
class PeriodChoiceTest {

    @Test
    fun defaultPeriodIsAChoice() {
        assertTrue(KilyaProtocol.DEFAULT_PERIOD_MS in PERIOD_CHOICES)
        assertEquals(100, periodChoiceFor(100))
    }

    @Test
    fun choicesStayWithinFuzzyGap() {
        // Fuzzy açısal hız 1 sn'den uzun boşlukta sıfırlanır
        assertTrue(PERIOD_CHOICES.all { it < 1000 })
    }

    @Test
    fun unknownStoredValueSnapsToNearest() {
        assertEquals(400, periodChoiceFor(1000))
        assertEquals(100, periodChoiceFor(20))
        assertEquals(200, periodChoiceFor(250))
    }
}
