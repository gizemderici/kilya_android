package app.kilya.data.ble

import app.kilya.data.ble.protocol.missedPackets

/**
 * Akıştaki kaçan paket sayacı (İş 5.6). Saf Kotlin. 16 bit sıra numarası taşmasını
 * [missedPackets] ele alır; yeniden bağlanınca [reset] çağrılır, aradaki boşluk kaçan
 * sayılmaz (bağlantı yokken gelmeyen paket akış kaybı değil).
 */
class PacketCounter {
    private var lastSeq: Int? = null

    var received: Long = 0
        private set
    var missed: Long = 0
        private set

    fun onPacket(seq: Int) {
        lastSeq?.let { missed += missedPackets(it, seq) }
        lastSeq = seq
        received++
    }

    fun reset() {
        lastSeq = null
    }

    /** Kaçan / (alınan + kaçan); paket yoksa 0. */
    val lossRatio: Double
        get() = if (received + missed == 0L) 0.0 else missed.toDouble() / (received + missed)

    fun summary(): String =
        "alınan=$received kaçan=$missed oran=%.2f%%".format(java.util.Locale.ROOT, lossRatio * 100)
}
