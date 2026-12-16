package app.kilya.data.repository

import app.kilya.api.model.AuthUserDto
import app.kilya.api.model.CalibrationResponseDto
import app.kilya.api.model.ConsentResponseDto
import app.kilya.api.model.DailyStatDto
import app.kilya.api.model.DeviceResponseDto
import app.kilya.api.model.DeviceSettingsResponseDto
import app.kilya.api.model.FallEventResponseDto
import app.kilya.api.model.GoalDto
import app.kilya.api.model.GoalResponseDto
import app.kilya.api.model.PostureBatchResultDto
import app.kilya.api.model.PostureMinuteDto
import app.kilya.api.model.PostureMinuteResponseDto
import app.kilya.api.model.PutDeviceSettingsDto
import app.kilya.api.model.RecommendationDto
import app.kilya.api.model.ThetaMaxResponseDto
import app.kilya.api.model.TodayStatsDto
import app.kilya.api.model.UpdateProfileDto
import app.kilya.api.model.UserResponseDto
import app.kilya.api.model.WeeklyStatDto
import app.kilya.domain.fuzzy.ThetaMax
import app.kilya.domain.model.AuthUser
import app.kilya.domain.model.BatchResult
import app.kilya.domain.model.Calibration
import app.kilya.domain.model.Consent
import app.kilya.domain.model.ConsentType
import app.kilya.domain.model.ClearableProfileField
import app.kilya.domain.model.DailyStat
import app.kilya.domain.model.Device
import app.kilya.domain.model.DeviceSettings
import app.kilya.domain.model.FallEvent
import app.kilya.domain.model.FallStatus
import app.kilya.domain.model.Goal
import app.kilya.domain.model.GoalProgress
import app.kilya.domain.model.Gender
import app.kilya.domain.model.GoalType
import app.kilya.domain.model.NewCalibration
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.ProfileUpdate
import app.kilya.domain.model.Recommendation
import app.kilya.domain.model.StoredPostureMinute
import app.kilya.domain.model.StreamMode
import app.kilya.domain.model.TodayStats
import app.kilya.domain.model.User
import app.kilya.domain.model.VibrationMode
import app.kilya.domain.model.WeeklyStat
import app.kilya.domain.model.toAppInstant
import app.kilya.domain.model.toIsoUtc
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import app.kilya.api.ApiJson

/*
 * Üretilen API modelleri ↔ uygulama modelleri. Spec'te tam sayılar `number`
 * olduğu için API tarafında Double; uygulamada Int (Ek C #15).
 */

private fun Double.asInt(): Int = roundToInt()

/** Açılar sunucuda en fazla 2 ondalık kabul ediliyor. */
private fun Double.twoDecimals(): Double = (this * 100).roundToInt() / 100.0

internal fun AuthUserDto.toDomain() = AuthUser(id = id, email = email, isAnonymous = isAnonymous)

internal fun UserResponseDto.toDomain() = User(
    id = id,
    email = email,
    isAnonymous = isAnonymous,
    displayName = displayName,
    birthYear = birthYear?.asInt(),
    heightCm = heightCm?.asInt(),
    weightKg = weightKg?.asInt(),
    timezone = timezone,
    hasPassword = hasPassword,
    hasGoogle = hasGoogle,
    gender = gender?.let { Gender.valueOf(it.name) },
)

internal fun ProfileUpdate.toDto() = UpdateProfileDto(
    displayName = displayName,
    birthYear = birthYear?.toDouble(),
    heightCm = heightCm?.toDouble(),
    weightKg = weightKg?.toDouble(),
    timezone = timezone,
    gender = gender?.let { UpdateProfileDto.Gender.valueOf(it.name) },
)

/** Silinen alanlar açık `null`'la; diğerleri [toDto] ile aynı (Ek C #21). */
internal fun ProfileUpdate.toClearingBody(): JsonObject = buildJsonObject {
    ApiJson.encodeToJsonElement(UpdateProfileDto.serializer(), toDto()).jsonObject.forEach { (k, v) -> put(k, v) }
    clear.forEach { put(it.jsonKey, JsonNull) }
}

private val ClearableProfileField.jsonKey: String
    get() = when (this) {
        ClearableProfileField.DISPLAY_NAME -> "displayName"
        ClearableProfileField.BIRTH_YEAR -> "birthYear"
        ClearableProfileField.HEIGHT -> "heightCm"
        ClearableProfileField.WEIGHT -> "weightKg"
    }

internal fun ThetaMaxResponseDto.toDomain() =
    ThetaMax(forward = forwardDeg, backward = backwardDeg, right = rightDeg, left = leftDeg)

