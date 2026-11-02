package app.kilya.data.fall

import app.kilya.data.ble.fake.FakeBleDevice
import app.kilya.data.ble.fake.Scenario
import app.kilya.data.ble.protocol.OrientPacket
import app.kilya.data.repository.fake.FakeEventsRepository
import app.kilya.data.sync.SyncOutcome
import app.kilya.data.sync.SyncScheduler
import app.kilya.domain.fall.FallDetection
import app.kilya.domain.fall.FallDetector
import app.kilya.domain.fall.FallSample
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.AppError
import app.kilya.domain.model.FallStatus
import io.mockk.mockk
import io.mockk.verify
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** İş 8.4 ve Aşama 13: önce POST sonra PATCH, çevrimdışı sıra, hatalar, sahte düşme. */
class FallEventsTest {

    private val now = Instant.parse("2026-11-02T10:00:00Z")
    private val clock = object : AppClock {
        override fun now() = now
        override fun elapsedNanos() = 0L
    }
    private val store = MemoryFallStore()
    private val events = FakeEventsRepository()
    private val scheduler = mockk<SyncScheduler>(relaxed = true)
    private val notifier = RecordingNotifier()
    private val recorder = FallRecorder(store, notifier, scheduler)
    private val sync = FallSync(store, events, clock)

    @Test
    fun recordSavesNotifiesAndSchedulesSync() = runTest {
        val e = recorder.record(DEVICE, now, 0.8)
        assertEquals(FallStatus.PENDING, store.rows[e.clientEventId]!!.status)
        assertEquals(listOf(e.clientEventId), notifier.shown)
        verify { scheduler.syncNow() }
        assertEquals("ana ekranda yanıt bekliyor", e.clientEventId, store.observeUnanswered(now.minusSeconds(60)).first().single().clientEventId)
    }

    @Test
    fun newEventIsPostedOnce() = runTest {
        val e = recorder.record(DEVICE, now, 0.8)
        assertEquals(SyncOutcome.Done(1, 0, 0), sync.run())
        val row = store.rows.getValue(e.clientEventId)
        assertTrue(row.synced)
        assertNotNull(row.serverId)
        assertEquals(FallStatus.PENDING, events.events.getValue(row.serverId!!).status)

        sync.run()
        assertEquals("gönderilmiş olay tekrar gitmez", listOf("reportFall"), events.calls)
    }

    @Test
    fun answerGivenOfflineIsPostedThenPatched() = runTest {
        val e = recorder.record(DEVICE, now, 0.8)
        recorder.answer(e.clientEventId, FallStatus.DISMISSED)
        assertEquals(listOf(e.clientEventId), notifier.cancelled)

        sync.run()
        assertEquals(listOf("reportFall", "updateFall"), events.calls)
        assertEquals(FallStatus.DISMISSED, events.events.values.single().status)
        assertTrue(store.rows.getValue(e.clientEventId).synced)
    }

    @Test
    fun changedAnswerIsSentAgainWithTheSameServerId() = runTest {
        val e = recorder.record(DEVICE, now, 0.8)
        recorder.answer(e.clientEventId, FallStatus.DISMISSED)
        sync.run()
        recorder.answer(e.clientEventId, FallStatus.CONFIRMED)
        sync.run()
        assertEquals(listOf("reportFall", "updateFall", "updateFall"), events.calls)
        assertEquals(FallStatus.CONFIRMED, events.events.values.single().status)
    }

    @Test
    fun networkErrorKeepsEventForRetry() = runTest {
        val e = recorder.record(DEVICE, now, 0.8)
        events.failNext = AppError.Network
        assertEquals(SyncOutcome.Retry(null), sync.run())
        assertFalse(store.rows.getValue(e.clientEventId).synced)
        assertEquals(SyncOutcome.Done(1, 0, 0), sync.run())
    }

    @Test
    fun patchFailureKeepsServerIdSoPostIsNotRepeated() = runTest {
        val e = recorder.record(DEVICE, now, 0.8)
        recorder.answer(e.clientEventId, FallStatus.CONFIRMED)
        assertEquals(SyncOutcome.Done(1, 0, 0), sync.run())
        recorder.answer(e.clientEventId, FallStatus.DISMISSED)
        events.failNext = AppError.Server(503)
        assertEquals(SyncOutcome.Retry(null), sync.run()) // PATCH düştü
        assertNotNull(store.rows.getValue(e.clientEventId).serverId)
        sync.run()
        assertEquals(1, events.calls.count { it == "reportFall" })
        assertEquals(FallStatus.DISMISSED, events.events.values.single().status)
    }

