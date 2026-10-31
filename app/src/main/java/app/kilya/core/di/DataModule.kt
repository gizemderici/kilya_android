package app.kilya.core.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import app.kilya.data.local.DataStoreTodayCache
import app.kilya.data.local.KilyaDatabase
import app.kilya.data.local.PostureStore
import app.kilya.data.local.RoomPostureStore
import app.kilya.data.local.TodayStore
import app.kilya.data.session.LocalDataCleaner
import app.kilya.data.session.RoomLocalDataCleaner
import app.kilya.data.sync.MissingDeviceHandler
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import timber.log.Timber

/** Yerel veritabanı ve senkron (Aşama 8). */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {

    @Binds
    abstract fun postureStore(impl: RoomPostureStore): PostureStore

    @Binds
    abstract fun todayStore(impl: DataStoreTodayCache): TodayStore

    @Binds
    abstract fun localDataCleaner(impl: RoomLocalDataCleaner): LocalDataCleaner

    companion object {
        @Provides
        @Singleton
        fun database(@ApplicationContext context: Context): KilyaDatabase =
            Room.databaseBuilder(context, KilyaDatabase::class.java, KilyaDatabase.NAME).build()

        @Provides
        @Singleton
        fun workManager(@ApplicationContext context: Context): WorkManager = WorkManager.getInstance(context)

        /** Yerel cihaz kaydı silinir; yeniden eşleştirme isteği cihaz ekranında (Aşama 6). */
        @Provides
        fun missingDeviceHandler(db: KilyaDatabase): MissingDeviceHandler = MissingDeviceHandler { deviceId ->
            Timber.w("Cihaz sunucuda yok: %s", deviceId)
            db.devices().delete(deviceId)
        }
    }
}
