package app.kilya.data.session

import app.kilya.domain.model.AppResult
import app.kilya.domain.model.CONSENT_VERSION
import app.kilya.domain.model.ConsentType
import app.kilya.domain.model.OnboardingStatus
import app.kilya.domain.model.OnboardingStatusSource
import app.kilya.domain.repository.DeviceRepository
import app.kilya.domain.repository.UserRepository
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Onboarding'in neresinde olunduğunu **sunucudan** türetir (İş 4.4): yeni telefonda
 * giriş yapan eski kullanıcı doğrudan ana ekrana düşer, yarıda bırakan kaldığı
 * adımdan devam eder. Yerel bayrak tutulmaz.
 *
 * Sunucuya ulaşılamazsa (çevrimdışı) onboarding tamam sayılır: oturumu olan
 * kullanıcıyı ana ekranda tutmak, internetsiz kurulum ekranlarında takılı
 * bırakmaktan iyidir.
 */
class ServerOnboardingStatusSource @Inject constructor(
    private val session: SessionManager,
    private val users: UserRepository,
    private val devices: DeviceRepository,
) : OnboardingStatusSource {

    override suspend fun current(): OnboardingStatus? {
        if (session.refresh() == Session.SignedOut) return null

        return coroutineScope {
            val goals = async { users.getGoals() }
            val consents = async { users.getConsents() }
            val deviceList = async { devices.list() }

            val g = goals.await()
            val c = consents.await()
            val d = deviceList.await()
            if (g !is AppResult.Ok || c !is AppResult.Ok || d !is AppResult.Ok) {
                return@coroutineScope OnboardingStatus(hasGoals = true, hasHealthConsent = true, hasDevice = true)
            }
            // Cihaz varsa aktif kalibrasyonu da olmalı; yoksa kurulum kalibrasyondan sürer
            val hasCalibration = d.value.firstOrNull()?.let { devices.getActiveCalibration(it.id) is AppResult.Ok } ?: true
            OnboardingStatus(
                hasGoals = g.value.isNotEmpty(),
                // Onay metni değiştiyse (sürüm farklı) yeniden onay istenir (İş 4.2)
                hasHealthConsent = c.value.any {
                    it.type == ConsentType.HEALTH_DATA && it.isActive && it.version == CONSENT_VERSION
                },
                hasDevice = d.value.isNotEmpty(),
                hasCalibration = hasCalibration,
            )
        }
    }
}