    @Test
    fun consentAndSessionErrorsStopTheRound() = runTest {
        recorder.record(DEVICE, now, 0.8)
        events.failNext = AppError.ConsentRequired
        assertEquals(SyncOutcome.ConsentRequired, sync.run())
        events.failNext = AppError.Unauthorized
        assertEquals(SyncOutcome.SessionExpired, sync.run())
        assertEquals(1, store.unsynced().size)
    }

    @Test
    fun rejectedOrTooOldEventsAreAbandoned() = runTest {
        val old = recorder.record(DEVICE, now.minus(Duration.ofDays(31)), 0.8)
        val bad = recorder.record(DEVICE, now, 0.8)
        events.failNext = AppError.Validation(listOf("occurredAt"))
        // Eski olay hiç gönderilmez; diğeri 400 alır
        assertEquals(SyncOutcome.Done(0, 2, 0), sync.run())
        assertEquals(listOf("reportFall"), events.calls)
        assertNull("vazgeçildi ve 7 günden eski: temizlendi", store.rows[old.clientEventId])
        assertTrue(store.rows.getValue(bad.clientEventId).synced)
    }

    @Test
    fun syncedEventsAreCleanedAfterAWeek() = runTest {
        val e = recorder.record(DEVICE, now.minus(Duration.ofDays(8)), 0.8)
        sync.run()
        assertNull("gönderildi ve 7 günden eski", store.rows[e.clientEventId])
    }

    /** Sahte cihazın düşme senaryosu algılayıcıyı gerçekten tetikliyor (emülatör denemesinin temeli). */
    @Test
    fun fakeDeviceFallScenarioIsDetected() = runTest {
        val virtualClock = object : AppClock {
            override fun now(): Instant = Instant.EPOCH.plusMillis(testScheduler.currentTime)
            override fun elapsedNanos() = testScheduler.currentTime * 1_000_000
        }
        val device = FakeBleDevice(backgroundScope, virtualClock, Scenario.good())
        val detector = FallDetector()
        val found = mutableListOf<FallDetection>()
        backgroundScope.launch {
            device.samples.collect { s ->
                val p = s.packet as OrientPacket
                detector.onSample(FallSample(s.receivedAtNanos / 1_000_000, p.ax, p.ay, p.az, p.moving))?.let(found::add)
            }
        }
        device.connect(FakeBleDevice.ADDRESS)
        device.startStream(400)
        advanceTimeBy(30_000)
        assertTrue("dik otururken olay yok", found.isEmpty())

        device.scenario = Scenario.fall()
        advanceTimeBy(20_000)
        assertEquals(1, found.size)
        // Serbest düşme + çarpma ve ~75° duruş değişimi
        assertEquals(0.88, found.single().confidence, 0.02)
        advanceTimeBy(60_000)
        assertEquals("yerde yatmaya devam etmek yeni olay değil", 1, found.size)
    }

    private class RecordingNotifier : FallNotifier {
        val shown = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        override fun show(event: LocalFall) { shown += event.clientEventId }
        override fun cancel(clientEventId: String) { cancelled += clientEventId }
    }

    private companion object {
        const val DEVICE = "8f2b6a52-3c0e-4f43-9a8e-0c4a4c1e2b11"
    }
}

/** Room'un davranışını taklit eden bellek içi depo. */
class MemoryFallStore : FallStore {
    private val state = MutableStateFlow<Map<String, LocalFall>>(emptyMap())
    val rows: Map<String, LocalFall> get() = state.value

    private fun edit(id: String, f: (LocalFall) -> LocalFall) {
        state.value[id]?.let { state.value = state.value + (id to f(it)) }
    }

    override suspend fun insert(event: LocalFall) {
        if (event.clientEventId !in state.value) state.value = state.value + (event.clientEventId to event)
    }
    override suspend fun unsynced() = state.value.values.filter { !it.synced }.sortedBy { it.occurredAt }
    override fun observeUnanswered(since: Instant) =
        state.map { m -> m.values.filter { it.status == FallStatus.PENDING && it.occurredAt >= since }.sortedByDescending { it.occurredAt } }
    override suspend fun setServerId(id: String, serverId: String) = edit(id) { it.copy(serverId = serverId) }
    override suspend fun answer(id: String, status: FallStatus) = edit(id) { it.copy(status = status, synced = false) }
    override suspend fun markSynced(id: String, status: FallStatus) = edit(id) { if (it.status == status) it.copy(synced = true) else it }
    override suspend fun abandon(id: String) = edit(id) { it.copy(synced = true) }
    override suspend fun deleteSyncedBefore(cutoff: Instant) {
        state.value = state.value.filterValues { !(it.synced && it.occurredAt < cutoff) }
    }
}
