package app.kilya.domain.model

import java.time.Year

/**
 * Kullanıcının onboarding'de nerede olduğu. Yerel bayrakla değil, sunucudaki
 * kayıtlardan türetilir (İş 4.4); böylece yeni telefonda giriş yapan eski
 * kullanıcı doğrudan ana ekrana düşer.
 */
data class OnboardingStatus(
    val hasGoals: Boolean,
    val hasHealthConsent: Boolean,
    val hasDevice: Boolean,
    /** Cihazın sunucuda aktif kalibrasyonu var mı (İş 6.6). */
    val hasCalibration: Boolean = true,
)

/** Uygulama açılınca gösterilecek ilk ekran. */
enum class StartPoint { Welcome, Goals, Consent, DeviceConnect, Calibration, Home }

/** Onboarding durumunu sağlayan kaynak. `null` = oturum yok. */
fun interface OnboardingStatusSource {
    suspend fun current(): OnboardingStatus?
}

/**
 * Sıra: hedef → KVKK (HEALTH_DATA) onayı → cihaz → kalibrasyon → ana ekran.
 * Kurulum yarıda kalırsa kaldığı adımdan sürer (İş 6.6).
 * Onay olmadan sunucu duruş verisini 403 ile reddettiği için cihaz adımı
 * onaydan sonra gelir.
 */
fun startPointFor(status: OnboardingStatus?): StartPoint = when {
    status == null -> StartPoint.Welcome
    !status.hasGoals -> StartPoint.Goals
    !status.hasHealthConsent -> StartPoint.Consent
    !status.hasDevice -> StartPoint.DeviceConnect
    !status.hasCalibration -> StartPoint.Calibration
    else -> StartPoint.Home
}

/** Hedef seçimi kuralları (backend `goals.dto.ts`). */
object GoalRules {
    const val DEFAULT_DAILY_MINUTES = 240
    val DAILY_MINUTES = 5..1440
    /** Arayüzdeki artırma adımı. */
    const val STEP_MINUTES = 30
}

/** Profil alanı hatası; metinleri arayüzde. */
enum class ProfileFieldError { NOT_A_NUMBER, OUT_OF_RANGE, TOO_LONG }

/**
 * İsteğe bağlı profil alanları (İş 4.3); sınırlar backend `update-profile.dto.ts`
 * ile aynı. Boş alan geçerli: onboarding'de gönderilmez; profilde alanı siler (Ek C #21).
 */
object ProfileRules {
    const val NAME_MAX = 60
    const val BIRTH_YEAR_MIN = 1900
    val HEIGHT_CM = 50..250
    val WEIGHT_KG = 20..300

    fun birthYears(currentYear: Int = Year.now().value) = BIRTH_YEAR_MIN..currentYear

    fun name(value: String): ProfileFieldError? =
        if (value.trim().length > NAME_MAX) ProfileFieldError.TOO_LONG else null

    /** Boşsa `null` (hata yok, gönderilmez). */
    fun number(value: String, range: IntRange): ProfileFieldError? {
        val text = value.trim()
        if (text.isEmpty()) return null
        val number = text.toIntOrNull() ?: return ProfileFieldError.NOT_A_NUMBER
        return if (number in range) null else ProfileFieldError.OUT_OF_RANGE
    }
}
