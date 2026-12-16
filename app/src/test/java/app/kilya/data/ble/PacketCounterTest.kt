package app.kilya.data.ble

import org.junit.Assert.assertEquals
import org.junit.Test

/** Kaçan paket sayacı (İş 5.6): boşluk, 16 bit taşma, yeniden bağlanma. */
class PacketCounterTest {

    @Test
    fun countsGapsAcrossWrap() {
        val c = PacketCounter()
        listOf(65533, 65534, 0, 3, 4).forEach(c::onPacket) // 65535 ve 1, 2 kaçtı
        assertEquals(5, c.received)
        assertEquals(3, c.missed)
        assertEquals(3.0 / 8, c.lossRatio, 1e-9)
    }

    @Test
    fun reconnectGapIsNotLoss() {
        val c = PacketCounter()
        c.onPacket(10)
        c.onPacket(11)
        c.reset()
        c.onPacket(500)
        assertEquals(0, c.missed)
        assertEquals("alınan=3 kaçan=0 oran=0.00%", c.summary())
    }
}
