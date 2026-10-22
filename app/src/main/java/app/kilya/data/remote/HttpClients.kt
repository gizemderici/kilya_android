package app.kilya.data.remote

import app.kilya.api.endpoint.AuthApi
import app.kilya.api.infrastructure.Serializer
import app.kilya.data.remote.auth.ApiTokenRefresher
import app.kilya.data.remote.auth.AuthInterceptor
import app.kilya.data.remote.auth.SessionExpiredListener
import app.kilya.data.remote.auth.TokenAuthenticator
import app.kilya.data.remote.auth.TokenStore
import java.util.concurrent.TimeUnit
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import timber.log.Timber

/**
 * OkHttp ve Retrofit kurulumu. Hilt modülü (core/di/NetworkModule) ve testler
 * aynı fonksiyonları kullanır, böylece testte denenen yapı uygulamadakiyle aynıdır.
 */
object HttpClients {

    /**
     * Ortak temel: zaman aşımları, User-Agent ve (yalnızca debug'da) loglama.
     * Kimlik eklemez; token yenileme çağrısı doğrudan bunu kullanır.
     *
     * Loglama yalnızca istek satırı, durum kodu ve süre (BASIC): gövdeler token,
     * parola ve sağlık verisi içerir, loglanmaz (core/logging/Logging.kt).
     */
    fun base(userAgent: String, debugLogging: Boolean): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(userAgentInterceptor(userAgent))
            .apply {
                if (debugLogging) {
                    addInterceptor(
                        HttpLoggingInterceptor { Timber.tag("HTTP").d(it) }.apply {
                            level = HttpLoggingInterceptor.Level.BASIC
                            redactHeader(AuthInterceptor.AUTHORIZATION)
                        },
                    )
                }
            }
            .build()

    /** Uygulamanın tüm API çağrıları: [base] + Bearer ekleme + 401'de token yenileme. */
    fun authenticated(
        base: OkHttpClient,
        baseUrl: String,
        userAgent: String,
        tokenStore: TokenStore,
        sessionListener: SessionExpiredListener,
    ): OkHttpClient {
        // Yenileme çağrısı kendi Dispatcher'ını kullanır. Ortak Dispatcher'da aynı
        // sunucuya en fazla 5 istek çalışır; 401 alan istekler kilitte beklerken bu
        // yuvaları tutar ve sıraya giren yenileme hiç çalışamaz (kilitlenme).
        val refreshClient = base.newBuilder().dispatcher(Dispatcher()).build()
        val refresher = ApiTokenRefresher(retrofit(refreshClient, baseUrl).create(AuthApi::class.java), userAgent)
        return base.newBuilder()
            .addInterceptor(AuthInterceptor(tokenStore))
            .authenticator(TokenAuthenticator(tokenStore, refresher, sessionListener))
            .build()
    }

    fun retrofit(client: OkHttpClient, baseUrl: String): Retrofit =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(Serializer.kotlinxSerializationJson.asConverterFactory("application/json".toMediaType()))
            .build()

    /** Backend oturumu açan cihazı bu başlıktan kaydediyor; tüm isteklere eklenir. */
    private fun userAgentInterceptor(userAgent: String) = Interceptor { chain ->
        chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
    }
}
