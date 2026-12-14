package app.kilya.domain.model

import java.time.Instant
import java.time.LocalDate

/**
 * Bir dakikanın duruş özeti; telefonda üretilir (İş 7.3) ve toplu gönderilir.
 * Sunucu kuralları: `good + bad ≤ 60`, açılar en fazla 2 ondalık, `score` 0–100,
 * `minuteStart` [MinuteStartRules]'a uymalı.
 */
data class PostureMinute(
    val minuteStart: Instant,
    val goodSeconds: Int,
    val badSeconds: Int,
    val avgPitch: Double,
    val avgRoll: Double,
    val score: Int,
    val vibrationCount: Int? = null,
    /** Bölge kimliği → 0–1 beklenen katılım (fuzzy model, 8 bölge, ör. `orta_bel_sag`). */
    val regionLoads: Map<String, Double>? = null,
)

/** Sunucuda kayıtlı bir dakika (`GET /posture/minutes`). */
data class StoredPostureMinute(
    val deviceId: String,
    val minute: PostureMinute,
)

/** `POST /posture/batch` sonucu; aynı dakikayı tekrar göndermek güvenli (`duplicates`). */
data class BatchResult(
    val received: Int,
    val inserted: Int,
    val duplicates: Int,
)

data class GoalProgress(val targetMinutes: Int, val goodMinutes: Int)

data class TodayStats(
    val date: LocalDate,
    /** Veri yoksa `null`. */
    val score: Int?,
    val wearMinutes: Int,
    val goodRatio: Double?,
    val vibrationCount: Int,
    /** Hedef yoksa `null`. */
    val goalProgress: GoalProgress?,
    val regionLoads: Map<String, Double>,
)

/** Veri olmayan günler de gelir; `score`/`goodRatio` `null` (grafikte boşluk). */
data class DailyStat(
    val date: LocalDate,
    val score: Int?,
    val wearMinutes: Int,
    val goodRatio: Double?,
    val vibrationCount: Int,
)

data class WeeklyStat(
    val weekStart: LocalDate,
    val avgScore: Int?,
    val wearMinutes: Int,
    val vibrationCount: Int,
    val daysWithData: Int,
)

data class Recommendation(
    val code: String,
    val region: String,
    val regionLoad: Double,
    val title: String,
    val body: String,
)

enum class FallStatus { PENDING, CONFIRMED, DISMISSED }

data class FallEvent(
    /** Sunucudaki kimlik; `PATCH` için gerekir (İş 8.4). */
    val id: String,
    /** Telefonun ürettiği UUID; tekrar gönderim güvenli. */
    val clientEventId: String,
    val deviceId: String,
    val occurredAt: Instant,
    val confidence: Double,
    val status: FallStatus,
)
