package app.kilya.data.fall

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import app.kilya.data.local.FallEventDao
import app.kilya.data.local.FallEventEntity
import app.kilya.data.local.prefsDataStore
import app.kilya.data.sync.SyncOutcome
import app.kilya.data.sync.SyncScheduler
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.FallStatus
import app.kilya.domain.model.MinuteStartRules
import app.kilya.domain.repository.EventsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/** Telefonda kayıtlı düşme olayı (İş 8.4). [synced]: sunucu yereldeki durumu biliyor. */
data class LocalFall(
    val clientEventId: String,
    val deviceId: String,
    val occurredAt: Instant,
    val confidence: Double,
    val status: FallStatus,
    val serverId: String?,
    val synced: Boolean,
)

interface FallStore {
    suspend fun insert(event: LocalFall)
    suspend fun unsynced(): List<LocalFall>
    fun observeUnanswered(since: Instant): Flow<List<LocalFall>>
    suspend fun setServerId(id: String, serverId: String)
    suspend fun answer(id: String, status: FallStatus)
    suspend fun markSynced(id: String, status: FallStatus)
    suspend fun abandon(id: String)
    suspend fun deleteSyncedBefore(cutoff: Instant)
}

class RoomFallStore @Inject constructor(private val dao: FallEventDao) : FallStore {
    override suspend fun insert(event: LocalFall) = dao.insert(event.toEntity())
    override suspend fun unsynced() = dao.unsynced().map { it.toLocal() }
    override fun observeUnanswered(since: Instant) = dao.observeUnanswered(since).map { list -> list.map { it.toLocal() } }
    override suspend fun setServerId(id: String, serverId: String) = dao.setServerId(id, serverId)
    override suspend fun answer(id: String, status: FallStatus) = dao.answer(id, status.name)
    override suspend fun markSynced(id: String, status: FallStatus) = dao.markSynced(id, status.name)
    override suspend fun abandon(id: String) = dao.abandon(id)
    override suspend fun deleteSyncedBefore(cutoff: Instant) = dao.deleteSyncedBefore(cutoff)

    private fun LocalFall.toEntity() = FallEventEntity(clientEventId, deviceId, occurredAt, confidence, status.name, serverId, synced)
    private fun FallEventEntity.toLocal() =
        LocalFall(clientEventId, deviceId, occurredAt, confidence, FallStatus.valueOf(status), serverId, synced)
}

/**
 * Düşme algılama uygulamada sunuluyor mu. **Kapalı (Aralık 2026, Gizem'in kararı):**
 * KILYA düşme algılamayacak; profildeki anahtar, ana ekran kartı ve algılama
 * çalışmaz. Kod ve kayıtlı olayların senkronu yerinde kalır; geri açmak için `true`.
 */
object FallFeature {
    const val AVAILABLE = false
}

/** Düşme algılama açık mı (Aşama 13). Deneysel olduğu için varsayılan kapalı; kullanıcı açar. */
interface FallPreferences {
    val enabled: Flow<Boolean>
    suspend fun setEnabled(enabled: Boolean)
}

@Singleton
class DataStoreFallPreferences @Inject constructor(@ApplicationContext context: Context) : FallPreferences {
    private val store = context.prefsDataStore
    private val key = booleanPreferencesKey("fall_detection")

    override val enabled: Flow<Boolean> = store.data.map { it[key] ?: false }

    override suspend fun setEnabled(enabled: Boolean) {
        store.edit { it[key] = enabled }
    }
}

/** "Düştün mü?" bildirimi; yanıt düğmeleri [FallRecorder.answer]'a gider. */
interface FallNotifier {
    fun show(event: LocalFall)
    fun cancel(clientEventId: String)
}

/**
 * Algılanan olayı ve kullanıcı yanıtını kaydeder. Olay önce telefona yazılır
 * (çevrimdışıyken kaybolmasın), sonra senkron işi gönderir.
 */
