package app.kilya.data.remote

import app.kilya.api.endpoint.AuthApi
import app.kilya.api.endpoint.MeApi
import app.kilya.api.model.LoginDto
import app.kilya.data.remote.auth.InMemoryTokenStore
import app.kilya.data.remote.auth.SessionExpiredListener
import app.kilya.data.remote.auth.TokenPair
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

/**
 * Token yenileme davranışı, backend gibi davranan sahte sunucuyla:
 * süresi dolmuş access token → 401; refresh token tek kullanımlık; iptal
 * edilmiş refresh token tekrar gelirse "çalıntı" sayılıp tüm oturumlar kapanır.
 */
class TokenRefreshTest {

    // Kilitlenme olursa test süresiz beklemesin, hata versin
    @get:Rule val timeout: Timeout = Timeout.seconds(20)

    private val server = MockWebServer()
    private val tokenStore = InMemoryTokenStore()
    private val sessionExpiredCount = AtomicInteger()
    private val listener = SessionExpiredListener { sessionExpiredCount.incrementAndGet() }

    private lateinit var meApi: MeApi
    private lateinit var authApi: AuthApi

    @Before
    fun setUp() {
        server.start()
        val baseUrl = server.url("/").toString()
        val client = HttpClients.authenticated(
            base = HttpClients.base(USER_AGENT, debugLogging = false),
            baseUrl = baseUrl,
            userAgent = USER_AGENT,
            tokenStore = tokenStore,
            sessionListener = listener,
        )
        val retrofit = HttpClients.retrofit(client, baseUrl)
        meApi = retrofit.create(MeApi::class.java)
        authApi = retrofit.create(AuthApi::class.java)
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun protectedRequestCarriesBearerAndUserAgent() = runBlocking {
        val backend = FakeBackend(validAccess = "a1", validRefresh = "r1")
        server.dispatcher = backend
        tokenStore.save(TokenPair("a1", "r1"))

        val response = meApi.getProfile()

        assertEquals(200, response.code())
        val request = server.takeRequest()
        assertEquals("Bearer a1", request.headers["Authorization"])
        assertEquals(USER_AGENT, request.headers["User-Agent"])
        assertEquals(0, backend.refreshCalls.get())
    }

    @Test
    fun expiredAccessTokenIsRefreshedOnceAndRequestRetried() = runBlocking {
        val backend = FakeBackend(validAccess = "a2", validRefresh = "r1")
        server.dispatcher = backend
        tokenStore.save(TokenPair("a1-suresi-dolmus", "r1"))

        val response = meApi.getProfile()

        assertEquals(200, response.code())
        assertEquals(1, backend.refreshCalls.get())
        // Yeni çift kaydedildi; eski refresh token artık kullanılmıyor
        assertEquals("a-yeni-1", tokenStore.accessToken)
        assertEquals("r-yeni-1", tokenStore.refreshToken)
        assertEquals(0, sessionExpiredCount.get())
    }

    @Test
    fun afterAppRestartFirstRequestRefreshesWithStoredToken() = runBlocking {
        // Yeniden açılışta access token yok, yalnızca diskteki refresh token var
        val backend = FakeBackend(validAccess = "a2", validRefresh = "r1")
        server.dispatcher = backend
        tokenStore.save(TokenPair("a1", "r1"))
        tokenStore.simulateRestart()

        val response = meApi.getProfile()

        assertEquals(200, response.code())
        assertEquals(1, backend.refreshCalls.get())
        assertEquals("r-yeni-1", tokenStore.refreshToken)
        assertEquals(0, sessionExpiredCount.get())
    }

    @Test
    fun refreshRequestHasNoAuthorizationHeader() = runBlocking {
        val backend = FakeBackend(validAccess = "a2", validRefresh = "r1")
        server.dispatcher = backend
        tokenStore.save(TokenPair("a1-suresi-dolmus", "r1"))

        meApi.getProfile()

        assertNull(backend.refreshAuthorizationHeaders.single())
    }

    @Test
    fun concurrentRequestsTriggerASingleRefresh() = runBlocking {
        val backend = FakeBackend(validAccess = "a2", validRefresh = "r1")
        server.dispatcher = backend
        tokenStore.save(TokenPair("a1-suresi-dolmus", "r1"))

        val codes = (1..8).map { async(Dispatchers.IO) { meApi.getProfile().code() } }.awaitAll()

        assertTrue("Tüm istekler başarılı olmalı: $codes", codes.all { it == 200 })
        assertEquals("Refresh tam bir kez çağrılmalı", 1, backend.refreshCalls.get())
        assertFalse("Aynı refresh token iki kez gönderilmemeli", backend.allSessionsRevoked)
        assertEquals(0, sessionExpiredCount.get())
    }

    @Test
    fun rejectedRefreshClearsTokensAndExpiresSession() = runBlocking {
        val backend = FakeBackend(validAccess = "a2", validRefresh = "baska-token")
        server.dispatcher = backend
        tokenStore.save(TokenPair("a1-suresi-dolmus", "r-iptal"))

        val response = meApi.getProfile()

        assertEquals(401, response.code())
        assertNull(tokenStore.accessToken)
        assertNull(tokenStore.refreshToken)
        assertEquals(1, sessionExpiredCount.get())
    }

    @Test
    fun transientRefreshFailureKeepsSession() = runBlocking {
        val backend = FakeBackend(validAccess = "a2", validRefresh = "r1", refreshStatus = 503)
        server.dispatcher = backend
        tokenStore.save(TokenPair("a1-suresi-dolmus", "r1"))

        val response = meApi.getProfile()

        assertEquals(401, response.code())
        assertEquals("r1", tokenStore.refreshToken)
        assertEquals(0, sessionExpiredCount.get())
    }

    @Test
    fun wrongPasswordOnLoginDoesNotTriggerRefresh() = runBlocking {
        val backend = FakeBackend(validAccess = "a2", validRefresh = "r1")
        server.dispatcher = backend
        // Oturum açıkken bile giriş isteğine Bearer eklenmez
        tokenStore.save(TokenPair("a1-suresi-dolmus", "r1"))

        val response = authApi.login(USER_AGENT, LoginDto(email = "ayse@example.com", password = "yanlis"))

        assertEquals(401, response.code())
        assertNull(server.takeRequest().headers["Authorization"])
        assertEquals(0, backend.refreshCalls.get())
        assertEquals("r1", tokenStore.refreshToken)
    }

    @Test
    fun stillUnauthorizedAfterRefreshGivesUp() = runBlocking {
        // Sunucu yeni token'ı da kabul etmiyor (ör. kullanıcı silinmiş): sonsuz döngü olmamalı
        val backend = FakeBackend(validAccess = "hicbiri", validRefresh = "r1", acceptRefreshedTokens = false)
        server.dispatcher = backend
        tokenStore.save(TokenPair("a1", "r1"))

        val response = meApi.getProfile()

        assertEquals(401, response.code())
        assertEquals(1, backend.refreshCalls.get())
    }

    /**
     * Backend'in kimlik davranışının küçük bir taklidi. Her refresh yeni çift
     * verir ve eski refresh token'ı iptal eder; iptal edilmiş token tekrar
     * gelirse tüm oturumlar kapanır (çalıntı tespiti).
     */
    private class FakeBackend(
        validAccess: String,
        validRefresh: String,
        private val refreshStatus: Int = 200,
        private val acceptRefreshedTokens: Boolean = true,
    ) : Dispatcher() {
        val refreshCalls = AtomicInteger()
        val refreshAuthorizationHeaders = mutableListOf<String?>()
        @Volatile var allSessionsRevoked = false

        private val validAccessTokens = mutableSetOf(validAccess)
        private var currentRefresh: String? = validRefresh
        private val revokedRefresh = mutableSetOf<String>()

        @Synchronized
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.url.encodedPath
            return when {
                path == "/api/v1/auth/refresh" -> refresh(request)
                path == "/api/v1/auth/login" -> json(401, """{"statusCode":401,"message":"E-posta veya parola hatalı"}""")
                path == "/api/v1/me" -> {
                    val token = request.headers["Authorization"]?.removePrefix("Bearer ")
                    if (!allSessionsRevoked && token in validAccessTokens) json(200, USER_JSON) else json(401, UNAUTHORIZED)
                }
                else -> json(404, """{"statusCode":404,"message":"Not Found"}""")
            }
        }

        private fun refresh(request: RecordedRequest): MockResponse {
            refreshCalls.incrementAndGet()
            refreshAuthorizationHeaders += request.headers["Authorization"]
            if (refreshStatus != 200) return json(refreshStatus, """{"statusCode":$refreshStatus,"message":"x"}""")

            val sent = Regex(""""refreshToken"\s*:\s*"([^"]+)"""").find(request.body!!.utf8())!!.groupValues[1]
            if (sent in revokedRefresh) {
                allSessionsRevoked = true
                return json(401, UNAUTHORIZED)
            }
            if (sent != currentRefresh) return json(401, UNAUTHORIZED)

            revokedRefresh += sent
            val n = refreshCalls.get()
            val newAccess = "a-yeni-$n"
            currentRefresh = "r-yeni-$n"
            if (acceptRefreshedTokens) validAccessTokens += newAccess
            return json(
                200,
                """{"accessToken":"$newAccess","refreshToken":"$currentRefresh",
                   "user":{"id":"u-1","email":"ayse@example.com","isAnonymous":false}}""",
            )
        }

        private fun json(code: Int, body: String) = MockResponse.Builder()
            .code(code)
            .addHeader("Content-Type", "application/json")
            .body(body)
            .build()
    }

    private companion object {
        const val USER_AGENT = "Kilya-Android/test"
        const val UNAUTHORIZED = """{"statusCode":401,"message":"Unauthorized"}"""
        const val USER_JSON = """
            {"id":"u-1","email":"ayse@example.com","isAnonymous":false,"displayName":null,
             "birthYear":null,"heightCm":null,"weightKg":null,"timezone":"Europe/Istanbul",
             "hasPassword":true,"hasGoogle":false,"createdAt":"2026-10-01T08:00:00.000Z"}
        """
    }
}
