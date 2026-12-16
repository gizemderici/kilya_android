package app.kilya.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import app.kilya.data.fall.FallStore
import app.kilya.data.fall.FallSync
import app.kilya.data.fall.LocalFall
import app.kilya.data.local.PostureStore
import app.kilya.data.local.SyncState
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.BatchResult
import app.kilya.domain.model.FallEvent
import app.kilya.domain.model.FallStatus
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.StoredPostureMinute
import app.kilya.domain.repository.EventsRepository
import app.kilya.domain.repository.PostureRepository
import java.time.Instant
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * İş 14.2: `SyncWorker`'ın senkron sonucunu WorkManager sonucuna çevirmesi.
 * Yanıt kodlarının ayrıntısı `PostureSyncTest`'te (MockWebServer).
 */
@RunWith(AndroidJUnit4::class)
class SyncWorkerTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val now = Instant.parse("2026-10-31T12:00:00Z")
    private val clock = object : AppClock {
        override fun now() = now
        override fun elapsedNanos() = 0L
    }

    /** Tek bekleyen dakikası olan depo. */
    private class OneMinuteStore(minute: PostureMinute) : PostureStore {
        val rows = mutableMapOf(minute.minuteStart to (minute to SyncState.PENDING))
        override suspend fun save(deviceId: String, minute: PostureMinute) = Unit
        override suspend fun pendingCounts() = rows.values.count { it.second == SyncState.PENDING }.let { if (it == 0) emptyMap() else mapOf(DEV to it) }
        override fun observePendingCount() = flowOf(0)
        override suspend fun pending(deviceId: String, notBefore: Instant, notAfter: Instant, limit: Int) =
            rows.values.filter { it.second == SyncState.PENDING }.map { it.first }
        override suspend fun pendingBetween(from: Instant, to: Instant) = emptyList<PostureMinute>()
        override suspend fun mark(deviceId: String, minuteStarts: List<Instant>, state: SyncState, at: Instant) {
            minuteStarts.forEach { m -> rows[m]?.let { rows[m] = it.first to state } }
        }
        override suspend fun expireOlderThan(before: Instant) = 0
        override suspend fun deleteFinishedBefore(before: Instant) = 0
    }

    /** Bekleyen düşme olayı yok: iş yalnızca duruş sonucuna göre biter. */
    private object NoFalls : FallStore {
        override suspend fun insert(event: LocalFall) = Unit
        override suspend fun unsynced() = emptyList<LocalFall>()
        override fun observeUnanswered(since: Instant) = flowOf(emptyList<LocalFall>())
        override suspend fun setServerId(id: String, serverId: String) = Unit
        override suspend fun answer(id: String, status: FallStatus) = Unit
        override suspend fun markSynced(id: String, status: FallStatus) = Unit
        override suspend fun abandon(id: String) = Unit
        override suspend fun deleteSyncedBefore(cutoff: Instant) = Unit
    }

    private object NoEvents : EventsRepository {
        override suspend fun reportFall(clientEventId: String, deviceId: String, occurredAt: Instant, confidence: Double) =
            AppResult.Err(AppError.Unknown())
        override suspend fun listFalls(from: Instant?, to: Instant?) = AppResult.Ok(emptyList<FallEvent>())
        override suspend fun updateFall(eventId: String, status: FallStatus) = AppResult.Err(AppError.Unknown())
    }

    private fun run(response: AppResult<BatchResult>): Pair<ListenableWorker.Result, OneMinuteStore> {
        val store = OneMinuteStore(PostureMinute(now.minusSeconds(120), 50, 10, 1.0, 2.0, 83))
        val repo = object : PostureRepository {
            override suspend fun uploadBatch(deviceId: String, minutes: List<PostureMinute>) = response
            override suspend fun getMinutes(from: Instant, to: Instant, deviceId: String?) =
                AppResult.Ok(emptyList<StoredPostureMinute>())
        }
        val sync = PostureSync(store, repo, clock) { }
        val worker = TestListenableWorkerBuilder<SyncWorker>(context)
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                    SyncWorker(appContext, workerParameters, sync, FallSync(NoFalls, NoEvents, clock)) { false }
            })
            .build()
        return runBlocking { worker.doWork() } to store
    }

    @Test
    fun successMarksSentAndSucceeds() {
        val (result, store) = run(AppResult.Ok(BatchResult(1, 1, 0)))
        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(SyncState.SYNCED, store.rows.values.single().second)
    }

    @Test
    fun transientErrorsAreRetried() {
        assertEquals(ListenableWorker.Result.retry(), run(AppResult.Err(AppError.Network)).first)
        assertEquals(ListenableWorker.Result.retry(), run(AppResult.Err(AppError.Server(503))).first)
        assertEquals(ListenableWorker.Result.retry(), run(AppResult.Err(AppError.RateLimited(30))).first)
    }

    @Test
    fun consentAndSessionProblemsStopWithoutRetryAndKeepData() {
        val (consent, store) = run(AppResult.Err(AppError.ConsentRequired))
        assertEquals(ListenableWorker.Result.success(), consent)
        assertEquals(SyncState.PENDING, store.rows.values.single().second)
        assertEquals(ListenableWorker.Result.success(), run(AppResult.Err(AppError.Unauthorized)).first)
    }

    @Test
    fun rejectedMinuteIsQuarantinedNotRetriedForever() {
        val (result, store) = run(AppResult.Err(AppError.Validation(listOf("minuteStart"))))
        assertEquals(ListenableWorker.Result.success(), result)
        assertEquals(SyncState.QUARANTINED, store.rows.values.single().second)
    }

    private companion object {
        const val DEV = "0b9c3c1e-1111-4a5b-8c6d-000000000001"
    }
}
