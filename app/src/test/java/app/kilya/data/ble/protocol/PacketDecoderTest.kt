package app.kilya.data.ble.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Altın test vektörleri: baytlar Python `struct` ile üretildi ve beklenen değerler
 * PC istemcisinin kendi çözücüsünden (`kilya_client/protocol.py`) alındı. Kotlin
 * çözücü aynı baytlardan aynı değerleri çıkarmalı.
 */
class PacketDecoderTest {

    private fun hex(s: String): ByteArray =
        s.split(" ").filter { it.isNotBlank() }.map { it.toInt(16).toByte() }.toByteArray()

    // ---- Komutlar ----

    @Test
    fun commandBytesMatchPcClient() {
        assertArrayEquals(hex("01"), Commands.getInfo())
        assertArrayEquals(hex("10 02"), Commands.calStart(2))
        assertArrayEquals(hex("12"), Commands.calClear())
        assertArrayEquals(hex("20 90 01 01"), Commands.streamStart(400, StreamModeCode.ORIENT))
        assertArrayEquals(hex("20 C8 00 02"), Commands.streamStart(200, StreamModeCode.RAW))
        assertArrayEquals(hex("20 88 13 01"), Commands.streamStart(5000, StreamModeCode.ORIENT))
        assertArrayEquals(hex("21"), Commands.streamStop())
    }

    // ---- Veri paketleri ----

    @Test
    fun orientWithExtremesAndFlags() {
        // seq 65535, t_ms 4e9 (uint32 üst yarı), negatif açı, az = int16 en küçük
        val p = PacketDecoder.decodeData(hex("01 03 FF FF 00 28 6B EE 2E FB F6 09 F1 FF D4 03 00 80"))
        assertEquals(
            OrientPacket(
                seq = 65535, tMs = 4_000_000_000L, pitch = -12.34, roll = 25.5,
                ax = -0.015, ay = 0.98, az = -32.768, calibrated = true, moving = true,
            ),
            p,
        )
    }

    @Test
    fun orientTypical() {
        val p = PacketDecoder.decodeData(hex("01 01 2A 00 40 E2 01 00 1A 04 C0 FE 0C 00 FB FF E9 03")) as OrientPacket
        assertEquals(42, p.seq)
        assertEquals(123_456L, p.tMs)
        assertEquals(10.5, p.pitch, 0.0)
        assertEquals(-3.2, p.roll, 0.0)
        assertEquals(1.001, p.az, 0.0)
        assertTrue(p.calibrated)
        assertEquals(false, p.moving)
    }

    @Test
    fun raw() {
        val p = PacketDecoder.decodeData(hex("02 00 07 00 E8 03 00 00 E8 03 30 F8 FF 7F 2E FB 05 00 FF 7F"))
        assertEquals(
            RawPacket(
                seq = 7, tMs = 1000, ax = 1.0, ay = -2.0, az = 32.767,
                gx = -123.4, gy = 0.5, gz = 3276.7, calibrated = false, moving = false,
            ),
            p,
        )
    }

    @Test
    fun shortOrUnknownPacketsAreNullNotCrash() {
        assertNull("17 bayt ORIENT", PacketDecoder.decodeData(hex("01 03 FF FF 00 28 6B EE 2E FB F6 09 F1 FF D4 03 00")))
        assertNull("bilinmeyen tür", PacketDecoder.decodeData(hex("09 03 FF FF 00 28 6B EE 2E FB F6 09 F1 FF D4 03 00 80")))
        assertNull("19 bayt RAW", PacketDecoder.decodeData(hex("02 00 07 00 E8 03 00 00 E8 03 30 F8 FF 7F 2E FB 05 00 FF")))
        assertNull("boş", PacketDecoder.decodeData(ByteArray(0)))
        // Rastgele baytlarla hiçbir zaman istisna fırlatmamalı
        val random = java.util.Random(1)
        repeat(5_000) {
            val bytes = ByteArray(random.nextInt(25)).also(random::nextBytes)
            PacketDecoder.decodeData(bytes)
            PacketDecoder.decodeResponse(bytes)
        }
    }

    // ---- Yanıtlar ve olaylar ----

