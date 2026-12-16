package app.kilya.data.repository

import app.kilya.domain.model.Gender
import app.kilya.domain.model.ClearableProfileField
import app.kilya.data.remote.ProfileClearApi
import app.kilya.api.endpoint.AuthApi
import app.kilya.api.endpoint.DevicesApi
import app.kilya.api.endpoint.EventsApi
import app.kilya.api.endpoint.MeApi
import app.kilya.api.endpoint.PostureApi
import app.kilya.api.endpoint.RecommendationsApi
import app.kilya.api.endpoint.StatsApi
import app.kilya.data.remote.HttpClients
import app.kilya.data.remote.auth.InMemoryTokenStore
import app.kilya.data.remote.auth.SessionExpiredListener
import app.kilya.data.remote.auth.TokenPair
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.DeviceSettings
import app.kilya.domain.model.FallStatus
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.ProfileUpdate
import app.kilya.domain.model.RetryPolicy
import app.kilya.domain.model.StreamMode
import app.kilya.domain.model.VibrationMode
import java.time.Instant
import java.time.LocalDate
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import retrofit2.Retrofit

/** Depoların backend'le uyumu: token kaydı, eşlemeler, tekrar deneme, çıkış (İş 2.7). */
class ApiRepositoriesTest {

    @get:Rule val timeout: Timeout = Timeout.seconds(20)

    private val server = MockWebServer()
    private val tokenStore = InMemoryTokenStore()
    private val fastRetry = RetryPolicy(initialDelay = 1.milliseconds, jitter = 0.0)
    private lateinit var retrofit: Retrofit

    private val auth by lazy { ApiAuthRepository(retrofit.create(AuthApi::class.java), tokenStore, UA) }
    private val user by lazy { ApiUserRepository(retrofit.create(MeApi::class.java), retrofit.create(ProfileClearApi::class.java), tokenStore, fastRetry, UA) }
    private val devices by lazy { ApiDeviceRepository(retrofit.create(DevicesApi::class.java), fastRetry) }
    private val posture by lazy { ApiPostureRepository(retrofit.create(PostureApi::class.java), fastRetry) }
    private val stats by lazy {
        ApiStatsRepository(retrofit.create(StatsApi::class.java), retrofit.create(RecommendationsApi::class.java), fastRetry)
    }
    private val events by lazy { ApiEventsRepository(retrofit.create(EventsApi::class.java), fastRetry) }

