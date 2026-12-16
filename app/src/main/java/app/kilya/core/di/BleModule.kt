package app.kilya.core.di

import android.content.Context
import app.kilya.BuildConfig
import app.kilya.data.ble.AndroidBleClient
import app.kilya.data.ble.AndroidBluetoothPower
import app.kilya.data.ble.BluetoothPower
import app.kilya.data.ble.BleClient
import app.kilya.data.ble.RoutingBleClient
import app.kilya.data.ble.fake.FakeBleDevice
import app.kilya.domain.model.AppClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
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

    @Provides
    @Singleton
    fun bluetoothPower(impl: AndroidBluetoothPower): BluetoothPower = impl

    /**
     * Gerçek kart (protokol v1) ve sahte cihaz; bağlanılan adrese göre seçilir.
     * Sahte cihaz taramada yalnızca debug sürümünde görünür (İş 5.9).
     */
    @Provides
    @Singleton
    fun bleClient(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
        clock: AppClock,
    ): BleClient = RoutingBleClient(
        real = AndroidBleClient(context, scope, clock),
        fake = FakeBleDevice(scope, clock),
        includeFake = BuildConfig.DEBUG,
        scope = scope,
    )
}
