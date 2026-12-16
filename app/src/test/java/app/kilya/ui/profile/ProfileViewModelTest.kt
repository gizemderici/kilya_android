package app.kilya.ui.profile

import app.kilya.domain.model.Gender
import app.kilya.data.device.DeviceManager
import app.kilya.data.local.PostureStore
import app.kilya.data.local.SyncState
import app.kilya.data.remote.auth.SessionEvents
import app.kilya.data.repository.fake.FakeAuthRepository
import app.kilya.data.repository.fake.FakePostureRepository
import app.kilya.data.repository.fake.FakeStatsRepository
import app.kilya.data.repository.fake.FakeUserRepository
import app.kilya.data.session.AccountActions
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import app.kilya.data.sync.PostureSync
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.AppError
import app.kilya.domain.model.ConsentType
import app.kilya.domain.model.DailyStat
import app.kilya.domain.model.FieldError
import app.kilya.domain.model.Goal
import app.kilya.domain.model.GoalType
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.ProfileFieldError
import app.kilya.domain.stats.StatsRange
import app.kilya.ui.stats.StatsViewModel
import io.mockk.coEvery
import io.mockk.mockk
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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

/** İş 10.1 ve 10.3: istatistik ve profil ViewModel'leri, sahte depolarla. */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val now = Instant.parse("2026-10-31T09:00:00Z")
    private val clock = object : AppClock {
        override fun now() = now
        override fun elapsedNanos() = 0L
    }
    private val auth = FakeAuthRepository()
    private val users = FakeUserRepository()
    private val posture = FakePostureRepository()
    private val store = PendingStore()
    private var cleared = 0
    private lateinit var session: SessionManager

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        session = SessionManager(auth, users, { "Europe/Istanbul" }, SessionEvents(), CoroutineScope(dispatcher))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        auth.register("ayse@example.com", "parola123")
        session.refresh()
        block()
    }

    private fun profile(): ProfileViewModel {
        val sync = PostureSync(store, posture, clock) { }
        val account = AccountActions(sync, store, users, session) { cleared++ }
        // Cihaz bölümü DeviceSetupTest'te; burada cihaz yok
        val noDevice = mockk<DeviceManager> { coEvery { current() } returns null }
        val prefs = object : app.kilya.data.alert.AlertPreferences {
            override val nightQuiet = kotlinx.coroutines.flow.flowOf(true)
            override suspend fun setNightQuiet(enabled: Boolean) = Unit
        }
        return ProfileViewModel(users, session, account, noDevice, prefs) { }
    }

    // ---- Kişisel bilgiler

    @Test
    fun fieldIsValidatedSavedAndSessionRefreshed() = test {
        val vm = profile()
        advanceUntilIdle()

        assertFalse(vm.saveField(ProfileField.HEIGHT, "300"))
        assertEquals(ProfileFieldError.OUT_OF_RANGE, vm.state.value.fieldError)
        assertTrue("updateProfile" !in users.calls)

        assertTrue(vm.saveField(ProfileField.NAME, "  Ayşe "))
        advanceUntilIdle()
        assertEquals("Ayşe", users.user.displayName)
        assertEquals("Ayşe", (session.session.value as Session.SignedIn).user?.displayName)
        assertEquals(ProfileNotice.SAVED, vm.state.value.notice)

        val calls = users.calls.count { it == "updateProfile" }
        assertTrue("zaten boş: istek yok", vm.saveField(ProfileField.WEIGHT, ""))
        assertEquals(calls, users.calls.count { it == "updateProfile" })
        assertNull(users.user.weightKg)
    }

    @Test
    fun genderIsSavedAndSessionRefreshed() = test {
        val vm = profile()
        advanceUntilIdle()
        assertTrue(vm.saveGender(Gender.MALE))
        advanceUntilIdle()
        assertEquals(Gender.MALE, users.user.gender)
        assertEquals(Gender.MALE, (session.session.value as Session.SignedIn).user?.gender)

        val calls = users.calls.count { it == "updateProfile" }
        assertTrue("aynı seçim: istek yok", vm.saveGender(Gender.MALE))
        assertEquals(calls, users.calls.count { it == "updateProfile" })
    }

    @Test
    fun emptyValueClearsField() = test {
        val vm = profile()
        advanceUntilIdle()
        assertTrue(vm.saveField(ProfileField.NAME, "Ayşe"))
        advanceUntilIdle()

        assertTrue(vm.saveField(ProfileField.NAME, "   "))
        advanceUntilIdle()
        assertNull(users.user.displayName)
        assertNull(vm.state.value.user?.displayName)
        assertNull((session.session.value as Session.SignedIn).user?.displayName)
    }

    @Test
    fun upgradingAnonymousAccountUpdatesOpenProfile() = runTest(dispatcher) {
        auth.continueAnonymously()
        session.refresh()
        users.user = users.user.copy(email = null, isAnonymous = true)
        session.refresh()
        val vm = profile()
        advanceUntilIdle()
        assertEquals(true, vm.state.value.user?.isAnonymous)

        // Kayıt ekranı (upgrade) hesabı kalıcı yapıp oturumu yeniler; profil açık kalır
        users.user = users.user.copy(email = "ayse@example.com", isAnonymous = false)
        session.refresh()
        advanceUntilIdle()
        assertEquals(false, vm.state.value.user?.isAnonymous)
        assertEquals("ayse@example.com", vm.state.value.user?.email)
    }

    // ---- Onaylar

    @Test
    fun consentsCanBeRevokedAndGrantedAgain() = test {
        users.grantConsent(ConsentType.HEALTH_DATA)
        val vm = profile()
        advanceUntilIdle()
        assertTrue(vm.state.value.healthConsent)
        assertFalse(vm.state.value.researchConsent)

        vm.setConsent(ConsentType.HEALTH_DATA, false)
        advanceUntilIdle()
        assertFalse(vm.state.value.healthConsent)
        assertFalse(users.consents.getValue(ConsentType.HEALTH_DATA).isActive)

        vm.setConsent(ConsentType.RESEARCH_SHARING, true)
        advanceUntilIdle()
        assertTrue(vm.state.value.researchConsent)
    }

    // ---- Parola

    @Test
    fun passwordRulesAndWrongCurrentPassword() = test {
        val vm = profile()
        advanceUntilIdle()
        assertFalse(vm.changePassword("eski-parola", "kisa"))
        assertEquals(PasswordProblem.NewPassword(FieldError.PASSWORD_TOO_SHORT), vm.state.value.passwordProblem)

        users.failNext = AppError.Unauthorized
        assertFalse(vm.changePassword("yanlis-parola", "Yeni-Parola-456"))
        assertEquals(PasswordProblem.WrongCurrent, vm.state.value.passwordProblem)
        assertTrue("oturum kapanmadı", session.session.value is Session.SignedIn)

        assertTrue(vm.changePassword("parola123", "Yeni-Parola-456"))
        assertEquals(ProfileNotice.PASSWORD_CHANGED, vm.state.value.notice)
    }

    // ---- Dışa aktarma

    @Test
    fun exportFetchesJsonForTheFilePicker() = test {
        val vm = profile()
        vm.export()
        advanceUntilIdle()
        assertTrue(vm.state.value.exportJson!!.contains("kilya-export-v1"))
    }

    // ---- Çıkış ve silme

    @Test
    fun signOutAsksWhenDataCouldNotBeSent() = test {
        store.pending += PostureMinute(now.minusSeconds(120), 60, 0, 0.0, 0.0, 100)
        posture.failNext = AppError.Network
        val vm = profile()
        advanceUntilIdle()

        vm.signOut()
        advanceUntilIdle()
        assertEquals(1, vm.state.value.unsentBeforeSignOut)
        assertEquals("henüz silinmedi", 0, cleared)

        vm.confirmSignOut()
        advanceUntilIdle()
        assertEquals(ProfileExit.SIGNED_OUT, vm.exits.first())
        assertEquals(1, cleared)
        assertEquals(Session.SignedOut, session.session.value)
    }

    @Test
    fun deleteAccountClearsEverythingOnlyOnSuccess() = test {
        val vm = profile()
        advanceUntilIdle()

        users.failNext = AppError.Network
        vm.deleteAccount()
        advanceUntilIdle()
        assertEquals(0, cleared)
        assertFalse(users.deleted)
        assertEquals(AppError.Network, vm.state.value.error)

        vm.deleteAccount()
        advanceUntilIdle()
        assertTrue(users.deleted)
        assertEquals(1, cleared)
        assertEquals(ProfileExit.ACCOUNT_DELETED, vm.exits.first())
        assertEquals(Session.SignedOut, session.session.value)
    }

    @Test
    fun goalsRefreshAfterEditing() = test {
        users.setGoals(listOf(Goal(GoalType.POSTURE, 240)))
        val vm = profile()
        advanceUntilIdle()
        assertEquals(1, vm.state.value.goals.size)

        // Hedef ekranında kaydedildi, profile geri dönüldü
        users.setGoals(listOf(Goal(GoalType.POSTURE, 240), Goal(GoalType.BACK_PAIN, null)))
        vm.refreshGoals()
        advanceUntilIdle()
        assertEquals(listOf(GoalType.POSTURE, GoalType.BACK_PAIN), vm.state.value.goals.map { it.type })
    }

    // ---- İstatistikler (İş 10.1)

    @Test
    fun statsLoadRangeInUserTimezoneAndReloadOnChange() = test {
        val stats = FakeStatsRepository().apply {
            dailyStats = (0L until 40L).map { DailyStat(LocalDate.of(2026, 10, 31).minusDays(it), 70, 100, 0.5, 0) }
        }
        users.setGoals(listOf(Goal(GoalType.POSTURE, 180)))
        val vm = StatsViewModel(stats, FakePostureRepository(), users, session, clock)
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(7, s.days.size)
        assertEquals(LocalDate.of(2026, 10, 31), s.days.last().date) // İstanbul'da 31 Ekim 12:00
        assertEquals(180, s.goalMinutes)
        assertEquals(0, s.summary!!.scoreChange)

        vm.selectRange(StatsRange.MONTH)
        advanceUntilIdle()
        assertEquals(30, vm.state.value.days.size)
        assertFalse(vm.state.value.loading)
    }

    /** Yalnızca bekleyen dakikaları tutan depo. */
    private class PendingStore : PostureStore {
        val pending = mutableListOf<PostureMinute>()
        override suspend fun save(deviceId: String, minute: PostureMinute) { pending += minute }
        override suspend fun pendingCounts() = if (pending.isEmpty()) emptyMap() else mapOf(DEV to pending.size)
        override fun observePendingCount() = flowOf(pending.size)
        override suspend fun pending(deviceId: String, notBefore: Instant, notAfter: Instant, limit: Int) = pending.toList()
        override suspend fun pendingBetween(from: Instant, to: Instant) = pending.toList()
        override suspend fun mark(deviceId: String, minuteStarts: List<Instant>, state: SyncState, at: Instant) {
            pending.removeAll { it.minuteStart in minuteStarts }
        }
        override suspend fun expireOlderThan(before: Instant) = 0
        override suspend fun deleteFinishedBefore(before: Instant) = 0
    }

    private companion object {
        const val DEV = "0b9c3c1e-1111-4a5b-8c6d-000000000001"
    }
}
