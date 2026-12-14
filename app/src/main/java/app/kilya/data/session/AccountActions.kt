package app.kilya.data.session

import androidx.room.withTransaction
import app.kilya.data.fuzzy.ThetaMaxStore
import app.kilya.data.local.KilyaDatabase
import app.kilya.data.local.PostureStore
import app.kilya.data.local.TodayStore
import app.kilya.data.sync.PostureSync
import app.kilya.data.tracking.TrackingController
import app.kilya.domain.model.AppResult
import app.kilya.domain.repository.UserRepository
import javax.inject.Inject
import javax.inject.Singleton

/** Cihazdaki tüm kullanıcı verisini siler (İş 8.6); testte sahtesi verilir. */
fun interface LocalDataCleaner {
    suspend fun clear()
}

/** İzleme durur, Room boşaltılır, "bugün" önbelleği silinir. Token'lar çıkışta/silmede ayrıca silinir. */
class RoomLocalDataCleaner @Inject constructor(
    private val db: KilyaDatabase,
    private val cache: TodayStore,
    private val tracking: TrackingController,
    private val thetaMax: ThetaMaxStore,
) : LocalDataCleaner {
    override suspend fun clear() {
        tracking.stop()
        db.withTransaction {
            db.postureMinutes().clear()
            db.devices().clear()
            db.fallEvents().clear()
        }
        cache.clear()
        thetaMax.save(null)
    }
}

/**
 * Çıkış ve hesap silme (İş 8.6, 10.3). Çıkıştan önce son bir gönderim denenir;
 * gönderilemeyen dakika varsa arayüz kullanıcıya sorar ([pendingAfterFinalSync]).
 * Her iki durumda da sonunda cihazda kullanıcıya ait veri kalmaz.
 */
@Singleton
class AccountActions @Inject constructor(
    private val sync: PostureSync,
    private val store: PostureStore,
    private val users: UserRepository,
    private val session: SessionManager,
    private val cleaner: LocalDataCleaner,
) {
    /** Son bir gönderim dener; hâlâ gönderilmemiş dakika sayısını döner. */
    suspend fun pendingAfterFinalSync(): Int {
        sync.run()
        return store.pendingCounts().values.sum()
    }

    suspend fun signOut() {
        cleaner.clear()
        session.signOut()
    }

    /** Sunucuda silinince yerel veri de silinir; hata olursa hiçbir şey silinmez. */
    suspend fun deleteAccount(): AppResult<Unit> {
        val result = users.deleteAccount()
        if (result is AppResult.Ok) {
            cleaner.clear()
            session.onAccountDeleted()
        }
        return result
    }
}
