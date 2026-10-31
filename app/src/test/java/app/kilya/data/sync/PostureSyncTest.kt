package app.kilya.data.sync

import app.kilya.api.endpoint.PostureApi
import app.kilya.data.local.MinuteMerge
import app.kilya.data.local.PostureStore
import app.kilya.data.local.SyncState
import app.kilya.data.remote.HttpClients
import app.kilya.data.remote.auth.InMemoryTokenStore
import app.kilya.data.remote.auth.SessionExpiredListener
import app.kilya.data.remote.auth.TokenPair
import app.kilya.data.repository.ApiPostureRepository
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.RetryPolicy
import java.time.Duration
import java.time.Instant
import java.util.Collections
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

/** İş 8.2–8.3: her yanıt kodunda senkronun davranışı, gerçek HTTP katmanıyla (MockWebServer). */
class PostureSyncTest {

    @get:Rule val timeout: Timeout = Timeout.seconds(30)

    private val now = Instant.parse("2026-10-28T12:00:00Z")
    private val server = MockWebServer()
    private val backend = FakeBackend()
    private val store = FakeStore()
    private val tokenStore = InMemoryTokenStore()
    private val missing = mutableListOf<String>()
    private lateinit var sync: PostureSync

    private val clock = object : AppClock {
        override fun now() = now
        override fun elapsedNanos() = 0L
    }

    @Before
    fun setUp() {
        server.dispatcher = backend
        server.start()
        runBlocking { tokenStore.save(TokenPair("a1", "r1")) }
        val baseUrl = server.url("/").toString()
        val client = HttpClients.authenticated(
            base = HttpClients.base(UA, debugLogging = false),
            baseUrl = baseUrl,
            userAgent = UA,
            tokenStore = tokenStore,
            sessionListener = SessionExpiredListener { },
        )
        val api = HttpClients.retrofit(client, baseUrl).create(PostureApi::class.java)
        val repo = ApiPostureRepository(api, RetryPolicy(initialDelay = 1.milliseconds, jitter = 0.0))
        sync = PostureSync(store, repo, clock) { missing += it }
    }

    @After
    fun tearDown() = server.close()

    private fun minute(minutesAgo: Long, score: Int = 80) = PostureMinute(
        minuteStart = now.minus(Duration.ofMinutes(minutesAgo)),
        goodSeconds = 48, badSeconds = 12, avgPitch = 10.5, avgRoll = -3.25, score = score,
    )

    private suspend fun seed(device: String, vararg minutesAgo: Long) = minutesAgo.forEach { store.save(device, minute(it)) }

    @Test
    fun successMarksEverythingSentInBatchesOf500PerDevice() = runBlocking {
        (1L..1200L).forEach { store.save(DEV_A, minute(it)) }
        seed(DEV_B, 3, 2)

        val outcome = sync.run()

        assertEquals(SyncOutcome.Done(sent = 1202, quarantined = 0, expired = 0), outcome)
        assertEquals(listOf(500, 500, 200, 2), backend.batches.map { it.second.size })
        assertTrue("paket tek cihaza ait", backend.batches.take(3).all { it.first == DEV_A })
        // En eskiden yeniye
        val first = backend.batches[0].second
        assertEquals(now.minus(Duration.ofMinutes(1200)).toString(), first.first().let { Instant.parse(it).toString() })
        assertTrue(first.zipWithNext().all { (a, b) -> Instant.parse(a) < Instant.parse(b) })
        assertEquals(0, store.pendingCounts().values.sum())
    }

    @Test
    fun resendingAfterLostResponseIsSafe() = runBlocking {
        seed(DEV_A, 3, 2, 1)
        backend.dropResponseOnce = true // sunucu kaydetti ama yanıt kayboldu (500)

        // Depo aynı paketi yeniden dener; sunucu hepsini kopya sayar
        assertEquals(SyncOutcome.Done(3, 0, 0), sync.run())
        assertEquals(listOf(3, 0), backend.insertedCounts)
        assertEquals(3, backend.stored.size)
        assertEquals(0, store.pendingCounts().values.sum())
    }

