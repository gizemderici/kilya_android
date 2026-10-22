package app.kilya.data.remote

import app.kilya.api.infrastructure.Serializer
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.appResultOf
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import retrofit2.Response

/**
 * Backend hata yanıtlarını [AppError]'a çevirir (MOBIL-SOZLESME §6).
 *
 * Backend biçimi: `{ "statusCode": 400, "message": ..., "error": "Bad Request" }`.
 * `message` doğrulama hatalarında **dizi**, diğerlerinde metin. Gövde JSON
 * olmayabilir (ör. Express'in 413 yanıtı); bu durumda mesajsız eşlenir.
 */
object ApiErrors {

    fun fromResponse(
        statusCode: Int,
        errorBody: String?,
        retryAfterHeader: String?,
        now: Instant = Instant.now(),
        json: Json = Serializer.kotlinxSerializationJson,
    ): AppError = when (statusCode) {
        400, 422 -> AppError.Validation(messagesOf(errorBody, json))
        401 -> AppError.Unauthorized
        403 -> AppError.ConsentRequired
        404 -> AppError.NotFound
        409 -> AppError.Conflict
        413 -> AppError.TooLarge
        429 -> AppError.RateLimited(retryAfterSeconds(retryAfterHeader, now))
        in 500..599 -> AppError.Server(statusCode)
        else -> AppError.Unknown(IllegalStateException("Beklenmeyen HTTP $statusCode"))
    }

    /** `message` alanı metin ya da metin dizisi; ikisini de liste olarak döndürür. */
    fun messagesOf(errorBody: String?, json: Json = Serializer.kotlinxSerializationJson): List<String> {
        if (errorBody.isNullOrBlank()) return emptyList()
        val root = runCatching { json.parseToJsonElement(errorBody) }.getOrNull() as? JsonObject
            ?: return emptyList()
        return when (val message = root["message"]) {
            is JsonPrimitive -> listOfNotNull(message.contentOrNull?.takeIf { it.isNotBlank() })
            is JsonArray -> message.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
            else -> emptyList()
        }
    }

    /** `Retry-After`: saniye (backend böyle gönderiyor) ya da HTTP tarihi. Geçmiş tarih → 0. */
    fun retryAfterSeconds(header: String?, now: Instant = Instant.now()): Long? {
        val value = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        value.toLongOrNull()?.let { return it.coerceAtLeast(0) }
        return runCatching {
            val at = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
            Duration.between(now, at).seconds.coerceAtLeast(0)
        }.getOrNull()
    }
}

/**
 * Üretilen API çağrısını çalıştırır: 2xx gövdesi [AppResult.Ok], diğer her şey
 * [AppError]. Ağ hatası [AppError.Network] olur; coroutine iptali yutulmaz.
 *
 * ```
 * val profile: AppResult<UserResponseDto> = apiCall { meApi.getProfile() }
 * ```
 */
suspend fun <T : Any> apiCall(block: suspend () -> Response<T>): AppResult<T> =
    when (val result = appResultOf { block() }) {
        is AppResult.Err -> result
        is AppResult.Ok -> {
            val response = result.value
            val body = response.body()
            when {
                !response.isSuccessful -> AppResult.Err(response.toAppError())
                body != null -> AppResult.Ok(body)
                else -> AppResult.Err(AppError.Unknown(IllegalStateException("Boş yanıt gövdesi: HTTP ${response.code()}")))
            }
        }
    }

/** Gövdesiz yanıt beklenen çağrılar (204: logout, forgot-password, DELETE …). */
suspend fun apiCallNoContent(block: suspend () -> Response<Unit>): AppResult<Unit> =
    when (val result = appResultOf { block() }) {
        is AppResult.Err -> result
        is AppResult.Ok -> {
            val response = result.value
            if (response.isSuccessful) AppResult.Ok(Unit) else AppResult.Err(response.toAppError())
        }
    }

internal fun Response<*>.toAppError(): AppError = ApiErrors.fromResponse(
    statusCode = code(),
    errorBody = runCatching { errorBody()?.string() }.getOrNull(),
    retryAfterHeader = headers()["Retry-After"],
)