@Singleton
class FallRecorder @Inject constructor(
    private val store: FallStore,
    private val notifier: FallNotifier,
    private val scheduler: SyncScheduler,
) {
    suspend fun record(deviceId: String, occurredAt: Instant, confidence: Double): LocalFall {
        val event = LocalFall(UUID.randomUUID().toString(), deviceId, occurredAt, confidence, FallStatus.PENDING, null, synced = false)
        store.insert(event)
        notifier.show(event)
        scheduler.syncNow()
        return event
    }

    /** Fikir değişebilir: son yanıt sunucuda öncekinin yerine geçer. */
    suspend fun answer(clientEventId: String, status: FallStatus) {
        store.answer(clientEventId, status)
        notifier.cancel(clientEventId)
        scheduler.syncNow()
    }
}

/**
 * Düşme olaylarını gönderir (İş 8.4). Sunucudaki kimlik `PATCH` için gerektiğinden
 * sıra her olayda aynı: henüz kaydedilmemişse `POST` (aynı `clientEventId` kopya
 * açmaz, tekrar denemek güvenli), sonra kullanıcı yanıtladıysa `PATCH`.
 *
 * 400/404 (çok eski olay, silinmiş cihaz) o olaydan vazgeçirir; 401/403 turu
 * durdurur; 429/5xx/ağ hatası sonra yeniden denenir.
 */
@Singleton
class FallSync @Inject constructor(
    private val store: FallStore,
    private val events: EventsRepository,
    private val clock: AppClock,
) {
    private class Stop(val outcome: SyncOutcome) : Exception()

    private val running = Mutex()

    suspend fun run(): SyncOutcome = running.withLock {
        val now = clock.now()
        var sent = 0
        var dropped = 0
        try {
            for (event in store.unsynced()) {
                if (send(event, now)) sent++ else dropped++
            }
        } catch (stop: Stop) {
            return stop.outcome
        }
        store.deleteSyncedBefore(now.minus(KEEP_FINISHED))
        SyncOutcome.Done(sent, quarantined = dropped, expired = 0)
    }

    /** `true`: sunucu güncel; `false`: olaydan vazgeçildi. */
    private suspend fun send(event: LocalFall, now: Instant): Boolean {
        var serverId = event.serverId
        if (serverId == null) {
            if (event.occurredAt.isBefore(now.minus(MinuteStartRules.MAX_AGE))) return drop(event, "30 günden eski")
            when (val r = events.reportFall(event.clientEventId, event.deviceId, event.occurredAt, event.confidence)) {
                is AppResult.Ok -> serverId = r.value.id.also { store.setServerId(event.clientEventId, it) }
                is AppResult.Err -> return handle(event, r.error)
            }
        }
        if (event.status != FallStatus.PENDING) {
            (events.updateFall(serverId, event.status) as? AppResult.Err)?.let { return handle(event, it.error) }
        }
        store.markSynced(event.clientEventId, event.status)
        return true
    }

    private suspend fun handle(event: LocalFall, error: AppError): Boolean = when (error) {
        is AppError.Validation, AppError.NotFound, AppError.Conflict -> drop(event, error.toString())
        AppError.ConsentRequired -> throw Stop(SyncOutcome.ConsentRequired)
        AppError.Unauthorized -> throw Stop(SyncOutcome.SessionExpired)
        is AppError.RateLimited -> throw Stop(SyncOutcome.Retry(error.retryAfterSeconds))
        else -> throw Stop(SyncOutcome.Retry(null))
    }

    private suspend fun drop(event: LocalFall, reason: String): Boolean {
        Timber.w("Düşme olayı gönderilmeyecek (%s): %s", event.clientEventId, reason)
        store.abandon(event.clientEventId)
        return false
    }

    companion object {
        /** Gönderilmiş olaylar sunucuda; telefonda bu kadar tutulur. */
        val KEEP_FINISHED: Duration = Duration.ofDays(7)
    }
}
