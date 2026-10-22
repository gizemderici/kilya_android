package app.kilya.api

import app.kilya.api.endpoint.AuthApi
import app.kilya.api.endpoint.PostureApi
import app.kilya.api.endpoint.StatsApi
import app.kilya.api.infrastructure.Serializer
import app.kilya.api.model.PostureBatchDto
import app.kilya.api.model.PostureMinuteDto
import app.kilya.api.model.RegisterDto
import java.util.UUID
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.MediaType.Companion.toMediaType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * Üretilen istemcinin backend sözleşmesiyle uyumunu sahte sunucuyla denetler:
 * istek adresi (sunucu kökü + /api/v1/...), gövde alanları ve yanıt çözümü.
 * Yanıt örnekleri backend'in gerçek yanıt biçiminden alındı.
 */
class ApiContractTest {

    private val server = MockWebServer()
    private lateinit var retrofit: Retrofit

    @Before
    fun setUp() {
        server.start()
        retrofit = Retrofit.Builder()
            // Uygulamadaki BuildConfig.BASE_URL gibi: sunucu kökü
            .baseUrl(server.url("/"))
            .addConverterFactory(Serializer.kotlinxSerializationJson.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun registerHitsVersionedPathAndParsesTokens() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(201)
                .addHeader("Content-Type", "application/json")
                .body(
                    """
                    {"accessToken":"a.b.c","refreshToken":"r-1",
                     "user":{"id":"u-1","email":"ayse@example.com","isAnonymous":false},
                     "gelecekteEklenecekAlan":true}
                    """.trimIndent(),
                )
                .build(),
        )

        val response = retrofit.create(AuthApi::class.java)
            .register("Kilya-Android/test", RegisterDto(email = "ayse@example.com", password = "parola123"))

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/auth/register", request.url.encodedPath)
        assertEquals("Kilya-Android/test", request.headers["User-Agent"])

        assertEquals(201, response.code())
        val body = response.body()!!
        assertEquals("a.b.c", body.accessToken)
        assertEquals("r-1", body.refreshToken)
        assertEquals(false, body.user.isAnonymous)
    }

    @Test
    fun batchBodyMatchesServerContract() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(201)
                .addHeader("Content-Type", "application/json")
                .body("""{"received":1,"inserted":1,"duplicates":0}""")
                .build(),
        )
        val deviceId = UUID.fromString("7f1c2a7e-3b7d-4a7e-9a55-0d1f9a1d2c3b")

        retrofit.create(PostureApi::class.java).saveBatch(
            PostureBatchDto(
                deviceId = deviceId,
                minutes = listOf(
                    PostureMinuteDto(
                        minuteStart = "2026-10-22T09:15:00.000Z",
                        goodSeconds = 42.0,
                        badSeconds = 18.0,
                        avgPitch = 12.34,
                        avgRoll = -3.5,
                        score = 70.0,
                        regionLoads = mapOf("es_lumb_R" to 0.62),
                    ),
                ),
            ),
        )

        val request = server.takeRequest()
        assertEquals("/api/v1/posture/batch", request.url.encodedPath)
        val json = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals(deviceId.toString(), json["deviceId"]!!.jsonPrimitive.content)
        val minute = json["minutes"]!!.jsonArray.single().jsonObject
        assertEquals("2026-10-22T09:15:00.000Z", minute["minuteStart"]!!.jsonPrimitive.content)
        // Sunucu tam sayı bekliyor; 42.0 JSON'da 42.0 olarak gider, JS'de 42'ye eşittir
        assertEquals(42.0, minute["goodSeconds"]!!.jsonPrimitive.content.toDouble(), 0.0)
        assertEquals(0.62, minute["regionLoads"]!!.jsonObject["es_lumb_R"]!!.jsonPrimitive.content.toDouble(), 0.0)
    }

    @Test
    fun todayStatsWithoutDataParsesNulls() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Type", "application/json")
                .body(
                    """
                    {"date":"2026-10-22","score":null,"wearMinutes":0,"goodRatio":null,
                     "vibrationCount":0,"goalProgress":null,"regionLoads":{}}
                    """.trimIndent(),
                )
                .build(),
        )

        val stats = retrofit.create(StatsApi::class.java).getTodayStats().body()!!

        assertEquals("/api/v1/stats/today", server.takeRequest().url.encodedPath)
        assertNull(stats.score)
        assertNull(stats.goalProgress)
        assertTrue(stats.regionLoads.isEmpty())
    }

    @Test
    fun weeklyDefaultsToEightWeeks() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Type", "application/json")
                .body("""{"weeks":[]}""")
                .build(),
        )

        retrofit.create(StatsApi::class.java).getWeekly()

        assertEquals("8", server.takeRequest().url.queryParameter("weeks"))
    }
}
