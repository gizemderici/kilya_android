package app.kilya.core.di

import app.kilya.data.ble.BleClient
import app.kilya.data.ble.fake.FakeBleDevice
import app.kilya.domain.model.AppClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Uygulama boyunca yaşayan kapsam (BLE akışı, arka plan işleri). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
object BleModule {

    @Provides
    @Singleton
    @ApplicationScope
    fun applicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Geçici: gerçek istemci (İş 5.3–5.4) ve dummy kart istemcisi yazılana kadar
     * yalnızca sahte cihaz var. Onlar gelince taramada görülen servis UUID'sine
     * göre seçim ve debug'da "Sahte cihaz kullan" anahtarı eklenecek (İş 5.9).
     */
    @Provides
    @Singleton
    fun bleClient(@ApplicationScope scope: CoroutineScope, clock: AppClock): BleClient = FakeBleDevice(scope, clock)
}
