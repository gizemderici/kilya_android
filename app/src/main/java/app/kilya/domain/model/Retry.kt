package app.kilya.domain.model

import kotlin.math.pow
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * Tekrar deneme ayarları (MOBIL-SOZLESME §6).
 *
 * @param maxAttempts ilk deneme dahil toplam deneme sayısı
 * @param jitter beklemeye eklenecek en fazla rastgele pay (0.25 = %0–25 arası)
 * @param maxRetryAfter 429'daki `Retry-After` bundan uzunsa beklenmez, hata
 *   hemen döner; uzun bekleme ekranı kilitlemesin, arka plan işi sonra denesin
 */
data class RetryPolicy(
    val maxAttempts: Int = 4,
    val initialDelay: Duration = 1.seconds,
    val maxDelay: Duration = 30.seconds,
    val factor: Double = 2.0,
    val jitter: Double = 0.25,
    val maxRetryAfter: Duration = 60.seconds,
) {
    init {
        require(maxAttempts >= 1) { "maxAttempts en az 1 olmalı" }
        require(jitter >= 0.0) { "jitter negatif olamaz" }
    }
}

/**
 * [retryIndex]. tekrardan önceki bekleme (0 = ilk tekrar): 1 sn, 2 sn, 4 sn …
 * [RetryPolicy.maxDelay] ile sınırlanır, üstüne %0–jitter rastgele pay eklenir.
 * Rastgele pay, aynı anda düşen istemcilerin sunucuya aynı anda dönmesini önler.
 */
fun backoffDelay(retryIndex: Int, policy: RetryPolicy = RetryPolicy(), random: Random = Random.Default): Duration {
    val base = (policy.initialDelay.inWholeMilliseconds * policy.factor.pow(retryIndex))
        .coerceAtMost(policy.maxDelay.inWholeMilliseconds.toDouble())
    val withJitter = base * (1 + random.nextDouble() * policy.jitter)
    return withJitter.toLong().milliseconds
}

/**
 * [block]'u [AppError.isRetryable] hatalarda (429, 5xx, ağ) üstel beklemeyle
 * tekrarlar. 400/401/403/404/409/413 **asla** tekrarlanmaz. 429'da `Retry-After`
 * varsa ona uyulur (hesaplanan beklemeden kısa olsa bile en az o kadar).
 *
 * Son denemenin sonucu döner. Coroutine iptali beklemeyi de keser.
 */
suspend fun <T> retryWithBackoff(
    policy: RetryPolicy = RetryPolicy(),
    random: Random = Random.Default,
    block: suspend (attempt: Int) -> AppResult<T>,
): AppResult<T> {
    var attempt = 0
    while (true) {
        val result = block(attempt)
        val error = (result as? AppResult.Err)?.error ?: return result
        if (!error.isRetryable || attempt + 1 >= policy.maxAttempts) return result

        val wait = when (error) {
            is AppError.RateLimited -> {
                val retryAfter = error.retryAfterSeconds?.seconds
                if (retryAfter != null && retryAfter > policy.maxRetryAfter) return result
                maxOf(retryAfter ?: Duration.ZERO, backoffDelay(attempt, policy, random))
            }
            else -> backoffDelay(attempt, policy, random)
        }
        delay(wait)
        attempt++
    }
}
