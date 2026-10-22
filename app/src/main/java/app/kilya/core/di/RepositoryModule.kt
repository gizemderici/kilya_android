package app.kilya.core.di

import app.kilya.data.repository.ApiAuthRepository
import app.kilya.data.repository.ApiDeviceRepository
import app.kilya.data.repository.ApiEventsRepository
import app.kilya.data.repository.ApiPostureRepository
import app.kilya.data.repository.ApiStatsRepository
import app.kilya.data.repository.ApiUserRepository
import app.kilya.domain.model.RetryPolicy
import app.kilya.domain.repository.AuthRepository
import app.kilya.domain.repository.DeviceRepository
import app.kilya.domain.repository.EventsRepository
import app.kilya.domain.repository.PostureRepository
import app.kilya.domain.repository.StatsRepository
import app.kilya.domain.repository.UserRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds abstract fun auth(impl: ApiAuthRepository): AuthRepository
    @Binds abstract fun user(impl: ApiUserRepository): UserRepository
    @Binds abstract fun device(impl: ApiDeviceRepository): DeviceRepository
    @Binds abstract fun posture(impl: ApiPostureRepository): PostureRepository
    @Binds abstract fun stats(impl: ApiStatsRepository): StatsRepository
    @Binds abstract fun events(impl: ApiEventsRepository): EventsRepository

    companion object {
        /** Depoların varsayılan tekrar deneme ayarı (İş 2.5). */
        @Provides
        fun retryPolicy(): RetryPolicy = RetryPolicy()
    }
}
