package app.kilya.ui.stats

import app.kilya.data.remote.auth.SessionEvents
import app.kilya.data.repository.fake.FakeAuthRepository
import app.kilya.data.repository.fake.FakePostureRepository
import app.kilya.data.repository.fake.FakeStatsRepository
import app.kilya.data.repository.fake.FakeUserRepository
import app.kilya.data.session.SessionManager
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.AppError
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.stats.StatsRange
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** İş 10.2: gün ayrıntısı bugünle açılır, aralık içinde gezilir, hata tekrar denenir. */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private var now = Instant.parse("2026-11-02T09:30:00Z") // İstanbul 12:30
    private val today = LocalDate.of(2026, 11, 2)
    private val clock = object : AppClock {
        override fun now() = now
        override fun elapsedNanos() = 0L
    }
    private val stats = FakeStatsRepository()
    private val posture = FakePostureRepository()
    private val auth = FakeAuthRepository()
    private lateinit var session: SessionManager

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        session = SessionManager(auth, FakeUserRepository(), { "Europe/Istanbul" }, SessionEvents(), CoroutineScope(dispatcher))
        // Bugün İstanbul 08:00 ve dün 23:59
        posture.stored["d1" to Instant.parse("2026-11-02T05:00:00Z")] = PostureMinute(Instant.parse("2026-11-02T05:00:00Z"), 60, 0, 0.0, 0.0, 100)
        posture.stored["d1" to Instant.parse("2026-11-01T20:59:00Z")] = PostureMinute(Instant.parse("2026-11-01T20:59:00Z"), 0, 60, 0.0, 0.0, 0)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.viewModel(): StatsViewModel {
        auth.register("ayse@example.com", "parola123")
        session.refresh()
        val vm = StatsViewModel(stats, posture, FakeUserRepository(), session, clock)
        runCurrent()
        return vm
    }

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) { block() }

    /** Sekmeye geri dönünce yeni gönderilen dakikalar görünür; ilk görünüşte ikinci kez yüklenmez. */
    @Test
    fun returningToScreenReloadsWithoutClearing() = test {
        val vm = viewModel()
        advanceUntilIdle()
        vm.onShown()
        assertFalse("ilk görünüşte init zaten yükledi", vm.state.value.refreshing)

        // Ekran açıkken telefon yeni bir dakika gönderdi (İstanbul 09:00)
        posture.stored["d1" to Instant.parse("2026-11-02T06:00:00Z")] = PostureMinute(Instant.parse("2026-11-02T06:00:00Z"), 60, 0, 0.0, 0.0, 100)
        vm.onShown()
        assertTrue(vm.state.value.refreshing)
        assertFalse("veri silinmeden yenilenir", vm.state.value.loading)
        advanceUntilIdle()

        assertEquals(listOf(480, 540), vm.state.value.detail!!.points.map { it.minuteOfDay })
        assertFalse(vm.state.value.refreshing)
    }

    @Test
    fun opensWithTodayInUserTimezone() = test {
        val s = viewModel().state.value
        assertEquals(today, s.detailDate)
        assertEquals(listOf(480), s.detail!!.points.map { it.minuteOfDay })
        assertFalse(s.detailLoading)
        assertTrue(s.canGoBack)
        assertFalse("bugünden ileri gidilmez", s.canGoForward)
    }

    @Test
    fun navigatesWithinTheRange() = test {
        val vm = viewModel()
        vm.shiftDetail(-1)
        runCurrent()
        assertEquals(today.minusDays(1), vm.state.value.detailDate)
        assertEquals(listOf(1439), vm.state.value.detail!!.points.map { it.minuteOfDay })

        repeat(10) { vm.shiftDetail(-1); runCurrent() }
        assertEquals("7 günlük aralığın başında durur", today.minusDays(6), vm.state.value.detailDate)
        assertFalse(vm.state.value.canGoBack)

        vm.selectRange(StatsRange.MONTH)
        runCurrent()
        assertEquals("aralık genişleyince seçili gün korunur", today.minusDays(6), vm.state.value.detailDate)
        repeat(3) { vm.shiftDetail(-1); runCurrent() }
        assertEquals(today.minusDays(9), vm.state.value.detailDate)
        vm.selectRange(StatsRange.WEEK)
        runCurrent()
        assertEquals("aralık dışında kalan gün bugüne döner", today, vm.state.value.detailDate)
    }

    /** Uygulama gece yarısından önce açık kaldıysa ayrıntı dünde takılı kalmaz. */
    @Test
    fun followsTodayAfterMidnight() = test {
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(today, vm.state.value.detailDate)

        now = Instant.parse("2026-11-03T06:00:00Z") // ertesi gün İstanbul 09:00
        vm.refresh()
        advanceUntilIdle()
        assertEquals(today.plusDays(1), vm.state.value.detailDate)
        assertFalse("yeni gün aralığın sonu", vm.state.value.canGoForward)
    }

    /** Kullanıcı başka bir güne gittiyse gece yarısı geçince de o gün korunur. */
    @Test
    fun keepsChosenDayAfterMidnight() = test {
        val vm = viewModel()
        advanceUntilIdle()
        vm.shiftDetail(-1)
        runCurrent()

        now = Instant.parse("2026-11-03T06:00:00Z")
        vm.refresh()
        advanceUntilIdle()
        assertEquals(today.minusDays(1), vm.state.value.detailDate)
    }

    @Test
    fun errorCanBeRetried() = test {
        val vm = viewModel()
        posture.failNext = AppError.Network
        vm.shiftDetail(-1)
        runCurrent()
        assertTrue(vm.state.value.detailError)
        assertNull(vm.state.value.detail)

        vm.retryDetail()
        runCurrent()
        assertFalse(vm.state.value.detailError)
        assertEquals(today.minusDays(1), vm.state.value.detail!!.date)
    }
}
