package app.kilya.data.ble.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID

/**
 * Kilya BLE protokolü v1 (Ek B). PC istemcisindeki `kilya_client/protocol.py`
 * ile birebir aynı; firmware deposundaki `docs/protocol.md` değişirse ikisi de
 * güncellenmeli. Saf Kotlin: Android'e bağlı değil, telefonsuz test edilir.
 *
 * Tüm çok baytlı alanlar **little-endian**.
 */
object KilyaProtocol {
    private fun uuid(short: Int) =
        UUID.fromString(String.format(Locale.ROOT, "7a1b%04x-3c5e-4f8a-9d2b-6e4c1a0b9f00", short))

    val SERVICE: UUID = uuid(0x0001)
    /** Telefon → cihaz komut (yazma). */
    val COMMAND: UUID = uuid(0x0002)
    /** Cihaz → telefon yanıt ve olaylar (bildirim). */
    val RESPONSE: UUID = uuid(0x0003)
    /** Cihaz → telefon örnek akışı (bildirim). */
    val DATA: UUID = uuid(0x0004)

    /** Ad kontrolü büyük-küçük harf duyarsız yapılmalı (Ek C #19). */
    const val DEVICE_NAME_PREFIX = "Kilya"

    const val CMD_GET_INFO: Int = 0x01
    const val CMD_CAL_START: Int = 0x10
    const val CMD_CAL_CLEAR: Int = 0x12
    const val CMD_STREAM_START: Int = 0x20
    const val CMD_STREAM_STOP: Int = 0x21
    const val EVT_CAL_PROGRESS: Int = 0x90
    const val EVT_CAL_DONE: Int = 0x91

    const val PACKET_ORIENT: Int = 0x01
    const val PACKET_RAW: Int = 0x02
    const val ORIENT_SIZE = 18
    const val RAW_SIZE = 20

    /** Veri paketlerindeki bayraklar. */
    const val FLAG_CALIBRATED = 0x01
    const val FLAG_MOVING = 0x02

    /** Varsayılan akış: 100 ms (10 Hz, fuzzy model ve backend varsayılanı), ORIENT. */
    const val DEFAULT_PERIOD_MS = 100
    const val DEFAULT_CAL_SECONDS = 2
}

/** Akış modu; cihaza gönderilen değer [code]. */
enum class StreamModeCode(val code: Int) {
    ORIENT(0x01),
    RAW(0x02);

    companion object {
        fun of(code: Int): StreamModeCode? = entries.firstOrNull { it.code == code }
    }
}

/** Cihazın yanıt durum kodları. Kullanıcıya gösterilecek metinler arayüz katmanında. */
enum class DeviceStatus(val code: Int) {
    OK(0x00),
    UNKNOWN_COMMAND(0x01),
    BAD_PARAMETER(0x02),
    /** Kalibrasyon sürüyor. */
    BUSY(0x03),
    /** Kalibrasyon sırasında hareket algılandı, kalibrasyon reddedildi. */
    MOVING(0x04),
    /** Flash'a yazılamadı. */
    STORAGE_ERROR(0x05),
    SENSOR_ERROR(0x06),
    /** Tanımsız kod (yeni firmware); [DeviceResponse] içinde ham kod da tutulur. */
    UNKNOWN(-1);

    companion object {
        fun of(code: Int): DeviceStatus = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/** Komut baytları (Command karakteristiğine yazılır). */
object Commands {
    fun getInfo(): ByteArray = byteArrayOf(KilyaProtocol.CMD_GET_INFO.toByte())

    fun calStart(seconds: Int = KilyaProtocol.DEFAULT_CAL_SECONDS): ByteArray {
        require(seconds in 1..255) { "seconds 1–255 olmalı" }
        return byteArrayOf(KilyaProtocol.CMD_CAL_START.toByte(), seconds.toByte())
    }

    fun calClear(): ByteArray = byteArrayOf(KilyaProtocol.CMD_CAL_CLEAR.toByte())

    /** `<BHB`: komut, periyot (uint16, ms), mod. Sunucu ayarı 20–5000 ms (İş 6.2). */
    fun streamStart(periodMs: Int = KilyaProtocol.DEFAULT_PERIOD_MS, mode: StreamModeCode = StreamModeCode.ORIENT): ByteArray {
        require(periodMs in 0..0xFFFF) { "periodMs uint16 olmalı" }
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            .put(KilyaProtocol.CMD_STREAM_START.toByte())
            .putShort(periodMs.toShort())
            .put(mode.code.toByte())
            .array()
    }

    fun streamStop(): ByteArray = byteArrayOf(KilyaProtocol.CMD_STREAM_STOP.toByte())
}
