package app.kilya.domain.model

import java.time.Instant

data class Device(
    /** Sunucudaki kimlik (UUID); sonraki tüm isteklerde bu kullanılır. */
    val id: String,
    /** Cihazın kendi kimliği (BLE adresi; Ek C #6). */
    val hardwareId: String,
    val name: String,
    val firmwareVersion: String?,
    val protocolVersion: Int?,
    val lastSeenAt: Instant?,
)

enum class StreamMode { ORIENT, RAW }

enum class VibrationMode { OFF, SOFT, STRONG, PATTERN }

/** Sunucuda cihaz başına saklanan ayarlar (İş 6.2). Sınırlar backend'le aynı. */
data class DeviceSettings(
    val streamPeriodMs: Int,
    val streamMode: StreamMode,
    /** Derece, en fazla 1 ondalık (backend `maxDecimalPlaces: 1`). */
    val angleThresholdDeg: Double,
    val holdSeconds: Int,
    val vibrationMode: VibrationMode,
) {
    companion object {
        val STREAM_PERIOD_MS = 20..5000
        val ANGLE_THRESHOLD_DEG = 5.0..45.0
        val HOLD_SECONDS = 1..60
    }
}

/** Cihazın `EVT_CAL_DONE` olayından gelen değerler (dördü de /100 edilmiş). */
data class NewCalibration(
    val mountTiltDeg: Double,
    val gyroBiasX: Double,
    val gyroBiasY: Double,
    val gyroBiasZ: Double,
)

data class Calibration(
    val id: String,
    val values: NewCalibration,
    val isActive: Boolean,
    val createdAt: Instant,
)