    @Test
    fun getInfo() {
        assertEquals(
            DeviceResponse.DeviceInfo(
                protocolVersion = 1, firmwareVersion = "1.2.3", calibrated = true, streaming = true,
                periodMs = 400, mode = StreamModeCode.ORIENT,
            ),
            PacketDecoder.decodeResponse(hex("01 00 01 01 02 03 03 90 01 01")),
        )
    }

    @Test
    fun calibrationProgress() {
        assertEquals(DeviceResponse.CalibrationProgress(55), PacketDecoder.decodeResponse(hex("90 37")))
    }

    @Test
    fun calibrationDoneOk() {
        val r = PacketDecoder.decodeResponse(hex("91 00 5E 01 D6 FF 12 00 05 00")) as DeviceResponse.CalibrationDone
        assertTrue(r.ok)
        assertEquals(3.5, r.mountTiltDeg!!, 0.0)
        assertEquals(-0.42, r.gyroBiasX!!, 0.0)
        assertEquals(0.18, r.gyroBiasY!!, 0.0)
        assertEquals(0.05, r.gyroBiasZ!!, 0.0)
    }

    @Test
    fun calibrationRejectedBecauseOfMovement() {
        val r = PacketDecoder.decodeResponse(hex("91 04 00 00 00 00 00 00 00 00")) as DeviceResponse.CalibrationDone
        assertEquals(DeviceStatus.MOVING, r.status)
        assertNull("Başarısız kalibrasyonun değerleri kullanılmamalı", r.mountTiltDeg)
    }

    @Test
    fun commandAcksAndErrors() {
        assertEquals(
            DeviceResponse.CommandResult(KilyaProtocol.CMD_STREAM_START, DeviceStatus.OK, 0),
            PacketDecoder.decodeResponse(hex("20 00")),
        )
        assertEquals(
            DeviceResponse.CommandResult(KilyaProtocol.CMD_CAL_START, DeviceStatus.BUSY, 3),
            PacketDecoder.decodeResponse(hex("10 03")),
        )
        // GET_INFO hatası ayrıntısız yanıt olarak gelir
        assertEquals(
            DeviceResponse.CommandResult(KilyaProtocol.CMD_GET_INFO, DeviceStatus.SENSOR_ERROR, 6),
            PacketDecoder.decodeResponse(hex("01 06")),
        )
        // Yeni firmware'in tanımsız kodu: çökmez, ham kod korunur
        val unknown = PacketDecoder.decodeResponse(hex("20 2A")) as DeviceResponse.CommandResult
        assertEquals(DeviceStatus.UNKNOWN, unknown.status)
        assertEquals(42, unknown.rawStatus)
    }

    // ---- Sıra numarası ----

    @Test
    fun missedPacketsHandlesWrapAround() {
        assertEquals(0, missedPackets(10, 11))
        assertEquals(3, missedPackets(10, 14))
        assertEquals(0, missedPackets(65535, 0))
        assertEquals(1, missedPackets(65534, 0))
        assertEquals(5, missedPackets(65533, 3))
        assertEquals("tekrar gelen paket", 0, missedPackets(10, 10))
        assertEquals("cihaz yeniden başladı (numara geri gitti)", 0, missedPackets(5000, 3))
    }

    // ---- Dummy kart ----

    @Test
    fun dummyTextGoldenVector() {
        assertEquals(DummyProtocol.Reading(0.0, -10.5), DummyProtocol.decode(hex("50 3A 2B 30 2E 30 20 52 3A 2D 31 30 2E 35")))
        assertEquals(DummyProtocol.Reading(12.25, 3.0), DummyProtocol.decode("P:12.25 R:+3".toByteArray()))
        assertNull(DummyProtocol.decode("merhaba".toByteArray()))
        assertNull(DummyProtocol.decode(ByteArray(0)))
    }

    @Test
    fun uuidsMatchProtocol() {
        assertEquals("7a1b0001-3c5e-4f8a-9d2b-6e4c1a0b9f00", KilyaProtocol.SERVICE.toString())
        assertEquals("7a1b0004-3c5e-4f8a-9d2b-6e4c1a0b9f00", KilyaProtocol.DATA.toString())
        assertEquals("4b490002-0000-0000-0000-000000000000", DummyProtocol.DATA.toString())
    }
}