    @Test
    fun badRequestSplitsBatchAndQuarantinesOnlyTheBadMinute() = runBlocking {
        seed(DEV_A, 8, 7, 6, 5, 4, 3, 2, 1)
        backend.rejected += now.minus(Duration.ofMinutes(5)).toString()

        val outcome = sync.run()

        assertEquals(SyncOutcome.Done(sent = 7, quarantined = 1, expired = 0), outcome)
        assertEquals(SyncState.QUARANTINED, store.state(DEV_A, minute(5).minuteStart))
        assertEquals(7, backend.stored.size)
    }

    @Test
    fun tooLargeSplitsInHalves() = runBlocking {
        (1L..10L).forEach { store.save(DEV_A, minute(it)) }
        backend.maxBatch = 3

        assertEquals(SyncOutcome.Done(10, 0, 0), sync.run())
        assertEquals(listOf(10, 5, 2, 3, 5, 2, 3), backend.batches.map { it.second.size }) // 413 → yarıya böl
        assertTrue(backend.insertedCounts.all { it <= 3 })
        assertEquals(10, backend.stored.size)
    }

    @Test
    fun consentRequiredStopsWithoutMarking() = runBlocking {
        seed(DEV_A, 2, 1)
        backend.status = 403

        assertEquals(SyncOutcome.ConsentRequired, sync.run())
        assertEquals(2, store.pendingCounts()[DEV_A])
    }

    @Test
    fun unauthorizedAfterFailedRefreshEndsSession() = runBlocking {
        seed(DEV_A, 1)
        backend.status = 401

        assertEquals(SyncOutcome.SessionExpired, sync.run())
        assertEquals(1, store.pendingCounts()[DEV_A])
    }

    @Test
    fun missingDeviceIsSkippedOthersContinue() = runBlocking {
        seed(DEV_A, 2, 1)
        seed(DEV_B, 1)
        backend.missingDevices += DEV_A

        assertEquals(SyncOutcome.Done(1, 0, 0), sync.run())
        assertEquals(listOf(DEV_A), missing)
        assertEquals(2, store.pendingCounts()[DEV_A])
    }

    @Test
    fun rateLimitAndServerErrorsAreRetriedLater() = runBlocking {
        seed(DEV_A, 1)
        backend.status = 429
        backend.retryAfter = "120"
        assertEquals(SyncOutcome.Retry(120), sync.run())

        backend.status = 503
        assertEquals(SyncOutcome.Retry(null), sync.run())
        assertEquals(1, store.pendingCounts()[DEV_A])
    }

    @Test
    fun oldMinutesExpireAndFutureMinutesWait() = runBlocking {
        seed(DEV_A, Duration.ofDays(31).toMinutes(), 1)
        store.save(DEV_A, minute(-10)) // telefon saati 10 dk ileri

        assertEquals(SyncOutcome.Done(sent = 1, quarantined = 0, expired = 1), sync.run())
        // Süresi dolan satır gönderilmedi; bir haftadan eski olduğu için aynı turda temizlendi
        assertEquals(null, store.state(DEV_A, minute(Duration.ofDays(31).toMinutes()).minuteStart))
        assertEquals(SyncState.PENDING, store.state(DEV_A, minute(-10).minuteStart))
        assertEquals(1, backend.stored.size)
    }

    @Test
    fun finishedRowsAreCleanedAfterAWeek() = runBlocking {
        seed(DEV_A, Duration.ofDays(8).toMinutes(), 1)
        sync.run() // ikisi de gönderildi
        sync.run() // 8 günlük satır artık silinir
        assertEquals(setOf(minute(1).minuteStart), store.rows.keys.map { it.second }.toSet())
    }

    // ---------------------------------------------------------------- sahteler

    /** `POST /posture/batch` taklidi: sunucu kurallarının senkronu ilgilendiren kısmı. */
    private class FakeBackend : Dispatcher() {
        val batches: MutableList<Pair<String, List<String>>> = Collections.synchronizedList(mutableListOf())
        val stored: MutableSet<Pair<String, String>> = Collections.synchronizedSet(mutableSetOf())
        val insertedCounts = Collections.synchronizedList(mutableListOf<Int>())
        val rejected = mutableSetOf<String>()
        val missingDevices = mutableSetOf<String>()
        var maxBatch = 500
        var status: Int? = null
        var retryAfter: String? = null
        @Volatile var dropResponseOnce = false