    @Before
    fun setUp() {
        server.start()
        val baseUrl = server.url("/").toString()
        val client = HttpClients.authenticated(
            base = HttpClients.base(UA, debugLogging = false),
            baseUrl = baseUrl,
            userAgent = UA,
            tokenStore = tokenStore,
            sessionListener = SessionExpiredListener { },
        )
        retrofit = HttpClients.retrofit(client, baseUrl)
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun loginSavesTokensAndReturnsUser() = runBlocking {
        enqueue(200, AUTH_JSON)

        val result = auth.login("ayse@example.com", "parola123")

        assertEquals("u-1", (result as AppResult.Ok).value.id)
        assertEquals("a1", tokenStore.accessToken)
        assertEquals("r1", tokenStore.refreshToken)
        assertTrue(auth.hasSession)
    }

    @Test
    fun registerConflictSavesNothing() = runBlocking {
        enqueue(409, """{"statusCode":409,"message":"Bu e-posta zaten kayıtlı"}""")

        assertEquals(AppResult.Err(AppError.Conflict), auth.register("ayse@example.com", "parola123"))
        assertNull(tokenStore.refreshToken)
    }

    @Test
    fun logoutClearsLocalTokensEvenIfServerFails() = runBlocking {
        tokenStore.save(TokenPair("a1", "r1"))
        enqueue(500, """{"statusCode":500}""")

        auth.logout()

        assertNull(tokenStore.accessToken)
        assertNull(tokenStore.refreshToken)
    }

    @Test
    fun logoutAfterRestartRevokesTheRotatedTokenToo() = runBlocking {
        // Yeniden açılış: yalnızca refresh token var. Çıkış isteği 401 alır, yolda token
        // yenilenir ve istek eski token'la tekrarlanır; yeni token sunucuda açık kalmamalı.
        val backend = LogoutBackend(validRefresh = "r1")
        server.dispatcher = backend
        tokenStore.save(TokenPair("a-eski", "r1"))
        tokenStore.simulateRestart()

        auth.logout()

        assertTrue("Sunucuda açık refresh token kalmamalı: ${backend.liveRefreshTokens}", backend.liveRefreshTokens.isEmpty())
        assertNull(tokenStore.refreshToken)
    }

    @Test
    fun partialProfileUpdateSendsOnlyChangedField() = runBlocking {
        enqueue(200, USER_JSON)

        user.updateProfile(ProfileUpdate(heightCm = 168))

        assertEquals("""{"heightCm":168.0}""", server.takeRequest().body!!.utf8())
    }

    @Test
    fun genderIsSentByName() = runBlocking {
        enqueue(200, USER_JSON)
        user.updateProfile(ProfileUpdate(gender = Gender.FEMALE))
        assertEquals("""{"gender":"FEMALE"}""", server.takeRequest().body!!.utf8())
    }

    @Test
    fun clearedFieldIsSentAsExplicitNull() = runBlocking {
        enqueue(200, USER_JSON)

        user.updateProfile(ProfileUpdate(clear = setOf(ClearableProfileField.DISPLAY_NAME)))

        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("""{"displayName":null}""", request.body!!.utf8())
    }

    @Test
    fun changePasswordStoresNewPair() = runBlocking {
        tokenStore.save(TokenPair("a1", "r1"))
        enqueue(200, AUTH_JSON.replace("\"a1\"", "\"a2\"").replace("\"r1\"", "\"r2\""))

        assertEquals(AppResult.Ok(Unit), user.changePassword("eski-parola", "yeni-parola"))
        assertEquals("r2", tokenStore.refreshToken)
    }

    @Test
    fun uploadBatchRetriesServerErrorAndMapsFields() = runBlocking {
        enqueue(503, """{"statusCode":503}""")
        enqueue(201, """{"received":1,"inserted":1,"duplicates":0}""")

        val result = posture.uploadBatch(
            DEVICE_ID,
            listOf(
                PostureMinute(
                    minuteStart = Instant.parse("2026-10-22T09:15:00Z"),
                    goodSeconds = 42, badSeconds = 18, avgPitch = 12.3456, avgRoll = -3.5, score = 70,
                ),
            ),
        )

        assertEquals(1, (result as AppResult.Ok).value.inserted)
        server.takeRequest() // 503
        val body = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        val minute = body["minutes"]!!.jsonArray.single().jsonObject
        assertEquals("2026-10-22T09:15:00.000Z", minute["minuteStart"]!!.jsonPrimitive.content)
        assertEquals(12.35, minute["avgPitch"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertNull("Gönderilmeyen isteğe bağlı alan yazılmamalı", minute["vibrationCount"])
    }

    @Test
    fun validationIsNotRetried() = runBlocking {
        enqueue(400, """{"statusCode":400,"message":["goodSeconds + badSeconds 60'ı aşamaz"]}""")

        val result = posture.uploadBatch(DEVICE_ID, emptyList())

        assertTrue((result as AppResult.Err).error is AppError.Validation)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun settingsRoundTripKeepsOneDecimalAngle() = runBlocking {
        enqueue(
            200,
            """{"streamPeriodMs":400,"streamMode":"ORIENT","angleThresholdDeg":17.5,"holdSeconds":5,
               "vibrationMode":"SOFT","updatedAt":"2026-10-22T09:00:00.000Z"}""",
        )

        val settings = DeviceSettings(400, StreamMode.ORIENT, 17.54, 5, VibrationMode.SOFT)
        val result = devices.putSettings(DEVICE_ID, settings)

        assertEquals(17.5, (result as AppResult.Ok).value.angleThresholdDeg, 0.0)
        val sent = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
        assertEquals(17.5, sent["angleThresholdDeg"]!!.jsonPrimitive.content.toDouble(), 0.0)
    }

    @Test
    fun missingCalibrationIsNotFound() = runBlocking {
        enqueue(404, """{"statusCode":404,"message":"Bu cihaz için kalibrasyon yapılmamış"}""")

        assertEquals(AppResult.Err(AppError.NotFound), devices.getActiveCalibration(DEVICE_ID))
    }

    @Test
    fun todayStatsMapping() = runBlocking {
        enqueue(
            200,
            """{"date":"2026-10-22","score":72,"wearMinutes":185,"goodRatio":0.71,"vibrationCount":4,
               "goalProgress":{"targetMinutes":240,"goodMinutes":131},"regionLoads":{"orta_bel_sol":0.3}}""",
        )

        val today = (stats.today() as AppResult.Ok).value

        assertEquals(LocalDate.of(2026, 10, 22), today.date)
        assertEquals(72, today.score)
        assertEquals(131, today.goalProgress!!.goodMinutes)
        assertEquals(0.3, today.regionLoads.getValue("orta_bel_sol"), 0.0)
    }

    @Test
    fun pendingFallStatusIsRejectedWithoutRequest() = runBlocking {
        assertTrue((events.updateFall("f-1", FallStatus.PENDING) as AppResult.Err).error is AppError.Validation)
        assertEquals(0, server.requestCount)
    }

    private fun enqueue(code: Int, body: String) {
        server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build())
    }

    /**
     * Çıkış için backend taklidi: refresh rotasyonu yapar, logout gövdedeki token'ı
     * siler ve geçerli Bearer ister. Açık kalan refresh token'ları izler.
     */
    private class LogoutBackend(validRefresh: String) : Dispatcher() {
        val liveRefreshTokens: MutableSet<String> = Collections.synchronizedSet(mutableSetOf(validRefresh))
        private val validAccess = mutableSetOf<String>()
        private var counter = 0

        @Synchronized
        override fun dispatch(request: RecordedRequest): MockResponse {
            val body = request.body?.utf8().orEmpty()
            val sentRefresh = Regex(""""refreshToken"\s*:\s*"([^"]+)"""").find(body)?.groupValues?.get(1)
            return when (request.url.encodedPath) {
                "/api/v1/auth/refresh" -> {
                    if (sentRefresh == null || !liveRefreshTokens.remove(sentRefresh)) return json(401, "{}")
                    counter++
                    val access = "a-$counter"
                    val refresh = "r-$counter"
                    validAccess += access
                    liveRefreshTokens += refresh
                    json(200, """{"accessToken":"$access","refreshToken":"$refresh","user":{"id":"u-1","email":null,"isAnonymous":false}}""")
                }
                "/api/v1/auth/logout" -> {
                    val bearer = request.headers["Authorization"]?.removePrefix("Bearer ")
                    if (bearer !in validAccess) return json(401, "{}")
                    sentRefresh?.let { liveRefreshTokens.remove(it) }
                    MockResponse.Builder().code(204).build()
                }
                else -> json(404, "{}")
            }
        }

        private fun json(code: Int, body: String) =
            MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
    }

    private companion object {
        const val UA = "Kilya-Android/test"
        const val DEVICE_ID = "7f1c2a7e-3b7d-4a7e-9a55-0d1f9a1d2c3b"
        const val AUTH_JSON = """{"accessToken":"a1","refreshToken":"r1","user":{"id":"u-1","email":"ayse@example.com","isAnonymous":false}}"""
        const val USER_JSON = """
            {"id":"u-1","email":"ayse@example.com","isAnonymous":false,"displayName":null,
             "birthYear":null,"heightCm":168,"weightKg":null,"timezone":"Europe/Istanbul",
             "hasPassword":true,"hasGoogle":false,"createdAt":"2026-10-01T08:00:00.000Z"}
        """
    }
}
