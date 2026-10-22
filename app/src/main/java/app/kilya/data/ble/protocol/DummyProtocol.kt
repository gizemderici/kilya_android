package app.kilya.data.ble.protocol

import java.util.UUID

/**
 * Geçici dummy kartın protokolü (Ek B sonundaki tablo, 22 Ekim nRF Connect testi).
 * Gerçek protokol değil: komut kanalı yok, veri ASCII metin (`P:+0.0 R:-10.5`).
 * Kart gerçek protokole geçince bu dosya ve onu kullanan istemci silinir.
 */
object DummyProtocol {
    val SERVICE: UUID = UUID.fromString("4b490001-0000-0000-0000-000000000000")
    /** Tek kanal: bildirim + okuma, yazma yok. */
    val DATA: UUID = UUID.fromString("4b490002-0000-0000-0000-000000000000")

    private val PATTERN = Regex("""P:\s*([+-]?\d+(?:\.\d+)?)\s+R:\s*([+-]?\d+(?:\.\d+)?)""")

    /** Dummy karttan gelen tek ölçüm; `seq`, `t_ms`, bayrak yok (Ek C #18). */
    data class Reading(val pitch: Double, val roll: Double)

    /** ASCII `"P:+0.0 R:-10.5"` → (0.0, −10.5). Biçim dışıysa null. */
    fun decode(bytes: ByteArray): Reading? {
        val text = bytes.toString(Charsets.US_ASCII)
        val match = PATTERN.find(text) ?: return null
        val pitch = match.groupValues[1].toDoubleOrNull() ?: return null
        val roll = match.groupValues[2].toDoubleOrNull() ?: return null
        return Reading(pitch, roll)
    }
}
