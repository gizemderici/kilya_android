package app.kilya.domain

import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.RetryPolicy
import app.kilya.domain.model.backoffDelay
import app.kilya.domain.model.retryWithBackoff
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sanal saatle (runTest): beklemeler gerçekte geçmez, `currentTime` ölçülür. */
@OptIn(ExperimentalCoroutinesApi::class)
class RetryTest {

    private val noJitter = RetryPolicy(jitter = 0.0)

    @Test
    fun delaysDoubleExponentially() {
        assertEquals(1.seconds, backoffDelay(0, noJitter))
        assertEquals(2.seconds, backoffDelay(1, noJitter))
        assertEquals(4.seconds, backoffDelay(2, noJitter))
        assertEquals(8.seconds, backoffDelay(3, noJitter))
    }

    @Test
    fun delayIsCappedAtMax() {
        assertEquals(30.seconds, backoffDelay(10, noJitter))
    }

    @Test
    fun jitterAddsUpToConfiguredShare() {
        val policy = RetryPolicy(jitter = 0.25)
        val samples = (0 until 500).map { backoffDelay(1, policy, Random(it)) }
        assertTrue(samples.all { it in 2.seconds..2500.milliseconds })
        assertTrue("Rastgele pay gerçekten değişmeli", samples.distinct().size > 10)
    }

    @Test
    fun serverErrorsAreRetriedWithGrowingWaits() = runTest {
        val startTimes = mutableListOf<Long>()
        val result = retryWithBackoff(noJitter) { attempt ->
            startTimes += currentTime
            if (attempt < 3) AppResult.Err(AppError.Server(503)) else AppResult.Ok("tamam")
        }
        assertEquals(AppResult.Ok("tamam"), result)
        // 0 → 1 sn → 2 sn → 4 sn sonra
        assertEquals(listOf(0L, 1_000L, 3_000L, 7_000L), startTimes)
    }

    @Test
    fun networkErrorIsRetried() = runTest {
        var calls = 0
        val result = retryWithBackoff(noJitter) { calls++; if (calls == 1) AppResult.Err(AppError.Network) else AppResult.Ok(1) }
        assertEquals(AppResult.Ok(1), result)
        assertEquals(2, calls)
    }

    @Test
    fun clientErrorsAreNeverRetried() = runTest {
        listOf(
            AppError.Validation(listOf("x")),
            AppError.Unauthorized,
            AppError.ConsentRequired,
            AppError.NotFound,
            AppError.Conflict,
            AppError.TooLarge,
        ).forEach { error ->
            var calls = 0
            val result = retryWithBackoff<Unit>(noJitter) { calls++; AppResult.Err(error) }
            assertEquals("$error", 1, calls)
            assertEquals(AppResult.Err(error), result)
            assertEquals("$error için beklenmemeli", 0L, currentTime)
        }
    }

    @Test
    fun givesUpAfterMaxAttemptsAndReturnsLastError() = runTest {
        var calls = 0
        val result = retryWithBackoff<Unit>(noJitter.copy(maxAttempts = 3)) { calls++; AppResult.Err(AppError.Server(500 + calls)) }
        assertEquals(3, calls)
        assertEquals(AppResult.Err(AppError.Server(503)), result)
    }

    @Test
    fun rateLimitHonoursRetryAfter() = runTest {
        val startTimes = mutableListOf<Long>()
        retryWithBackoff(noJitter) { attempt ->
            startTimes += currentTime
            if (attempt == 0) AppResult.Err(AppError.RateLimited(37)) else AppResult.Ok(Unit)
        }
        // Hesaplanan bekleme 1 sn olsa da sunucunun istediği 37 sn beklenir
        assertEquals(listOf(0L, 37_000L), startTimes)
    }

    @Test
    fun rateLimitWithoutHeaderUsesBackoff() = runTest {
        val startTimes = mutableListOf<Long>()
        retryWithBackoff(noJitter) { attempt ->
            startTimes += currentTime
            if (attempt == 0) AppResult.Err(AppError.RateLimited(null)) else AppResult.Ok(Unit)
        }
        assertEquals(listOf(0L, 1_000L), startTimes)
    }

    @Test
    fun tooLongRetryAfterReturnsImmediately() = runTest {
        var calls = 0
        val result = retryWithBackoff<Unit>(noJitter) { calls++; AppResult.Err(AppError.RateLimited(600)) }
        assertEquals(1, calls)
        assertEquals(0L, currentTime)
        assertEquals(AppResult.Err(AppError.RateLimited(600)), result)
    }
}
