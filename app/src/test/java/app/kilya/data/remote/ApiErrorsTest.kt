package app.kilya.data.remote

import app.kilya.api.endpoint.MeApi
import app.kilya.api.model.UserResponseDto
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import java.time.Instant
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

/** Her HTTP durumunun doğru [AppError]'a dönüştüğünü sahte sunucuyla denetler (İş 2.4). */
class ApiErrorsTest {

    @get:Rule val timeout: Timeout = Timeout.seconds(20)

    private val server = MockWebServer()
    private lateinit var meApi: MeApi

    @Before
    fun setUp() {
        server.start()
        val client = HttpClients.base("Kilya-Android/test", debugLogging = false)
        meApi = HttpClients.retrofit(client, server.url("/").toString()).create(MeApi::class.java)
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun success() {
        enqueue(200, USER_JSON)
        val result = call()
        assertEquals("u-1", (result as AppResult.Ok).value.id)
    }

    @Test
    fun validationWithMessageArray() {
        enqueue(400, """{"statusCode":400,"message":["Geçerli bir e-posta adresi girin","Parola en az 8 karakter olmalı"],"error":"Bad Request"}""")
        assertEquals(
            AppError.Validation(listOf("Geçerli bir e-posta adresi girin", "Parola en az 8 karakter olmalı")),
            error(),
        )
    }

    @Test
    fun validationWithSingleMessage() {
        enqueue(400, """{"statusCode":400,"message":"weeks 1-52 arasında olmalı","error":"Bad Request"}""")
        assertEquals(AppError.Validation(listOf("weeks 1-52 arasında olmalı")), error())
    }

    @Test
    fun simpleStatusCodes() {
        mapOf(
            401 to AppError.Unauthorized,
            403 to AppError.ConsentRequired,
            404 to AppError.NotFound,
            409 to AppError.Conflict,
        ).forEach { (code, expected) ->
            enqueue(code, """{"statusCode":$code,"message":"x","error":"y"}""")
            assertEquals("HTTP $code", expected, error())
        }
    }

    @Test
    fun payloadTooLargeWithNonJsonBody() {
        // Express'in boyut sınırı Nest biçiminde değil, HTML/metin dönebilir
        enqueue(413, "<html><body>PayloadTooLargeError: request entity too large</body></html>", "text/html")
        assertEquals(AppError.TooLarge, error())
    }

    @Test
    fun rateLimitedReadsRetryAfterSeconds() {
        server.enqueue(
            MockResponse.Builder().code(429).addHeader("Retry-After", "37")
                .addHeader("Content-Type", "application/json")
                .body("""{"statusCode":429,"message":"Çok fazla istek gönderildi","error":"Too Many Requests"}""")
                .build(),
        )
        assertEquals(AppError.RateLimited(37), error())
    }

    @Test
    fun rateLimitedWithoutHeader() {
        enqueue(429, """{"statusCode":429,"message":"x"}""")
        assertEquals(AppError.RateLimited(null), error())
    }

    @Test
    fun serverErrorsKeepStatusCode() {
        enqueue(503, """{"statusCode":503,"message":"Service Unavailable"}""")
        assertEquals(AppError.Server(503), error())
        enqueue(500, "")
        assertEquals(AppError.Server(500), error())
    }

    @Test
    fun unexpectedStatusIsUnknown() {
        enqueue(418, "")
        assertTrue(error() is AppError.Unknown)
    }

    @Test
    fun malformedSuccessBodyIsUnknownNotCrash() {
        enqueue(200, """{"beklenmeyen":true}""")
        assertTrue(error() is AppError.Unknown)
    }

    @Test
    fun noConnectionIsNetwork() {
        server.close()
        assertEquals(AppError.Network, error())
    }

    @Test
    fun noContentCall() = runBlocking {
        enqueue(204, "")
        assertEquals(AppResult.Ok(Unit), apiCallNoContent { meApi.deleteAccount() })
        enqueue(403, """{"statusCode":403,"message":"Onay gerekli"}""")
        assertEquals(AppResult.Err(AppError.ConsentRequired), apiCallNoContent { meApi.deleteAccount() })
    }

    @Test
    fun retryAfterParsing() {
        val now = Instant.parse("2026-10-22T12:00:00Z")
        assertEquals(30L, ApiErrors.retryAfterSeconds("30", now))
        assertEquals(0L, ApiErrors.retryAfterSeconds("-5", now))
        assertEquals(90L, ApiErrors.retryAfterSeconds("Thu, 22 Oct 2026 12:01:30 GMT", now))
        assertEquals(0L, ApiErrors.retryAfterSeconds("Thu, 22 Oct 2026 11:00:00 GMT", now))
        assertNull(ApiErrors.retryAfterSeconds("yakında", now))
        assertNull(ApiErrors.retryAfterSeconds(null, now))
    }

    @Test
    fun messagesOfToleratesOddBodies() {
        assertEquals(emptyList<String>(), ApiErrors.messagesOf(null))
        assertEquals(emptyList<String>(), ApiErrors.messagesOf("düz metin"))
        assertEquals(emptyList<String>(), ApiErrors.messagesOf("""["dizi","kök"]"""))
        assertEquals(emptyList<String>(), ApiErrors.messagesOf("""{"message":null}"""))
        assertEquals(listOf("a"), ApiErrors.messagesOf("""{"message":["a",""," "]}"""))
    }

    private fun call(): AppResult<UserResponseDto> = runBlocking { apiCall { meApi.getProfile() } }

    private fun error(): AppError = (call() as AppResult.Err).error

    private fun enqueue(code: Int, body: String, contentType: String = "application/json") {
        server.enqueue(MockResponse.Builder().code(code).addHeader("Content-Type", contentType).body(body).build())
    }

    private companion object {
        const val USER_JSON = """
            {"id":"u-1","email":"ayse@example.com","isAnonymous":false,"displayName":null,
             "birthYear":null,"heightCm":null,"weightKg":null,"timezone":"Europe/Istanbul",
             "hasPassword":true,"hasGoogle":false,"createdAt":"2026-10-01T08:00:00.000Z"}
        """
    }
}
