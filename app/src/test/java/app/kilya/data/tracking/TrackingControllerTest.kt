package app.kilya.data.tracking

import app.kilya.data.ble.BleResult
import app.kilya.data.alert.AlertPreferences
import app.kilya.data.alert.AlertSink
import app.kilya.data.ble.BleConnectionState
import app.kilya.data.ble.BleError
import app.kilya.data.ble.CalibrationEvent
import app.kilya.data.ble.fake.FakeBleDevice
import app.kilya.data.ble.fake.Scenario
import app.kilya.data.local.PostureStore
import app.kilya.data.local.SyncState
import app.kilya.data.sync.SyncScheduler
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.VibrationMode
import app.kilya.domain.posture.IgnoreReason
import io.mockk.coVerify
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** İş 7.1: sahte cihaz → izleme → Room'a giden dakikalar; sanal saatle. */
@OptIn(ExperimentalCoroutinesApi::class)
class TrackingControllerTest {

    /** Sanal saat 09:15:00'ta başlar. */
    private fun TestScope.clock() = object : AppClock {
        override fun now(): Instant = START.plusMillis(currentTime)
        override fun elapsedNanos(): Long = currentTime * 1_000_000
    }

    private class ListStore : PostureStore {
        val saved = mutableListOf<Pair<String, PostureMinute>>()
        override suspend fun save(deviceId: String, minute: PostureMinute) { saved += deviceId to minute }
        override suspend fun pendingCounts() = saved.groupingBy { it.first }.eachCount()
        override suspend fun pending(deviceId: String, notBefore: Instant, notAfter: Instant, limit: Int) = emptyList<PostureMinute>()
        override fun observePendingCount() = kotlinx.coroutines.flow.flowOf(saved.size)
        override suspend fun pendingBetween(from: Instant, to: Instant) = saved.map { it.second }
        override suspend fun mark(deviceId: String, minuteStarts: List<Instant>, state: SyncState, at: Instant) = Unit
        override suspend fun expireOlderThan(before: Instant) = 0
        override suspend fun deleteFinishedBefore(before: Instant) = 0
    }

    private val store = ListStore()
    private val scheduler = mockk<SyncScheduler>(relaxed = true)
    private val target = TrackingTarget(deviceId = "dev-1", address = FakeBleDevice.ADDRESS)
    private val alerted = mutableListOf<VibrationMode>()
    private val alertSink = AlertSink { alerted += it }

    private object NoQuiet : AlertPreferences {
        override val nightQuiet = flowOf(false)
        override suspend fun setNightQuiet(enabled: Boolean) = Unit
    }

    private suspend fun TestScope.calibrated(device: FakeBleDevice) {
        device.connect(FakeBleDevice.ADDRESS)
        val done = backgroundScope.launch { device.calibrationEvents.filterIsInstance<CalibrationEvent.Done>().first() }
        device.startCalibration()
        advanceTimeBy(3_000)
        runCurrent()
        assertTrue(done.isCompleted && device.calibrated)
    }

    @Test
    fun streamsAndWritesWholeMinutes() = runTest {
        val device = FakeBleDevice(backgroundScope, clock(), Scenario.good())
        calibrated(device)
        val controller = TrackingController(device, store, scheduler, clock(), alertSink, NoQuiet, backgroundScope)

        assertTrue(controller.start(target))
        advanceTimeBy(500) // akış komutunun yanıt gecikmesi
        assertTrue(device.state.value is BleConnectionState.Streaming)

        advanceTimeBy(3 * 60_000L)
        runCurrent()
        assertTrue("en az iki tam dakika: ${store.saved.size}", store.saved.size >= 2)
        assertTrue(store.saved.all { it.first == "dev-1" && it.second.score == 100 })
        assertEquals(60, store.saved[1].second.goodSeconds)
        coVerify(atLeast = 2) { scheduler.onMinuteSaved() }

        controller.stop()
        assertEquals(BleConnectionState.Idle, device.state.value)
        assertEquals(TrackingState.Idle, controller.state.value)
    }

