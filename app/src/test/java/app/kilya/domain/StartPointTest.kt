package app.kilya.domain

import app.kilya.domain.model.OnboardingStatus
import app.kilya.domain.model.StartPoint
import app.kilya.domain.model.startPointFor
import org.junit.Assert.assertEquals
import org.junit.Test

class StartPointTest {

    private val done = OnboardingStatus(hasGoals = true, hasHealthConsent = true, hasDevice = true)

    @Test
    fun noSessionStartsAtWelcome() {
        assertEquals(StartPoint.Welcome, startPointFor(null))
    }

    @Test
    fun missingGoalsComesFirst() {
        val status = OnboardingStatus(hasGoals = false, hasHealthConsent = false, hasDevice = false)
        assertEquals(StartPoint.Goals, startPointFor(status))
    }

    @Test
    fun consentBeforeDevice() {
        assertEquals(StartPoint.Consent, startPointFor(done.copy(hasHealthConsent = false, hasDevice = false)))
    }

    @Test
    fun deviceAfterConsent() {
        assertEquals(StartPoint.DeviceConnect, startPointFor(done.copy(hasDevice = false)))
    }

    @Test
    fun calibrationAfterDevice() {
        assertEquals(StartPoint.Calibration, startPointFor(done.copy(hasCalibration = false)))
        assertEquals(StartPoint.DeviceConnect, startPointFor(done.copy(hasDevice = false, hasCalibration = false)))
    }

    @Test
    fun completedOnboardingGoesHome() {
        assertEquals(StartPoint.Home, startPointFor(done))
    }

    @Test
    fun consentRevokedAfterSetupReturnsToConsent() {
        // Profilden HEALTH_DATA geri alınırsa (İş 10.3) kullanıcı onay ekranına döner
        assertEquals(StartPoint.Consent, startPointFor(done.copy(hasHealthConsent = false)))
    }
}
