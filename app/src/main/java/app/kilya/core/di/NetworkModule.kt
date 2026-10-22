package app.kilya.core.di

import android.os.Build
import app.kilya.BuildConfig
import app.kilya.api.endpoint.AuthApi
import app.kilya.api.endpoint.DevicesApi
import app.kilya.api.endpoint.EventsApi
import app.kilya.api.endpoint.MeApi
import app.kilya.api.endpoint.PostureApi
import app.kilya.api.endpoint.RecommendationsApi
import app.kilya.api.endpoint.StatsApi
import app.kilya.data.remote.HttpClients
import app.kilya.data.remote.auth.InMemoryTokenStore
import app.kilya.data.remote.auth.SessionEvents
import app.kilya.data.remote.auth.TokenStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton
import okhttp3.OkHttpClient
import retrofit2.Retrofit

/** Backend'e giden User-Agent; oturumların hangi cihazdan açıldığı sunucuda bununla görünür. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApiUserAgent

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @ApiUserAgent
    fun userAgent(): String = "Kilya-Android/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE})"

    @Provides
    @Singleton
    fun okHttpClient(
        @ApiUserAgent userAgent: String,
        tokenStore: TokenStore,
        sessionEvents: SessionEvents,
    ): OkHttpClient = HttpClients.authenticated(
        base = HttpClients.base(userAgent, debugLogging = BuildConfig.DEBUG),
        baseUrl = BuildConfig.BASE_URL,
        userAgent = userAgent,
        tokenStore = tokenStore,
        sessionListener = sessionEvents,
    )

    @Provides
    @Singleton
    fun retrofit(client: OkHttpClient): Retrofit = HttpClients.retrofit(client, BuildConfig.BASE_URL)

    @Provides fun authApi(retrofit: Retrofit): AuthApi = retrofit.create(AuthApi::class.java)
    @Provides fun meApi(retrofit: Retrofit): MeApi = retrofit.create(MeApi::class.java)
    @Provides fun devicesApi(retrofit: Retrofit): DevicesApi = retrofit.create(DevicesApi::class.java)
    @Provides fun postureApi(retrofit: Retrofit): PostureApi = retrofit.create(PostureApi::class.java)
    @Provides fun statsApi(retrofit: Retrofit): StatsApi = retrofit.create(StatsApi::class.java)
    @Provides fun eventsApi(retrofit: Retrofit): EventsApi = retrofit.create(EventsApi::class.java)
    @Provides fun recommendationsApi(retrofit: Retrofit): RecommendationsApi =
        retrofit.create(RecommendationsApi::class.java)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class TokenModule {
    // Geçici: İş 2.3'te şifreli depoyla değişecek
    @Binds
    abstract fun tokenStore(impl: InMemoryTokenStore): TokenStore
}
