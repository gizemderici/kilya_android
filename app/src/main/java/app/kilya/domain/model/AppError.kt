package app.kilya.domain.model

import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Uygulamanın bildiği hata türleri. Backend durum kodları İş 2.4'te HTTP
 * katmanında bunlara çevrilir; arayüz yalnızca bu türleri görür.
 */
sealed interface AppError {
    /** 400: doğrulama hatası. Backend `message` alanı metin ya da dizi olabilir. */
    data class Validation(val messages: List<String>) : AppError

    /** 401: oturum geçersiz; token yenileme de başarısız olduysa çıkış yapılır. */
    data object Unauthorized : AppError

    /** 403: KVKK `HEALTH_DATA` onayı yok; kullanıcı onay ekranına yönlendirilir. */
    data object ConsentRequired : AppError

    /** 404 */
    data object NotFound : AppError

    /** 409: ör. e-posta zaten kayıtlı, cihaz başka hesapta. */
    data object Conflict : AppError

    /** 413: paket çok büyük; toplu gönderimde bölünerek yeniden denenir. */
    data object TooLarge : AppError

    /** 429: `Retry-After` başlığı varsa saniye cinsinden. */
    data class RateLimited(val retryAfterSeconds: Long?) : AppError

    /** 5xx */
    data class Server(val statusCode: Int) : AppError

    /** Bağlantı yok ya da zaman aşımı. */
    data object Network : AppError

    /** Beklenmeyen durum; ayrıntısı yalnızca debug logunda. */
    data class Unknown(val cause: Throwable? = null) : AppError

    /** Yalnızca 429, 5xx ve ağ hataları tekrar denenir (İş 2.5). */
    val isRetryable: Boolean
        get() = this is RateLimited || this is Server || this is Network
}

/** Başarı ya da [AppError]. Kotlin `Result` hata türünü taşımadığı için ayrı tutuldu. */
sealed interface AppResult<out T> {
    data class Ok<out T>(val value: T) : AppResult<T>
    data class Err(val error: AppError) : AppResult<Nothing>
}

inline fun <T, R> AppResult<T>.map(transform: (T) -> R): AppResult<R> = when (this) {
    is AppResult.Ok -> AppResult.Ok(transform(value))
    is AppResult.Err -> this
}

inline fun <T> AppResult<T>.onSuccess(action: (T) -> Unit): AppResult<T> {
    if (this is AppResult.Ok) action(value)
    return this
}

inline fun <T> AppResult<T>.onError(action: (AppError) -> Unit): AppResult<T> {
    if (this is AppResult.Err) action(error)
    return this
}

fun <T> AppResult<T>.getOrNull(): T? = (this as? AppResult.Ok)?.value

/**
 * [block]'u çalıştırır, istisnayı [AppError]'a çevirir. HTTP hataları İş 2.4'te
 * [mapError]'a eklenecek. Coroutine iptali yutulmaz, yukarı iletilir.
 */
suspend fun <T> appResultOf(
    mapError: (Throwable) -> AppError = ::defaultErrorOf,
    block: suspend () -> T,
): AppResult<T> = try {
    AppResult.Ok(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    AppResult.Err(mapError(e))
}

fun defaultErrorOf(t: Throwable): AppError = when (t) {
    is IOException -> AppError.Network
    else -> AppError.Unknown(t)
}