    @Test
    fun newPeriodRestartsOpenStream() = runTest {
        val device = FakeBleDevice(backgroundScope, clock(), Scenario.good())
        calibrated(device)
        val controller = TrackingController(device, store, scheduler, clock(), alertSink, NoQuiet, backgroundScope)
        assertTrue(controller.start(target))
        advanceTimeBy(500)
        assertEquals(100, (device.getInfo() as BleResult.Ok).value.periodMs)

        // Cihaz ayarlarında ölçüm aralığı değişti; akış açıkken yeni ayarla yeniden başlamalı.
        // Arada "boşta" görünmemeli: ön plan servisi bunu izlemenin bitmesi sayıp kapanır.
        val seen = mutableListOf<TrackingState>()
        backgroundScope.launch { controller.state.collect { seen += it } }
        runCurrent()
        assertTrue(controller.start(target.copy(periodMs = 200)))
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(device.state.value is BleConnectionState.Streaming)
        assertEquals(200, (device.getInfo() as BleResult.Ok).value.periodMs)
        assertTrue("yeniden başlarken durum: $seen", seen.all { it is TrackingState.Active })
        controller.stop()
    }

    @Test
    fun linkLossWritesPartialMinuteAndRestartsStream() = runTest {
        val device = FakeBleDevice(backgroundScope, clock(), Scenario.bad())
        calibrated(device)
        val controller = TrackingController(device, store, scheduler, clock(), alertSink, NoQuiet, backgroundScope)
        controller.start(target)
        runCurrent()

        advanceTimeBy(30_000) // ~09:15:33; dakika dolmadan
        runCurrent()
        val before = store.saved.size
        assertEquals(0, before)
        backgroundScope.launch { device.simulateLinkLoss() }
        runCurrent()
        assertEquals("kısmi dakika yazıldı", before + 1, store.saved.size)
        assertEquals(0, store.saved.last().second.score)

        advanceTimeBy(1_000)
        runCurrent()
        assertTrue("yeniden bağlanınca akış yeniden başladı", device.state.value is BleConnectionState.Streaming)
        controller.stop()
    }

    @Test
    fun uncalibratedDeviceIsReportedAndWritesNothing() = runTest {
        val device = FakeBleDevice(backgroundScope, clock(), Scenario.good())
        val controller = TrackingController(device, store, scheduler, clock(), alertSink, NoQuiet, backgroundScope)
        controller.start(target)
        advanceTimeBy(2 * 60_000L)
        runCurrent()

        assertEquals(IgnoreReason.NOT_CALIBRATED, controller.live.value?.ignoreReason)
        controller.stop()
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun sustainedBadPostureAlertsOnceAndIsCountedInTheMinute() = runTest {
        val device = FakeBleDevice(backgroundScope, clock(), Scenario.bad())
        calibrated(device)
        val controller = TrackingController(device, store, scheduler, clock(), alertSink, NoQuiet, backgroundScope)
        controller.start(target.copy(holdSeconds = 5, vibrationMode = VibrationMode.STRONG))
        advanceTimeBy(20_000) // 09:15:23'e kadar, tek dakika içinde
        runCurrent()

        assertEquals("kesintisiz kötü duruşta tek uyarı", listOf(VibrationMode.STRONG), alerted)
        controller.stop()
        assertEquals(1, store.saved.single().second.vibrationCount)
    }

    @Test
    fun connectFailureEndsInFailedState() = runTest {
        val device = FakeBleDevice(backgroundScope, clock(), Scenario.good())
        val controller = TrackingController(device, store, scheduler, clock(), alertSink, NoQuiet, backgroundScope)
        assertFalse(controller.start(target.copy(address = "00:00:00:00:00:00")))
        assertEquals(TrackingState.Failed(BleError.Timeout), controller.state.value)
    }

    private companion object {
        val START: Instant = Instant.parse("2026-10-28T09:15:00Z")
    }
}
