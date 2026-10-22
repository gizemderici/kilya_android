package app.kilya.data.ble.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Data karakteristiğinden gelen örnek. */
sealed interface DevicePacket {
    /** 16 bit sıra numarası; 65535'ten sonra 0'a döner. */
    val seq: Int
    /** Cihazın açılışından beri geçen süre (ms, uint32); gerçek saat değil. */
    val tMs: Long
    val calibrated: Boolean
    val moving: Boolean
}

/** ORIENT (0x01, 18 bayt): açılar °, ivme g (sensör ekseni). */
data class OrientPacket(
    override val seq: Int,
    override val tMs: Long,
    val pitch: Double,
    val roll: Double,
    val ax: Double,
    val ay: Double,
    val az: Double,
    override val calibrated: Boolean,
    override val moving: Boolean,
) : DevicePacket

/** RAW (0x02, 20 bayt): ivme g, jiroskop °/s. */
data class RawPacket(
    override val seq: Int,
    override val tMs: Long,
    val ax: Double,
    val ay: Double,
    val az: Double,
    val gx: Double,
    val gy: Double,
    val gz: Double,
    override val calibrated: Boolean,
    override val moving: Boolean,
) : DevicePacket

/** Response karakteristiğinden gelen yanıt ya da olay. */
sealed interface DeviceResponse {
    /** Bir komutun yanıtı (`[op, status]`); GET_INFO'nun ayrıntılısı [DeviceInfo]. */
    data class CommandResult(val opcode: Int, val status: DeviceStatus, val rawStatus: Int) : DeviceResponse {
        val ok: Boolean get() = status == DeviceStatus.OK
    }

    data class DeviceInfo(
        val protocolVersion: Int,
        /** `ma.mi.pa` */
        val firmwareVersion: String,
        val calibrated: Boolean,
        val streaming: Boolean,
        val periodMs: Int,
        val mode: StreamModeCode?,
    ) : DeviceResponse

    /** Kalibrasyon ilerlemesi (komuta bağlı değil, asenkron olay). */
    data class CalibrationProgress(val percent: Int) : DeviceResponse

    /**
     * Kalibrasyon bitti. [status] OK değilse değerler anlamsız; `null`.
     * Değerler zaten /100 edilmiş: `POST /devices/:id/calibrations` gövdesi (İş 6.3).
     */
    data class CalibrationDone(
        val status: DeviceStatus,
        val rawStatus: Int,
        val mountTiltDeg: Double?,
        val gyroBiasX: Double?,
        val gyroBiasY: Double?,
        val gyroBiasZ: Double?,
    ) : DeviceResponse {
        val ok: Boolean get() = status == DeviceStatus.OK
    }
}

/**
 * Bayt dizilerini çözer. Bilinmeyen ya da kısa paket **null** döner, istisna
 * fırlatmaz: BLE'den gelen veri bozuk olabilir, uygulama çökmemeli.
 */
object PacketDecoder {

    fun decodeData(p: ByteArray): DevicePacket? {
        if (p.isEmpty()) return null
        val b = ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN)
        return when {
            p[0].u8() == KilyaProtocol.PACKET_ORIENT && p.size >= KilyaProtocol.ORIENT_SIZE -> {
                b.get()
                val flags = b.get().u8()
                OrientPacket(
                    seq = b.short.u16(),
                    tMs = b.int.u32(),
                    pitch = b.short / 100.0,
                    roll = b.short / 100.0,
                    ax = b.short / 1000.0,
                    ay = b.short / 1000.0,
                    az = b.short / 1000.0,
                    calibrated = flags and KilyaProtocol.FLAG_CALIBRATED != 0,
                    moving = flags and KilyaProtocol.FLAG_MOVING != 0,
                )
            }
            p[0].u8() == KilyaProtocol.PACKET_RAW && p.size >= KilyaProtocol.RAW_SIZE -> {
                b.get()
                val flags = b.get().u8()
                RawPacket(
                    seq = b.short.u16(),
                    tMs = b.int.u32(),
                    ax = b.short / 1000.0,
                    ay = b.short / 1000.0,
                    az = b.short / 1000.0,
                    gx = b.short / 10.0,
                    gy = b.short / 10.0,
                    gz = b.short / 10.0,
                    calibrated = flags and KilyaProtocol.FLAG_CALIBRATED != 0,
                    moving = flags and KilyaProtocol.FLAG_MOVING != 0,
                )
            }
            else -> null
        }
    }

    fun decodeResponse(p: ByteArray): DeviceResponse? {
        if (p.isEmpty()) return null
        val op = p[0].u8()
        // Python istemcisi gibi: durum baytı yoksa 0xFF (bilinmeyen) sayılır
        val rawStatus = if (p.size > 1) p[1].u8() else 0xFF
        val b = ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN)

        return when {
            op == KilyaProtocol.EVT_CAL_PROGRESS -> DeviceResponse.CalibrationProgress(percent = rawStatus)

            op == KilyaProtocol.EVT_CAL_DONE && p.size >= 10 -> {
                b.position(2)
                val ok = rawStatus == DeviceStatus.OK.code
                val tilt = b.short / 100.0
                val bx = b.short / 100.0
                val by = b.short / 100.0
                val bz = b.short / 100.0
                DeviceResponse.CalibrationDone(
                    status = DeviceStatus.of(rawStatus),
                    rawStatus = rawStatus,
                    mountTiltDeg = tilt.takeIf { ok },
                    gyroBiasX = bx.takeIf { ok },
                    gyroBiasY = by.takeIf { ok },
                    gyroBiasZ = bz.takeIf { ok },
                )
            }

            op == KilyaProtocol.CMD_GET_INFO && rawStatus == 0 && p.size >= 10 -> {
                b.position(2)
                val protocol = b.get().u8()
                val major = b.get().u8()
                val minor = b.get().u8()
                val patch = b.get().u8()
                // GET_INFO'da bayraklar farklı: bit 0 kalibre, bit 1 akış açık
                val flags = b.get().u8()
                DeviceResponse.DeviceInfo(
                    protocolVersion = protocol,
                    firmwareVersion = "$major.$minor.$patch",
                    calibrated = flags and 0x01 != 0,
                    streaming = flags and 0x02 != 0,
                    periodMs = b.short.u16(),
                    mode = StreamModeCode.of(b.get().u8()),
                )
            }

            else -> DeviceResponse.CommandResult(opcode = op, status = DeviceStatus.of(rawStatus), rawStatus = rawStatus)
        }
    }

    private fun Byte.u8(): Int = toInt() and 0xFF
    private fun Short.u16(): Int = toInt() and 0xFFFF
    private fun Int.u32(): Long = toLong() and 0xFFFFFFFFL
}

/**
 * 16 bit sıra numarasında iki paket arasında kaçan paket sayısı (65535 → 0
 * taşmasını doğru sayar). Aynı ya da geri giden numara (yeniden bağlanma,
 * cihaz yeniden başladı) kaçan sayılmaz: 0 döner (İş 5.6).
 */
fun missedPackets(previousSeq: Int, currentSeq: Int): Int {
    val gap = (currentSeq - previousSeq - 1) and 0xFFFF
    // Yarısından büyük fark: numara geri gitmiş (ör. cihaz yeniden başladı)
    return if (gap >= 0x8000) 0 else gap
}
