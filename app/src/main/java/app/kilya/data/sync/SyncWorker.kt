package app.kilya.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.kilya.core.di.ApplicationScope
import app.kilya.data.fall.FallSync
import app.kilya.data.local.PostureStore
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import timber.log.Timber
import app.kilya.data.tracking.TrackingHealer

/**
 * Bekleyen dakikaları gönderen iş (İş 8.2). Yalnızca ağ varken çalışır.
 * 401/403'te başarılı biter: oturum ya da onay düzelene kadar denemek boşuna;
 * açılış zaten kullanıcıyı giriş ya da onay ekranına götürür (İş 4.4).
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val sync: PostureSync,
    private val falls: FallSync,
    private val watchdog: TrackingHealer,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // 15 dakikalık iş, izleme durmuşsa onu da geri getirir (MIUI servisi yeniden başlatmayabilir)
        watchdog.heal("eşitleme işi")
        val posture = sync.run()
        log("Duruş", posture)
        // Düşme olayları da aynı işte gider (İş 8.4); biri tekrar isterse iş tekrar denenir
        val fall = falls.run()
        log("Düşme", fall)
        return if (posture is SyncOutcome.Retry || fall is SyncOutcome.Retry) Result.retry() else Result.success()
    }

    private fun log(what: String, outcome: SyncOutcome) = when (outcome) {
        is SyncOutcome.Done ->
            Timber.d("%s senkronu: %d gönderildi, %d karantina, %d süresi doldu", what, outcome.sent, outcome.quarantined, outcome.expired)
        // 401/403: oturum ya da onay düzelene kadar denemek boşuna
        else -> Timber.i("%s senkronu: %s", what, outcome)
    }
}

/**
 * Senkron işlerini kurar: oturum açıkken 15 dakikada bir periyodik iş; açılışta
 * ve dakikalar biriktikçe tek seferlik iş. Çıkışta işler iptal edilir.
 */
@Singleton
class SyncScheduler @Inject constructor(
    // Tembel: WorkManager'ın kurulumu uygulama açılışında ana iş parçacığını tutmasın
    private val workManagerLazy: dagger.Lazy<WorkManager>,
    private val store: PostureStore,
    private val session: SessionManager,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val workManager: WorkManager get() = workManagerLazy.get()

    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Uygulama açılışında bir kez; oturuma göre işleri kurar ya da kaldırır. */
    fun start() {
        scope.launch {
            session.session.distinctUntilChangedBy { it is Session.SignedIn }.collect { s ->
                when (s) {
                    is Session.SignedIn -> {
                        schedulePeriodic()
                        syncNow()
                    }
                    Session.SignedOut -> cancelAll()
                    Session.Unknown -> Unit
                }
            }
        }
    }

    fun syncNow() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        // Zaten bekleyen tek seferlik iş varsa yenisi gerekmez
        workManager.enqueueUniqueWork(ONE_TIME, ExistingWorkPolicy.KEEP, request)
    }

    /** Dakika yazıldıktan sonra çağrılır; [THRESHOLD] dakika biriktiyse hemen gönderir. */
    suspend fun onMinuteSaved() {
        if (store.pendingCounts().values.sum() >= THRESHOLD) syncNow()
    }

    private fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun cancelAll() {
        workManager.cancelUniqueWork(PERIODIC)
        workManager.cancelUniqueWork(ONE_TIME)
    }

    companion object {
        const val PERIODIC = "posture-sync"
        const val ONE_TIME = "posture-sync-now"
        const val THRESHOLD = 60
        private const val BACKOFF_SECONDS = 30L
    }
}
