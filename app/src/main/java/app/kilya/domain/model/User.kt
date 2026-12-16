package app.kilya.domain.model

/** Giriş/kayıt sonrası sunucunun döndürdüğü kısa kullanıcı bilgisi. */
data class AuthUser(
    val id: String,
    val email: String?,
    val isAnonymous: Boolean,
)

data class User(
    val id: String,
    val email: String?,
    val isAnonymous: Boolean,
    val displayName: String?,
    val birthYear: Int?,
    val heightCm: Int?,
    val weightKg: Int?,
    /** IANA saat dilimi, ör. `Europe/Istanbul`; günlük istatistikler buna göre. */
    val timezone: String,
    val hasPassword: Boolean,
    val hasGoogle: Boolean,
    /** Duruş karakteri (kadın/erkek çizimi); seçilmediyse `null`. */
    val gender: Gender? = null,
)

/** Uygulamadaki duruş karakteri için; sağlık verisi değil. */
enum class Gender { FEMALE, MALE }

/**
 * Kısmi profil güncellemesi: `null` alan **değişmez**. Silinecek alanlar
 * [clear]'da açıkça verilir (Ek C #21).
 */
data class ProfileUpdate(
    val displayName: String? = null,
    val birthYear: Int? = null,
    val heightCm: Int? = null,
    val weightKg: Int? = null,
    val timezone: String? = null,
    val gender: Gender? = null,
    val clear: Set<ClearableProfileField> = emptySet(),
)

/** Kullanıcının boşaltabileceği profil alanları (saat dilimi boşaltılamaz). */
enum class ClearableProfileField { DISPLAY_NAME, BIRTH_YEAR, HEIGHT, WEIGHT }

enum class GoalType { POSTURE, BACK_PAIN, KYPHOSIS }

data class Goal(
    val type: GoalType,
    /** Yalnızca [GoalType.POSTURE] için; günlük iyi duruş hedefi (dk). */
    val dailyTargetMinutes: Int? = null,
)

enum class ConsentType { HEALTH_DATA, RESEARCH_SHARING }

/**
 * Onay metninin sürümü. Metin değişince yükseltilir; kullanıcıdan yeniden
 * onay istenir (İş 4.2). Etik kurul gönüllü olur formuyla tutarlı olmalı.
 */
const val CONSENT_VERSION = "2026-09"

data class Consent(
    val type: ConsentType,
    val version: String,
    val isActive: Boolean,
)
