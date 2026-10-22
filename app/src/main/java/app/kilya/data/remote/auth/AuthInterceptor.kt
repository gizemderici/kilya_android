package app.kilya.data.remote.auth

import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/**
 * Korumalı isteklere `Authorization: Bearer <access>` ekler.
 *
 * Herkese açık kimlik uç noktalarına **eklenmez**: örneğin yanlış parolayla
 * giriş de 401 döner; başlık eklenseydi [TokenAuthenticator] bunu süresi
 * dolmuş token sanıp boşuna yenileme denerdi. `upgrade` ve `logout` ise
 * oturum ister, onlara eklenir.
 */
class AuthInterceptor(private val tokenStore: TokenStore) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val token = tokenStore.accessToken
        if (token == null || request.header(AUTHORIZATION) != null || request.isPublicAuthEndpoint()) {
            return chain.proceed(request)
        }
        return chain.proceed(request.withBearer(token))
    }

    companion object {
        const val AUTHORIZATION = "Authorization"

        /** Backend'de `@Public()` olan kimlik uç noktaları. */
        private val PUBLIC_AUTH_PATHS = setOf(
            "register", "login", "google", "anonymous", "refresh", "forgot-password", "reset-password",
        )

        internal fun Request.isPublicAuthEndpoint(): Boolean {
            val segments = url.pathSegments
            val authIndex = segments.indexOf("auth")
            return authIndex >= 0 && segments.getOrNull(authIndex + 1) in PUBLIC_AUTH_PATHS
        }
    }
}

internal fun Request.withBearer(accessToken: String): Request =
    newBuilder().header(AuthInterceptor.AUTHORIZATION, "Bearer $accessToken").build()
