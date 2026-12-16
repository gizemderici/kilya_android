package app.kilya.core.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import app.kilya.data.alert.AlertPreferences
import app.kilya.data.alert.AlertSink
import app.kilya.data.fall.AndroidFallNotifier
import app.kilya.data.fall.DataStoreFallPreferences
import app.kilya.data.fall.FallNotifier
import app.kilya.data.fall.FallPreferences
import app.kilya.data.fall.FallStore
import app.kilya.data.fall.RoomFallStore
import app.kilya.data.alert.DataStoreAlertPreferences
import app.kilya.data.alert.PhoneAlertSink
import app.kilya.data.device.TrackingLauncher
import app.kilya.data.fuzzy.DataStoreThetaMaxStore
import app.kilya.data.fuzzy.FuzzySource
import app.kilya.data.fuzzy.ThetaMaxFuzzySource
import app.kilya.data.fuzzy.ThetaMaxStore
import app.kilya.data.fuzzy.loadFuzzyModel
import app.kilya.data.local.DataStoreTodayCache
import app.kilya.data.local.DeviceDao
import app.kilya.data.local.FallEventDao
import app.kilya.data.local.KilyaDatabase
import app.kilya.data.local.PostureStore
import app.kilya.data.local.RoomPostureStore
import app.kilya.data.local.TodayStore
import app.kilya.data.session.LocalDataCleaner
import app.kilya.data.session.RoomLocalDataCleaner
import app.kilya.data.sync.MissingDeviceHandler
import app.kilya.data.tracking.DataStoreTrackingPreference
import app.kilya.data.tracking.KilyaForegroundService
import app.kilya.data.tracking.TrackingPreference
import app.kilya.domain.fuzzy.FuzzyModel
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import timber.log.Timber
import app.kilya.data.tracking.TrackingHealer
import app.kilya.data.tracking.TrackingWatchdog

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

    @Binds
    abstract fun alertSink(impl: PhoneAlertSink): AlertSink

    @Binds
    abstract fun trackingHealer(impl: TrackingWatchdog): TrackingHealer

    @Binds
    abstract fun trackingPreference(impl: DataStoreTrackingPreference): TrackingPreference

    @Binds
    abstract fun alertPreferences(impl: DataStoreAlertPreferences): AlertPreferences

    @Binds
    abstract fun fallStore(impl: RoomFallStore): FallStore

    @Binds
    abstract fun fallPreferences(impl: DataStoreFallPreferences): FallPreferences

    @Binds
    abstract fun fallNotifier(impl: AndroidFallNotifier): FallNotifier

    @Binds
    abstract fun thetaMaxStore(impl: DataStoreThetaMaxStore): ThetaMaxStore

    @Binds
    abstract fun fuzzySource(impl: ThetaMaxFuzzySource): FuzzySource

    companion object {
        @Provides
        @Singleton
        fun database(@ApplicationContext context: Context): KilyaDatabase =
            Room.databaseBuilder(context, KilyaDatabase::class.java, KilyaDatabase.NAME).build()

        @Provides
        @Singleton
        fun workManager(@ApplicationContext context: Context): WorkManager = WorkManager.getInstance(context)

        /** Kas katılımı modeli (Ek C #40); parametreler `assets/fuzzy/`. */
        @Provides
        @Singleton
        fun fuzzyModel(@ApplicationContext context: Context): FuzzyModel = loadFuzzyModel(context)

        @Provides
        fun deviceDao(db: KilyaDatabase): DeviceDao = db.devices()

        @Provides
        fun fallEventDao(db: KilyaDatabase): FallEventDao = db.fallEvents()

        /** Ön plan servisi uygulama ön plandayken başlatılır (Android 12+ arka plandan izin vermez). */
        @Provides
        fun trackingLauncher(@ApplicationContext context: Context): TrackingLauncher =
            TrackingLauncher { KilyaForegroundService.start(context, it) }

        /** Yerel cihaz kaydı silinir; yeniden eşleştirme isteği cihaz ekranında (Aşama 6). */
        @Provides
        fun missingDeviceHandler(db: KilyaDatabase): MissingDeviceHandler = MissingDeviceHandler { deviceId ->
            Timber.w("Cihaz sunucuda yok: %s", deviceId)
            db.devices().delete(deviceId)
        }
    }
}
