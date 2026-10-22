package app.kilya.data.remote.auth

import app.kilya.api.endpoint.AuthApi
import app.kilya.api.model.RefreshDto
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import timber.log.Timber

/**
 * `POST /auth/refresh` çağrısı. Verilen [authApi] kimlik başlığı eklemeyen ve
 * authenticator'ı olmayan bir istemciyle kurulmalı; yoksa yenileme isteğinin
 * kendi 401'i yeniden yenilemeyi tetiklerdi.
 */
class ApiTokenRefresher(
    private val authApi: AuthApi,
    private val userAgent: String,
) : TokenRefresher {

    override suspend fun refresh(refreshToken: String): RefreshResult = try {
        val response = authApi.refresh(userAgent, RefreshDto(refreshToken))
        val body = response.body()
        when {
            response.isSuccessful && body != null -> RefreshResult.Success(TokenPair(body.accessToken, body.refreshToken))
            response.code() in REJECTED -> RefreshResult.Rejected
            else -> {
                Timber.w("Token yenileme geçici hata: HTTP %d", response.code())
                RefreshResult.TransientFailure
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Timber.w("Token yenileme ağ hatası: %s", e.javaClass.simpleName)
        RefreshResult.TransientFailure
    }

    private companion object {
        /** Refresh token geçersiz, iptal edilmiş ya da süresi dolmuş. */
        val REJECTED = setOf(400, 401, 403)
    }
}
