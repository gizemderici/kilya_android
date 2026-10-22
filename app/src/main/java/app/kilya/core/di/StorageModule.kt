package app.kilya.core.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import app.kilya.data.remote.auth.EncryptedTokenStore
import app.kilya.data.remote.auth.TinkSecretCipher
import app.kilya.data.remote.auth.TokenStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

/** Oturum bilgisinin tutulduğu DataStore (şifreli refresh token). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SessionPrefs

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "kilya_session")

@Module
@InstallIn(SingletonComponent::class)
object StorageModule {

    @Provides
    @Singleton
    @SessionPrefs
    fun sessionDataStore(@ApplicationContext context: Context): DataStore<Preferences> = context.sessionDataStore

    @Provides
    @Singleton
    fun encryptedTokenStore(
        @SessionPrefs dataStore: DataStore<Preferences>,
        @ApplicationContext context: Context,
    ): EncryptedTokenStore = EncryptedTokenStore(dataStore, TinkSecretCipher(context))

    @Provides
    fun tokenStore(impl: EncryptedTokenStore): TokenStore = impl
}
