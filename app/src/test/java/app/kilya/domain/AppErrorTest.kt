package app.kilya.domain

import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.appResultOf
import app.kilya.domain.model.getOrNull
import app.kilya.domain.model.map
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppErrorTest {

    @Test
    fun successIsWrapped() = runTest {
        assertEquals(AppResult.Ok(42), appResultOf { 42 })
    }

    @Test
    fun ioExceptionBecomesNetwork() = runTest {
        assertEquals(AppResult.Err(AppError.Network), appResultOf { throw IOException("bağlantı yok") })
        assertEquals(AppResult.Err(AppError.Network), appResultOf { throw SocketTimeoutException() })
    }

    @Test
    fun otherExceptionsBecomeUnknown() = runTest {
        val result = appResultOf { throw IllegalStateException() }
        assertTrue((result as AppResult.Err).error is AppError.Unknown)
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsNotSwallowed() = runTest {
        appResultOf<Unit> { throw CancellationException() }
    }

    @Test
    fun onlyRateLimitServerAndNetworkAreRetryable() {
        assertTrue(AppError.RateLimited(30).isRetryable)
        assertTrue(AppError.Server(503).isRetryable)
        assertTrue(AppError.Network.isRetryable)
        listOf(
            AppError.Validation(listOf("email geçersiz")),
            AppError.Unauthorized,
            AppError.ConsentRequired,
            AppError.NotFound,
            AppError.Conflict,
            AppError.TooLarge,
            AppError.Unknown(),
        ).forEach { assertFalse("$it tekrar denenmemeli", it.isRetryable) }
    }

    @Test
    fun mapAndGetOrNull() {
        assertEquals(4, AppResult.Ok(2).map { it * 2 }.getOrNull())
        assertNull(AppResult.Err(AppError.NotFound).map { "x" }.getOrNull())
    }
}
