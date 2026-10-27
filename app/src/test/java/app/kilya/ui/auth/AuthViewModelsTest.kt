package app.kilya.ui.auth

import androidx.lifecycle.SavedStateHandle
import app.kilya.data.remote.auth.SessionEvents
import app.kilya.data.repository.fake.FakeAuthRepository
import app.kilya.data.repository.fake.FakeUserRepository
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import app.kilya.domain.model.AppError
import app.kilya.domain.model.FieldError
import app.kilya.domain.model.OnboardingStatus
import app.kilya.domain.model.OnboardingStatusSource
import app.kilya.ui.navigation.Route
import kotlinx.coroutines.CoroutineScope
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

/** Kimlik ekranlarının mantığı, sahte depolarla (İş 3.1–3.4, 3.7). */
@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelsTest {

    private val dispatcher = StandardTestDispatcher()
    private val auth = FakeAuthRepository()
    private val users = FakeUserRepository()
    private lateinit var session: SessionManager

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        session = SessionManager(auth, users, { "Europe/Istanbul" }, SessionEvents(), CoroutineScope(dispatcher))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) { block() }

    // ---- Karşılama

    @Test
    fun continueAnonymouslyGoesToGoalsWithAnonymousUser() = test {
        val vm = WelcomeViewModel(auth, session)
        vm.continueAnonymously()
        advanceUntilIdle()

        assertEquals(AuthNavigation(Route.Goals, clearBackStack = true), vm.navigation.first())
        assertTrue(auth.currentUser!!.isAnonymous)
        assertTrue(session.session.value is Session.SignedIn)
    }

    @Test
    fun anonymousFailureShowsError() = test {
        auth.failNext = AppError.Network
        val vm = WelcomeViewModel(auth, session)
        vm.continueAnonymously()
        advanceUntilIdle()
        assertEquals(FormError.App(AppError.Network), vm.state.value.error)
        assertFalse(vm.state.value.submitting)
    }

    // ---- Kayıt

    @Test
    fun registerValidatesFieldsBeforeCallingServer() = test {
        val vm = RegisterViewModel(auth, session, SavedStateHandle())
        vm.onEmail("ayse")
        vm.onPassword("kisa")
        vm.submit()
        advanceUntilIdle()

        assertEquals(FieldError.INVALID_EMAIL, vm.state.value.emailError)
        assertEquals(FieldError.PASSWORD_TOO_SHORT, vm.state.value.passwordError)
        assertTrue("sunucuya gidilmemeli", auth.calls.isEmpty())
    }

    @Test
    fun registerSuccessShowsRegistrationComplete() = test {
        val vm = RegisterViewModel(auth, session, SavedStateHandle())
        vm.onEmail(" ayse@example.com ")
        vm.onPassword("parola123")
        vm.submit()
        advanceUntilIdle()

        assertEquals(AuthNavigation(Route.RegistrationComplete(upgrade = false), clearBackStack = true), vm.navigation.first())
        assertEquals("ayse@example.com", auth.currentUser!!.email)
    }

    @Test
    fun duplicateEmailShowsEmailTaken() = test {
        auth.givenRegistered("ayse@example.com", "eski-parola")
        val vm = RegisterViewModel(auth, session, SavedStateHandle())
        vm.onEmail("ayse@example.com")
        vm.onPassword("parola123")
        vm.submit()
        advanceUntilIdle()

        assertEquals(FormError.EmailTaken, vm.state.value.error)
        // Kullanıcı yazmaya başlayınca hata kalkar
        vm.onEmail("ayse2@example.com")
        assertNull(vm.state.value.error)
    }

    @Test
    fun doubleTapSendsOneRequest() = test {
        val vm = RegisterViewModel(auth, session, SavedStateHandle())
        vm.onEmail("ayse@example.com")
        vm.onPassword("parola123")
        vm.submit()
        vm.submit()
        advanceUntilIdle()
        assertEquals(1, auth.calls.count { it == "register" })
    }

    @Test
    fun upgradeKeepsUserAndShowsDataMoved() = test {
        auth.continueAnonymously()
        val anonymousId = auth.currentUser!!.id
        val vm = RegisterViewModel(auth, session, SavedStateHandle(mapOf("upgrade" to true)))
        vm.onEmail("ayse@example.com")
        vm.onPassword("parola123")
        vm.submit()
        advanceUntilIdle()

        assertEquals(AuthNavigation(Route.RegistrationComplete(upgrade = true), clearBackStack = false), vm.navigation.first())
        assertEquals("aynı kullanıcı kaydı", anonymousId, auth.currentUser!!.id)
        assertFalse(auth.currentUser!!.isAnonymous)
    }

    // ---- Giriş

    private fun loginVm(status: OnboardingStatus? = OnboardingStatus(true, true, true)) =
        LoginViewModel(auth, OnboardingStatusSource { session.refresh(); status }, SavedStateHandle())

    @Test
    fun wrongPasswordAndUnknownEmailShowSameMessage() = test {
        auth.givenRegistered("ayse@example.com", "dogru-parola")
        listOf("ayse@example.com" to "yanlis", "kimse@example.com" to "dogru-parola").forEach { (email, password) ->
            val vm = loginVm()
            vm.onEmail(email)
            vm.onPassword(password)
            vm.submit()
            advanceUntilIdle()
            assertEquals("$email", FormError.WrongCredentials, vm.state.value.error)
        }
    }

    @Test
    fun rateLimitShowsWaitTime() = test {
        auth.failNext = AppError.RateLimited(42)
        val vm = loginVm()
        vm.onEmail("ayse@example.com")
        vm.onPassword("parola")
        vm.submit()
        advanceUntilIdle()
        assertEquals(FormError.App(AppError.RateLimited(42)), vm.state.value.error)
    }

    @Test
    fun loginGoesWhereOnboardingLeftOff() = test {
        auth.givenRegistered("ayse@example.com", "dogru-parola")
        val tamamlanmis = loginVm()
        tamamlanmis.onEmail("ayse@example.com"); tamamlanmis.onPassword("dogru-parola"); tamamlanmis.submit()
        advanceUntilIdle()
        assertEquals(AuthNavigation(Route.Home, clearBackStack = true), tamamlanmis.navigation.first())

        val onaysiz = loginVm(OnboardingStatus(hasGoals = true, hasHealthConsent = false, hasDevice = false))
        onaysiz.onEmail("ayse@example.com"); onaysiz.onPassword("dogru-parola"); onaysiz.submit()
        advanceUntilIdle()
        assertEquals(AuthNavigation(Route.Consent, clearBackStack = true), onaysiz.navigation.first())
    }

    @Test
    fun loginDoesNotHintPasswordLength() = test {
        val vm = loginVm()
        vm.onEmail("ayse@example.com")
        vm.onPassword("123")
        vm.submit()
        advanceUntilIdle()
        assertNull(vm.state.value.passwordError)
        assertEquals(FormError.WrongCredentials, vm.state.value.error)
    }

    // ---- Parola sıfırlama

    @Test
    fun forgotAlwaysContinuesToCodeScreen() = test {
        val vm = ForgotPasswordViewModel(auth, SavedStateHandle(mapOf("email" to "kimse@example.com")))
        vm.submit()
        advanceUntilIdle()
        assertEquals(AuthNavigation(Route.Reset("kimse@example.com"), clearBackStack = false), vm.navigation.first())
    }

    @Test
    fun resetCodeAcceptsOnlySixDigits() = test {
        val vm = ResetPasswordViewModel(auth, SavedStateHandle(mapOf("email" to "ayse@example.com")))
        vm.onCode("12a3 45678")
        assertEquals("123456", vm.state.value.code)
    }

    @Test
    fun wrongResetCodeShowsServerMessage() = test {
        val vm = ResetPasswordViewModel(auth, SavedStateHandle(mapOf("email" to "ayse@example.com")))
        vm.onCode("000000")
        vm.onPassword("yeni-parola-1")
        vm.submit()
        advanceUntilIdle()
        assertEquals(FormError.Server("Kod geçersiz ya da süresi dolmuş"), vm.state.value.error)
    }

    @Test
    fun successfulResetGoesToLoginWithNotice() = test {
        auth.givenRegistered("ayse@example.com", "eski-parola")
        val vm = ResetPasswordViewModel(auth, SavedStateHandle(mapOf("email" to "ayse@example.com")))
        vm.onCode("123456")
        vm.onPassword("yeni-parola-1")
        vm.submit()
        advanceUntilIdle()
        assertEquals(AuthNavigation(Route.Login(passwordChanged = true), clearBackStack = true), vm.navigation.first())
    }

    // ---- Oturum

    @Test
    fun sessionExpiryEventSignsOut() = test {
        val events = SessionEvents()
        val manager = SessionManager(auth, users, { "Europe/Istanbul" }, events, CoroutineScope(dispatcher))
        // Dinleyici başlasın (uygulamada SessionManager açılışta oluşur, olaydan çok önce)
        advanceUntilIdle()
        auth.continueAnonymously()
        manager.refresh()
        assertTrue(manager.session.value is Session.SignedIn)

        events.onSessionExpired()
        advanceUntilIdle()
        assertEquals(Session.SignedOut, manager.session.value)
    }

    @Test
    fun offlineAtStartupKeepsLocalSession() = test {
        auth.continueAnonymously()
        users.failNext = AppError.Network
        assertEquals(Session.SignedIn(null), session.refresh())
    }
}
