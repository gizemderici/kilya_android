package app.kilya.data.repository

import app.kilya.domain.model.OnboardingStatus
import app.kilya.domain.model.OnboardingStatusSource
import javax.inject.Inject

/**
 * Geçici: oturum yönetimi (İş 3.6) ve onboarding durumu (İş 4.4) gelene kadar
 * uygulama her açılışta oturum yokmuş gibi karşılama ekranından başlar.
 */
class SignedOutOnboardingStatusSource @Inject constructor() : OnboardingStatusSource {
    override suspend fun current(): OnboardingStatus? = null
}