internal fun GoalResponseDto.toDomain() =
    Goal(type = GoalType.valueOf(type.name), dailyTargetMinutes = dailyTargetMinutes?.asInt())

internal fun Goal.toDto() =
    GoalDto(type = GoalDto.Type.valueOf(type.name), dailyTargetMinutes = dailyTargetMinutes?.toDouble())

internal fun ConsentResponseDto.toDomain() =
    Consent(type = ConsentType.valueOf(type.name), version = version, isActive = isActive)

internal fun DeviceResponseDto.toDomain() = Device(
    id = id,
    hardwareId = hardwareId,
    name = name,
    firmwareVersion = firmwareVersion,
    protocolVersion = protocolVersion?.asInt(),
    lastSeenAt = lastSeenAt?.toAppInstant(),
)

internal fun DeviceSettingsResponseDto.toDomain() = DeviceSettings(
    streamPeriodMs = streamPeriodMs.asInt(),
    streamMode = StreamMode.valueOf(streamMode.name),
    angleThresholdDeg = angleThresholdDeg,
    holdSeconds = holdSeconds.asInt(),
    vibrationMode = VibrationMode.valueOf(vibrationMode.name),
)

internal fun DeviceSettings.toDto() = PutDeviceSettingsDto(
    streamPeriodMs = streamPeriodMs.toDouble(),
    streamMode = PutDeviceSettingsDto.StreamMode.valueOf(streamMode.name),
    angleThresholdDeg = (angleThresholdDeg * 10).roundToInt() / 10.0,
    holdSeconds = holdSeconds.toDouble(),
    vibrationMode = PutDeviceSettingsDto.VibrationMode.valueOf(vibrationMode.name),
)

internal fun CalibrationResponseDto.toDomain() = Calibration(
    id = id,
    values = NewCalibration(mountTiltDeg, gyroBiasX, gyroBiasY, gyroBiasZ),
    isActive = isActive,
    createdAt = createdAt.toAppInstant(),
)

internal fun PostureMinute.toDto() = PostureMinuteDto(
    minuteStart = minuteStart.toIsoUtc(),
    goodSeconds = goodSeconds.toDouble(),
    badSeconds = badSeconds.toDouble(),
    avgPitch = avgPitch.twoDecimals(),
    avgRoll = avgRoll.twoDecimals(),
    score = score.toDouble(),
    vibrationCount = vibrationCount?.toDouble(),
    regionLoads = regionLoads,
)

internal fun PostureMinuteResponseDto.toDomain() = StoredPostureMinute(
    deviceId = deviceId,
    minute = PostureMinute(
        minuteStart = minuteStart.toAppInstant(),
        goodSeconds = goodSeconds.asInt(),
        badSeconds = badSeconds.asInt(),
        avgPitch = avgPitch,
        avgRoll = avgRoll,
        score = score.asInt(),
        vibrationCount = vibrationCount.asInt(),
        regionLoads = regionLoads,
    ),
)

internal fun PostureBatchResultDto.toDomain() =
    BatchResult(received = received.asInt(), inserted = inserted.asInt(), duplicates = duplicates.asInt())

internal fun TodayStatsDto.toDomain() = TodayStats(
    date = LocalDate.parse(date),
    score = score?.asInt(),
    wearMinutes = wearMinutes.asInt(),
    goodRatio = goodRatio,
    vibrationCount = vibrationCount.asInt(),
    goalProgress = goalProgress?.let { GoalProgress(it.targetMinutes.asInt(), it.goodMinutes.asInt()) },
    regionLoads = regionLoads,
)

internal fun DailyStatDto.toDomain() = DailyStat(
    date = LocalDate.parse(date),
    score = score?.asInt(),
    wearMinutes = wearMinutes.asInt(),
    goodRatio = goodRatio,
    vibrationCount = vibrationCount.asInt(),
)

internal fun WeeklyStatDto.toDomain() = WeeklyStat(
    weekStart = LocalDate.parse(weekStart),
    avgScore = avgScore?.asInt(),
    wearMinutes = wearMinutes.asInt(),
    vibrationCount = vibrationCount.asInt(),
    daysWithData = daysWithData.asInt(),
)

internal fun RecommendationDto.toDomain() =
    Recommendation(code = code, region = region, regionLoad = regionLoad, title = title, body = body)

internal fun FallEventResponseDto.toDomain() = FallEvent(
    id = id,
    clientEventId = clientEventId,
    deviceId = deviceId,
    occurredAt = occurredAt.toAppInstant(),
    confidence = confidence,
    status = FallStatus.valueOf(status.name),
)
