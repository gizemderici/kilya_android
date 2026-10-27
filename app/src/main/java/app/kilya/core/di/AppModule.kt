package app.kilya.core.di

import app.kilya.core.SystemAppClock
import app.kilya.data.session.ServerOnboardingStatusSource
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.OnboardingStatusSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {

    @Binds
    abstract fun onboardingStatusSource(impl: ServerOnboardingStatusSource): OnboardingStatusSource

    @Binds
    abstract fun appClock(impl: SystemAppClock): AppClock
}
