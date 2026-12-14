package app.kilya.ui.onboarding

import app.kilya.data.remote.auth.SessionEvents
import app.kilya.data.repository.fake.FakeAuthRepository
import app.kilya.data.repository.fake.FakeUserRepository
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import kotlinx.coroutines.CoroutineScope
import app.kilya.domain.model.AppError
import app.kilya.domain.model.CONSENT_VERSION
import app.kilya.domain.model.Consent
import app.kilya.domain.model.ConsentType
import app.kilya.domain.model.Goal
import app.kilya.domain.model.GoalRules
import app.kilya.domain.model.GoalType
import app.kilya.domain.model.ProfileFieldError
import app.kilya.ui.auth.AuthNavigation
import app.kilya.ui.auth.FormError
import app.kilya.ui.navigation.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Onboarding adımlarının mantığı, sahte depoyla (İş 4.1–4.3). */
@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelsTest {

    private val dispatcher = StandardTestDispatcher()
    private val users = FakeUserRepository()
    private val auth = FakeAuthRepository()
    private val session by lazy { SessionManager(auth, users, { "Europe/Istanbul" }, SessionEvents(), CoroutineScope(dispatcher)) }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) { block() }

    // ---- Hedef

    @Test
    fun goalsRequireSelectionAndSendDailyTargetOnlyForPosture() = test {
        val vm = GoalsViewModel(users)
        advanceUntilIdle()
        assertFalse(vm.state.value.canContinue)
        vm.submit()
        advanceUntilIdle()
        assertTrue("seçim yokken sunucuya gidilmemeli", "setGoals" !in users.calls)

        vm.toggle(GoalType.BACK_PAIN)
        vm.toggle(GoalType.POSTURE)
        vm.changeMinutes(GoalRules.STEP_MINUTES)
        vm.submit()
        advanceUntilIdle()

        assertEquals(AuthNavigation(Route.Consent, clearBackStack = false), vm.navigation.first())
        assertEquals(
            listOf(Goal(GoalType.POSTURE, GoalRules.DEFAULT_DAILY_MINUTES + 30), Goal(GoalType.BACK_PAIN, null)),
            users.goals,
        )
        // Onaydan geri dönünce düğme yeniden kullanılabilir olmalı
        assertFalse(vm.state.value.submitting)
        assertTrue(vm.state.value.canContinue)
    }

    @Test
    fun goalsPrefillFromServerAndClampMinutes() = test {
        users.goals = listOf(Goal(GoalType.POSTURE, 20))
        val vm = GoalsViewModel(users)
        advanceUntilIdle()
        assertEquals(setOf(GoalType.POSTURE), vm.state.value.selected)
        assertEquals(20, vm.state.value.dailyTargetMinutes)

        vm.changeMinutes(-GoalRules.STEP_MINUTES)
        assertEquals(GoalRules.DAILY_MINUTES.first, vm.state.value.dailyTargetMinutes)
    }

    @Test
    fun goalsFailureShowsErrorAndStays() = test {
        val vm = GoalsViewModel(users)
        advanceUntilIdle()
        vm.toggle(GoalType.KYPHOSIS)
        users.failNext = AppError.Network
        vm.submit()
        advanceUntilIdle()
        assertEquals(FormError.App(AppError.Network), vm.state.value.error)
        assertFalse(vm.state.value.submitting)
    }

    // ---- KVKK onayı

    @Test
    fun consentRequiresHealthDataAndResearchIsOptional() = test {
        val vm = ConsentViewModel(users)
        advanceUntilIdle()
        assertFalse("araştırma varsayılan kapalı", vm.state.value.researchSharing)
        assertFalse(vm.state.value.canContinue)

        vm.setHealthData(true)
        vm.submit()
        advanceUntilIdle()

        assertEquals(AuthNavigation(Route.ProfileInfo, clearBackStack = false), vm.navigation.first())
        assertTrue(users.consents.getValue(ConsentType.HEALTH_DATA).isActive)
        assertNull(users.consents[ConsentType.RESEARCH_SHARING])
    }

    @Test
    fun consentDoesNotResendExistingAndRevokesUncheckedResearch() = test {
        users.consents[ConsentType.HEALTH_DATA] = Consent(ConsentType.HEALTH_DATA, CONSENT_VERSION, true)
        users.consents[ConsentType.RESEARCH_SHARING] = Consent(ConsentType.RESEARCH_SHARING, CONSENT_VERSION, true)
        val vm = ConsentViewModel(users)
        advanceUntilIdle()
        assertTrue(vm.state.value.healthData)
        assertTrue(vm.state.value.researchSharing)

        vm.setResearchSharing(false)
        vm.submit()
        advanceUntilIdle()

        assertEquals(listOf("getConsents", "revokeConsent"), users.calls)
        assertFalse(users.consents.getValue(ConsentType.RESEARCH_SHARING).isActive)
    }

    @Test
    fun outdatedConsentVersionMustBeGivenAgain() = test {
        users.consents[ConsentType.HEALTH_DATA] = Consent(ConsentType.HEALTH_DATA, "2020-01", true)
        val vm = ConsentViewModel(users)
        advanceUntilIdle()
        assertFalse(vm.state.value.healthData)
    }

    // ---- Profil bilgileri

    @Test
    fun profileSendsOnlyFilledFieldsAndLeavesOnboarding() = test {
        auth.register("ayse@example.com", "parola123")
        val vm = ProfileInfoViewModel(users, session)
        advanceUntilIdle()
        vm.onName("  Ayşe ")
        vm.onHeight("168cm")
        vm.save()
        advanceUntilIdle()

        assertEquals(AuthNavigation(Route.DeviceConnect, clearBackStack = true), vm.navigation.first())
        assertEquals("Ayşe", users.user.displayName)
        assertEquals("ana ekrandaki ad güncel", "Ayşe", (session.session.value as Session.SignedIn).user?.displayName)
        assertEquals(168, users.user.heightCm)
        assertNull(users.user.weightKg)
    }

    @Test
    fun profileValidatesRangesBeforeSending() = test {
        val vm = ProfileInfoViewModel(users, session)
        advanceUntilIdle()
        vm.onWeight("5")
        vm.onBirthYear("1800")
        vm.save()
        advanceUntilIdle()

        assertEquals(ProfileFieldError.OUT_OF_RANGE, vm.state.value.weightError)
        assertEquals(ProfileFieldError.OUT_OF_RANGE, vm.state.value.birthYearError)
        assertTrue("updateProfile" !in users.calls)
    }

    @Test
    fun emptyProfileSkipsWithoutServerCall() = test {
        val vm = ProfileInfoViewModel(users, session)
        advanceUntilIdle()
        vm.save()
        advanceUntilIdle()
        assertEquals(AuthNavigation(Route.DeviceConnect, clearBackStack = true), vm.navigation.first())
        assertTrue("updateProfile" !in users.calls)
    }
}
