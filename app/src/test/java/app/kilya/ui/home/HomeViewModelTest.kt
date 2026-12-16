package app.kilya.ui.home

import app.kilya.data.ble.fake.FakeBleDevice
import app.kilya.data.device.DeviceManager
import app.kilya.data.ble.fake.Scenario
import app.kilya.data.local.CachedToday
import app.kilya.data.local.MinuteMerge
import app.kilya.data.local.PostureStore
import app.kilya.data.local.SyncState
import app.kilya.data.local.TodayStore
import app.kilya.data.remote.auth.SessionEvents
import app.kilya.data.repository.fake.FakeAuthRepository
import app.kilya.data.repository.fake.FakeDeviceRepository
import app.kilya.data.repository.fake.FakePostureRepository
import app.kilya.data.repository.fake.FakeStatsRepository
import app.kilya.data.repository.fake.FakeUserRepository
import app.kilya.data.session.SessionManager
import app.kilya.data.sync.PostureSync
import app.kilya.data.sync.SyncScheduler
import app.kilya.data.tracking.TrackingController
import app.kilya.domain.fuzzy.BodyRegion
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.AppError
import app.kilya.domain.model.Device
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.Recommendation
import app.kilya.domain.model.TodayStats
import io.mockk.mockk
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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

/** İş 9.1, 9.4: önce gönder sonra çek, önbellek, geçici değer, sorun durumları. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val now = Instant.parse("2026-10-29T09:30:00Z") // İstanbul 12:30
    private val today = LocalDate.of(2026, 10, 29)
    private val clock = object : AppClock {
        override fun now() = now
        override fun elapsedNanos() = 0L
    }

    private val stats = FakeStatsRepository().apply {
        todayStats = TodayStats(today, 72, 120, 0.7, 3, null, mapOf("orta_bel_sag" to 0.7, "orta_bel_sol" to 0.3))
        recommendations = listOf(Recommendation("ES_THOR_RESET_1", "orta_bel", 0.6, "Oturuşunu sıfırla", "…"))
    }
    private val devices = FakeDeviceRepository()
    private val posture = FakePostureRepository()
    private val store = MemoryStore()
    private val cache = MemoryCache()
    private val auth = FakeAuthRepository()
    private lateinit var session: SessionManager

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        session = SessionManager(auth, FakeUserRepository(), { "Europe/Istanbul" }, SessionEvents(), CoroutineScope(dispatcher))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** Ana ekrana yalnızca oturum açıkken gelinir. */
    private suspend fun TestScope.viewModel(): HomeViewModel {
        auth.register("ayse@example.com", "parola123")
        session.refresh()
        val ble = FakeBleDevice(backgroundScope, clock, Scenario.good())
        val tracking = TrackingController(ble, store, mockk<SyncScheduler>(relaxed = true), clock, { }, NoQuiet, backgroundScope)
        val sync = PostureSync(store, posture, clock) { }
        return HomeViewModel(stats, devices, sync, store, cache, session, clock, mockk<DeviceManager>(relaxed = true), tracking, ble, object : app.kilya.data.ble.BluetoothPower { override val on = kotlinx.coroutines.flow.MutableStateFlow(true) }, mockk<app.kilya.data.ble.BleEnvironment> { io.mockk.every { hasPermissions } returns true })
    }

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) { block() }

    @Test
    fun refreshSendsPendingFirstThenShowsServerDay() = test {
        store.save(DEV, PostureMinute(now.minusSeconds(600).truncatedTo(java.time.temporal.ChronoUnit.MINUTES), 60, 0, 1.0, 0.0, 100))
        val vm = viewModel()
        runCurrent()

        val s = vm.state.value
        assertEquals("önce bekleyen gönderildi", 1, posture.stored.size)
        assertEquals(72, s.score)
        assertNull("gönderildi, geçici değer yok", s.provisional)
        assertEquals(BodyRegion.MID_BACK, s.groups.single().group)
        assertEquals(1, s.recommendations.size)
        assertEquals(now, s.lastSyncedAt)
        assertEquals(false, s.hasDevice)
        assertNull(s.problem)
        assertFalse(s.refreshing)
    }

    @Test
    fun offlineShowsCachedDayAndProvisionalFromLocalMinutes() = test {
        cache.value = CachedToday(stats.todayStats.copy(score = 80, wearMinutes = 60, goodRatio = 0.8), now.minusSeconds(3600))
        devices.devices["d"] = Device("d", "hw", "Kilya", null, null, null)
        posture.failNext = AppError.Network
        stats.failNext = AppError.Network
        repeat(20) { store.save(DEV, PostureMinute(now.minusSeconds(60L * (it + 1)).truncatedTo(java.time.temporal.ChronoUnit.MINUTES), 0, 60, 30.0, 0.0, 0)) }

        val vm = viewModel()
        runCurrent()

        val s = vm.state.value
        assertEquals(HomeProblem.OFFLINE, s.problem)
        assertEquals(now.minusSeconds(3600), s.lastSyncedAt)
        assertEquals(20, s.provisional!!.unsyncedMinutes)
        assertEquals("(80×60 + 0×20) / 80", 60, s.score)
        assertEquals(true, s.hasDevice)
    }

    @Test
    fun consentMissingIsReported() = test {
        store.save(DEV, PostureMinute(now.minusSeconds(120).truncatedTo(java.time.temporal.ChronoUnit.MINUTES), 60, 0, 1.0, 0.0, 100))
        posture.failNext = AppError.ConsentRequired
        val vm = viewModel()
        runCurrent()
        assertEquals(HomeProblem.CONSENT_REQUIRED, vm.state.value.problem)
    }

    @Test
    fun serverErrorWithoutCacheShowsProblemAndNoScore() = test {
        stats.failNext = AppError.Server(500)
        val vm = viewModel()
        runCurrent()
        assertEquals(HomeProblem.SERVER, vm.state.value.problem)
        assertFalse(vm.state.value.hasData)
        assertTrue(vm.live.value == LiveStatus.NOT_TRACKING)
    }

    // ---------------------------------------------------------------- sahteler

    private class MemoryCache : TodayStore {
        var value: CachedToday? = null
        override suspend fun load(userId: String) = value
        override suspend fun save(userId: String, value: CachedToday) { this.value = value }
        override suspend fun clear() { value = null }
    }

    private class MemoryStore : PostureStore {
        val rows = linkedMapOf<Pair<String, Instant>, Pair<PostureMinute, SyncState>>()
        override suspend fun save(deviceId: String, minute: PostureMinute) {
            val key = deviceId to minute.minuteStart
            rows[key] = rows[key]?.let { MinuteMerge.merge(it.first, minute) to it.second } ?: (minute to SyncState.PENDING)
            count.value = pendingCounts().values.sum()
        }
        override suspend fun pendingCounts() = rows.filter { it.value.second == SyncState.PENDING }.keys.groupingBy { it.first }.eachCount()
        override suspend fun pending(deviceId: String, notBefore: Instant, notAfter: Instant, limit: Int) =
            rows.filter { (k, v) -> k.first == deviceId && v.second == SyncState.PENDING && k.second in notBefore..notAfter }
                .values.map { it.first }.sortedBy { it.minuteStart }.take(limit)
        val count = kotlinx.coroutines.flow.MutableStateFlow(0)
        override fun observePendingCount() = count
        override suspend fun pendingBetween(from: Instant, to: Instant) =
            rows.filter { (k, v) -> v.second == SyncState.PENDING && k.second >= from && k.second < to }.values.map { it.first }
        override suspend fun mark(deviceId: String, minuteStarts: List<Instant>, state: SyncState, at: Instant) {
            minuteStarts.forEach { m -> rows[deviceId to m]?.let { rows[deviceId to m] = it.first to state } }
        }
        override suspend fun expireOlderThan(before: Instant) = 0
        override suspend fun deleteFinishedBefore(before: Instant) = 0
    }

    private companion object {
        const val DEV = "0b9c3c1e-1111-4a5b-8c6d-000000000001"
    }

    private object NoQuiet : app.kilya.data.alert.AlertPreferences {
        override val nightQuiet = kotlinx.coroutines.flow.flowOf(false)
        override suspend fun setNightQuiet(enabled: Boolean) = Unit
    }
}
