package app.kilya.ui.device

import org.junit.Assert.assertFalse
import androidx.lifecycle.SavedStateHandle
import app.kilya.data.ble.BleConnectionState
import app.kilya.data.ble.fake.FakeBleDevice
import app.kilya.data.ble.fake.Scenario
import app.kilya.data.device.DeviceManager
import app.kilya.data.device.PairOutcome
import app.kilya.data.local.DeviceDao
import app.kilya.data.local.DeviceEntity
import app.kilya.data.local.PostureStore
import app.kilya.data.local.SyncState
import app.kilya.data.remote.auth.SessionEvents
import app.kilya.data.repository.fake.FakeAuthRepository
import app.kilya.data.repository.fake.FakeDeviceRepository
import app.kilya.data.repository.fake.FakeUserRepository
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import app.kilya.data.sync.SyncScheduler
import app.kilya.data.tracking.TrackingController
import app.kilya.data.tracking.TrackingTarget
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.Device
import app.kilya.domain.model.PostureMinute
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Aşama 6: eşleştirme, kalibrasyon, ayarlarla izleme, eşleştirmeyi kaldırma (sahte cihazla). */
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceSetupTest {

    private val dispatcher = StandardTestDispatcher()
    private val auth = FakeAuthRepository()
    private val users = FakeUserRepository()
    private val repo = FakeDeviceRepository()
    private val dao = MemoryDeviceDao()
    private val launched = mutableListOf<TrackingTarget>()
    private val preference = object : app.kilya.data.tracking.TrackingPreference {
        var enabled = true
        override suspend fun isEnabled() = enabled
        override suspend fun setEnabled(enabled: Boolean) { this.enabled = enabled }
    }
    private lateinit var session: SessionManager

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        session = SessionManager(auth, users, { "Europe/Istanbul" }, SessionEvents(), kotlinx.coroutines.CoroutineScope(dispatcher))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.clock() = object : AppClock {
        override fun now(): Instant = Instant.ofEpochMilli(currentTime)
        override fun elapsedNanos(): Long = currentTime * 1_000_000
    }

    private class Env(val ble: FakeBleDevice, val manager: DeviceManager, val tracking: TrackingController)

    private fun TestScope.env(scenario: Scenario = Scenario.good()): Env {
        val ble = FakeBleDevice(backgroundScope, clock(), scenario)
        val tracking = TrackingController(ble, NoStore, mockk<SyncScheduler>(relaxed = true), clock(), { }, NoQuiet, backgroundScope)
        val manager = DeviceManager(ble, repo, dao, session, tracking, { launched += it }, preference)
        return Env(ble, manager, tracking)
    }

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        auth.register("ayse@example.com", "parola123")
        session.refresh()
        block()
    }

    private val userId get() = (session.session.value as Session.SignedIn).user!!.id

    // ---- İş 6.1 Eşleştirme

    @Test
    fun scanAndPairSavesDeviceWithUserSpecificFakeId() = test {
        val e = env()
        val vm = DeviceConnectViewModel(e.ble, e.manager)
        vm.scan()
        advanceTimeBy(30_000); runCurrent()
        val found = vm.state.value.found.single()
        assertEquals(FakeBleDevice.ADDRESS, found.address)
        assertNull(vm.state.value.problem)

        vm.connect(found)
        advanceTimeBy(5_000); runCurrent()
        vm.paired.first()

        val device = repo.devices.values.single()
        assertEquals("FAKE-$userId", device.hardwareId)
        assertEquals(FakeBleDevice.FIRMWARE, device.firmwareVersion)
        assertEquals(1, device.protocolVersion)
        assertEquals(device.id, dao.rows.single().id)
        assertEquals(FakeBleDevice.ADDRESS, DeviceManager.addressOf(device))
    }

    @Test
    fun deviceOfAnotherAccountIsReportedAndDisconnected() = test {
        val e = env()
        repo.ownedByOthers += "FAKE-$userId"
        val found = e.ble.scan().first { it.isNotEmpty() }.single()
        val outcome = e.manager.pair(found)
        assertEquals(PairOutcome.TakenByOther, outcome)
        assertEquals(BleConnectionState.Idle, e.ble.state.value)
        assertTrue(dao.rows.isEmpty())
    }

    @Test
    fun newPhoneTakesDeviceFromServer() = test {
        repo.devices["d1"] = Device("d1", "AA:BB:CC:DD:EE:FF", "Kilya", "1.0.0", 1, null)
        val e = env()
        assertEquals("d1", e.manager.current()!!.id)
        assertEquals("d1", dao.rows.single().id)
        assertEquals("AA:BB:CC:DD:EE:FF", DeviceManager.addressOf(e.manager.current()!!))
    }

    // ---- İş 6.2 Ayarlarla izleme

    @Test
    fun trackingStartsWithServerSettingsOrDefaultsOffline() = test {
        val e = env()
        e.manager.pair(e.ble.scan().first { it.isNotEmpty() }.single())
        val id = repo.devices.keys.single()
        repo.putSettings(id, FakeDeviceRepository.DEFAULT_SETTINGS.copy(streamPeriodMs = 1000, angleThresholdDeg = 15.0))

        assertTrue(e.manager.startTracking())
        assertEquals(TrackingTarget(id, FakeBleDevice.ADDRESS, 1000, 15.0), launched.last())

        repo.failNext = AppError.Network
        e.manager.startTracking()
        assertEquals(TrackingTarget(id, FakeBleDevice.ADDRESS), launched.last())
    }

    @Test
    fun userStoppedTrackingIsNotResumedUntilStartedAgain() = test {
        val e = env()
        e.manager.pair(e.ble.scan().first { it.isNotEmpty() }.single())
        preference.enabled = false // bildirimden "İzlemeyi durdur"
        assertEquals(false, e.manager.resumeTracking())
        assertTrue(launched.isEmpty())

        assertTrue("kullanıcı yeniden başlatınca", e.manager.startTracking())
        assertTrue(preference.enabled)
        assertTrue("sonraki açılışta sürer", e.manager.resumeTracking())
        assertEquals(2, launched.size)
    }

    // ---- İş 6.3 Kalibrasyon

    private fun TestScope.calibration(e: Env, setup: Boolean) =
        CalibrationViewModel(SavedStateHandle(mapOf("setup" to setup)), e.ble, repo, e.manager)

    @Test
    fun calibrationSavesDeviceValuesAndStartsTrackingInSetup() = test {
        val e = env()
        e.manager.pair(e.ble.scan().first { it.isNotEmpty() }.single())
        val vm = calibration(e, setup = true)
        runCurrent()
        assertNull(vm.state.value.lastCalibratedAt)

        vm.start()
        advanceTimeBy(1_000); runCurrent()
        assertEquals(CalibrationPhase.RUNNING, vm.state.value.phase)
        advanceTimeBy(5_000); runCurrent()

        assertEquals(CalibrationPhase.DONE, vm.state.value.phase)
        val saved = (repo.getActiveCalibration(repo.devices.keys.single()) as AppResult.Ok).value.values
        assertEquals(FakeBleDevice.MOUNT_TILT, saved.mountTiltDeg, 0.0)
        assertEquals(FakeBleDevice.BIAS_X, saved.gyroBiasX, 0.0)
        assertTrue(e.ble.calibrated)

        vm.finish(); runCurrent()
        assertEquals(CalibrationExit.THETA_MAX, vm.exits.first())
        assertEquals(1, launched.size)
    }

    @Test
    fun resetClearsDeviceAndServerCalibration() = test {
        val e = env()
        e.manager.pair(e.ble.scan().first { it.isNotEmpty() }.single())
        val vm = calibration(e, setup = false)
        runCurrent()
        vm.start()
        advanceTimeBy(6_000); runCurrent()
        assertEquals(CalibrationPhase.DONE, vm.state.value.phase)
        assertTrue(vm.state.value.lastCalibratedAt != null)

        vm.reset()
        advanceTimeBy(1_000); runCurrent()

        assertTrue(vm.state.value.resetDone)
        assertFalse(e.ble.calibrated)
        assertNull("profilde eski tarih kalmasın", vm.state.value.lastCalibratedAt)
        val deviceId = repo.devices.keys.single()
        assertEquals(AppResult.Err(AppError.NotFound), repo.getActiveCalibration(deviceId))
    }

    @Test
    fun movementDuringCalibrationIsExplained() = test {
        val e = env(Scenario.moving())
        e.manager.pair(e.ble.scan().first { it.isNotEmpty() }.single())
        val vm = calibration(e, setup = false)
        vm.start()
        advanceTimeBy(6_000); runCurrent()
        assertEquals(CalibrationProblem.Moving, vm.state.value.problem)
        assertEquals(CalibrationPhase.IDLE, vm.state.value.phase)

        vm.finish(); runCurrent()
        assertEquals(CalibrationExit.BACK, vm.exits.first())
        assertTrue("kurulum dışında izleme başlatılmaz", launched.isEmpty())
    }

    @Test
    fun calibrationWithoutDeviceAsksToConnect() = test {
        val vm = calibration(env(), setup = true)
        vm.start(); runCurrent()
        assertEquals(CalibrationProblem.NoDevice, vm.state.value.problem)
    }

    // ---- İş 6.5 Eşleştirmeyi kaldırma

    @Test
    fun unpairStopsTrackingAndForgetsDevice() = test {
        val e = env()
        e.manager.pair(e.ble.scan().first { it.isNotEmpty() }.single())
        assertEquals(AppResult.Ok(Unit), e.manager.unpair())
        assertTrue(dao.rows.isEmpty())
        assertTrue(repo.devices.isEmpty())
        assertNull(e.manager.current())
        assertEquals(BleConnectionState.Idle, e.ble.state.value)
    }

    // ---------------------------------------------------------------- sahteler

    private class MemoryDeviceDao : DeviceDao {
        val rows = mutableListOf<DeviceEntity>()
        override suspend fun upsert(device: DeviceEntity) { rows.removeAll { it.id == device.id }; rows += device }
        override suspend fun all() = rows.toList()
        override suspend fun delete(id: String) { rows.removeAll { it.id == id } }
        override suspend fun clear() = rows.clear()
    }

    private object NoStore : PostureStore {
        override suspend fun save(deviceId: String, minute: PostureMinute) = Unit
        override suspend fun pendingCounts() = emptyMap<String, Int>()
        override fun observePendingCount() = flowOf(0)
        override suspend fun pending(deviceId: String, notBefore: Instant, notAfter: Instant, limit: Int) = emptyList<PostureMinute>()
        override suspend fun pendingBetween(from: Instant, to: Instant) = emptyList<PostureMinute>()
        override suspend fun mark(deviceId: String, minuteStarts: List<Instant>, state: SyncState, at: Instant) = Unit
        override suspend fun expireOlderThan(before: Instant) = 0
        override suspend fun deleteFinishedBefore(before: Instant) = 0
    }

    private object NoQuiet : app.kilya.data.alert.AlertPreferences {
        override val nightQuiet = kotlinx.coroutines.flow.flowOf(false)
        override suspend fun setNightQuiet(enabled: Boolean) = Unit
    }
}
