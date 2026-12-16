package app.kilya.data.tracking

import app.kilya.data.ble.BluetoothPower
import app.kilya.data.device.DeviceManager
import app.kilya.domain.repository.AuthRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bekçi: izleme açık ama servis çalışmıyorsa geri getirir; kısıtlanırsa çökmez. */
class TrackingWatchdogTest {

    private val auth = mockk<AuthRepository> { every { hasSession } returns true }
    private var enabled = true
    private val preference = object : TrackingPreference {
        override suspend fun isEnabled() = enabled
        override suspend fun setEnabled(enabled: Boolean) { this@TrackingWatchdogTest.enabled = enabled }
    }
    private val state = MutableStateFlow<TrackingState>(TrackingState.Idle)
    private val controller = mockk<TrackingController> { every { this@mockk.state } returns this@TrackingWatchdogTest.state }
    private val devices = mockk<DeviceManager> { coEvery { resumeTracking() } returns true }
    private val btOn = MutableStateFlow(true)
    private val bluetooth = object : BluetoothPower { override val on = btOn }
    private val env = mockk<app.kilya.data.ble.BleEnvironment> { every { hasPermissions } returns true }
    private val watchdog = TrackingWatchdog(auth, preference, controller, devices, bluetooth, env)

    @Test
    fun restartsWhenEnabledButNotRunning() = runTest {
        assertTrue(watchdog.heal("test"))
        coVerify(exactly = 1) { devices.resumeTracking() }
    }

    @Test
    fun leavesRunningOrStoppedTrackingAlone() = runTest {
        state.value = TrackingState.Active(TrackingTarget("d", "a"))
        assertFalse(watchdog.heal("çalışıyor"))
        state.value = TrackingState.Idle
        enabled = false
        assertFalse("kullanıcı durdurdu", watchdog.heal("durduruldu"))
        every { auth.hasSession } returns false
        enabled = true
        assertFalse("oturum yok", watchdog.heal("oturumsuz"))
        coVerify(exactly = 0) { devices.resumeTracking() }
    }

    @Test
    fun waitsForBluetooth() = runTest {
        btOn.value = false
        assertFalse(watchdog.heal("bluetooth kapalı"))
        coVerify(exactly = 0) { devices.resumeTracking() }
        btOn.value = true
        assertTrue(watchdog.heal("bluetooth açıldı"))
    }

    @Test
    fun skipsWithoutBluetoothPermission() = runTest {
        every { env.hasPermissions } returns false
        assertFalse(watchdog.heal("izin yok"))
        coVerify(exactly = 0) { devices.resumeTracking() }
    }

    @Test
    fun backgroundStartRestrictionDoesNotCrash() = runTest {
        coEvery { devices.resumeTracking() } throws IllegalStateException("ForegroundServiceStartNotAllowedException")
        assertFalse(watchdog.heal("arka plan"))
    }
}