        override fun dispatch(request: RecordedRequest): MockResponse {
            if (request.url.encodedPath == "/api/v1/auth/refresh") return json(401, "{}")
            status?.let { code ->
                val b = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body("""{"statusCode":$code}""")
                retryAfter?.let { b.addHeader("Retry-After", it) }
                return b.build()
            }
            val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
            val device = body.getValue("deviceId").jsonPrimitive.content
            val minutes = body.getValue("minutes").jsonArray.map { Instant.parse(it.jsonObject.getValue("minuteStart").jsonPrimitive.content).toString() }
            batches += device to minutes
            if (device in missingDevices) return json(404, """{"statusCode":404}""")
            if (minutes.size > maxBatch) return json(413, """{"statusCode":413}""")
            if (minutes.any { it in rejected }) return json(400, """{"statusCode":400,"message":["minuteStart"]}""")
            val inserted = minutes.count { stored.add(device to it) }
            insertedCounts += inserted
            if (dropResponseOnce) {
                dropResponseOnce = false
                return MockResponse.Builder().code(500).body("{}").build()
            }
            return json(201, """{"received":${minutes.size},"inserted":$inserted,"duplicates":${minutes.size - inserted}}""")
        }

        private fun json(code: Int, body: String) =
            MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
    }

    /** Bellekte [PostureStore]; Room sürümüyle aynı kurallar (Room testi androidTest'te). */
    private class FakeStore : PostureStore {
        data class Row(val minute: PostureMinute, val state: SyncState)
        val rows = sortedMapOf<Pair<String, Instant>, Row>(compareBy({ it.first }, { it.second }))

        fun state(device: String, minuteStart: Instant) = rows[device to minuteStart]?.state

        override suspend fun save(deviceId: String, minute: PostureMinute) {
            val key = deviceId to minute.minuteStart
            val existing = rows[key]
            rows[key] = when {
                existing == null -> Row(minute, SyncState.PENDING)
                existing.state == SyncState.PENDING -> Row(MinuteMerge.merge(existing.minute, minute), SyncState.PENDING)
                else -> existing
            }
        }

        override suspend fun pendingCounts() =
            rows.filter { it.value.state == SyncState.PENDING }.keys.groupingBy { it.first }.eachCount()

        override suspend fun pending(deviceId: String, notBefore: Instant, notAfter: Instant, limit: Int) =
            rows.filter { (k, v) -> k.first == deviceId && v.state == SyncState.PENDING && k.second in notBefore..notAfter }
                .values.map { it.minute }.take(limit)

        override fun observePendingCount() = kotlinx.coroutines.flow.flowOf(0)

        override suspend fun pendingBetween(from: Instant, to: Instant) =
            rows.filter { (k, v) -> v.state == SyncState.PENDING && k.second >= from && k.second < to }.values.map { it.minute }

        override suspend fun mark(deviceId: String, minuteStarts: List<Instant>, state: SyncState, at: Instant) {
            minuteStarts.forEach { m ->
                rows[deviceId to m]?.takeIf { it.state == SyncState.PENDING }?.let { rows[deviceId to m] = it.copy(state = state) }
            }
        }

        override suspend fun expireOlderThan(before: Instant): Int {
            val old = rows.filter { (k, v) -> v.state == SyncState.PENDING && k.second < before }.keys
            old.forEach { rows[it] = rows.getValue(it).copy(state = SyncState.EXPIRED) }
            return old.size
        }

        override suspend fun deleteFinishedBefore(before: Instant): Int {
            val old = rows.filter { (k, v) -> v.state != SyncState.PENDING && k.second < before }.keys.toList()
            old.forEach { rows.remove(it) }
            return old.size
        }
    }

    private companion object {
        const val UA = "Kilya-Android/test"
        const val DEV_A = "0b9c3c1e-1111-4a5b-8c6d-000000000001"
        const val DEV_B = "0b9c3c1e-2222-4a5b-8c6d-000000000002"
    }
}
