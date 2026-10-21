package app.kilya.domain.model

/**
 * Kullanıcının onboarding'de nerede olduğu. Yerel bayrakla değil, sunucudaki
 * kayıtlardan türetilir (İş 4.4); böylece yeni telefonda giriş yapan eski
 * kullanıcı doğrudan ana ekrana düşer.
 */
data class OnboardingStatus(
    val hasGoals: Boolean,
    val hasHealthConsent: Boolean,
    val hasDevice: Boolean,
)

/** Uygulama açılınca gösterilecek ilk ekran. */
enum class StartPoint { Welcome, Goals, Consent, DeviceConnect, Home }

/** Onboarding durumunu sağlayan kaynak. `null` = oturum yok. */
fun interface OnboardingStatusSource {
    suspend fun current(): OnboardingStatus?
}

/**
 * Sıra: hedef → KVKK (HEALTH_DATA) onayı → cihaz → ana ekran.
 * Onay olmadan sunucu duruş verisini 403 ile reddettiği için cihaz adımı
 * onaydan sonra gelir.
 */
fun startPointFor(status: OnboardingStatus?): StartPoint = when {
    status == null -> StartPoint.Welcome
    !status.hasGoals -> StartPoint.Goals
    !status.hasHealthConsent -> StartPoint.Consent
    !status.hasDevice -> StartPoint.DeviceConnect
    else -> StartPoint.Home
}
