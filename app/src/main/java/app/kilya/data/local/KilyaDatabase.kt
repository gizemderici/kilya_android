package app.kilya.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/*
 * Yerel veritabanı (İş 8.1). Şema her sürümde `app/schemas/`'a yazılır; sürüm
 * yükselince migration yazılır, `fallbackToDestructiveMigration` kullanılmaz
 * (gönderilmemiş duruş verisi kaybolmasın).
 */

/** Dakikanın sunucuya gönderim durumu. */
enum class SyncState {
    /** Gönderilmeyi bekliyor. */
    PENDING,
    /** Sunucu aldı (yeni ya da kopya). */
    SYNCED,
    /** 30 günden eski; sunucu reddeder, bir daha denenmez. */
    EXPIRED,
    /** Sunucu tek başına gönderilince de 400 verdi; bir daha denenmez. */
    QUARANTINED,
}

/**
 * Bir cihazın bir dakikası. Birincil anahtar aynı dakikanın iki kez yazılmasını
 * engeller (sunucu paket içinde aynı dakikayı 400 ile reddeder).
 */
@Entity(
    tableName = "posture_minute",
    primaryKeys = ["deviceId", "minuteStart"],
    indices = [Index(value = ["syncState", "minuteStart"])],
)
data class PostureMinuteEntity(
    val deviceId: String,
    val minuteStart: Instant,
    val goodSeconds: Int,
    val badSeconds: Int,
    val avgPitch: Double,
    val avgRoll: Double,
    val score: Int,
    val vibrationCount: Int?,
    /** Bölge kimliği → 0–1 yük, JSON; Aşama 12'ye kadar boş. */
    val regionLoadsJson: String?,
    val syncState: SyncState = SyncState.PENDING,
    val syncedAt: Instant? = null,
)

/** Düşme olayı (İş 8.4); sunucu kimliği `POST`'tan sonra dolar. */
@Entity(tableName = "fall_event", indices = [Index(value = ["synced"])])
data class FallEventEntity(
    @PrimaryKey val clientEventId: String,
    val deviceId: String,
    val occurredAt: Instant,
    val confidence: Double,
    val status: String,
    val serverId: String?,
    val synced: Boolean,
)

/** Sunucudaki cihaz kaydının yerel kopyası. */
@Entity(tableName = "device")
data class DeviceEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(index = true) val hardwareId: String,
    val name: String,
    val firmwareVersion: String?,
    val protocolVersion: Int?,
    val lastSeenAt: Instant?,
)

/** Bekleyen dakikası olan cihaz ve sayısı. */
data class PendingCount(val deviceId: String, val count: Int)

@Dao
interface PostureMinuteDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(minute: PostureMinuteEntity)

    @Update
    suspend fun update(minute: PostureMinuteEntity)

    @Query("SELECT * FROM posture_minute WHERE deviceId = :deviceId AND minuteStart = :minuteStart")
    suspend fun find(deviceId: String, minuteStart: Instant): PostureMinuteEntity?

    /** Gönderilecekler: en eskiden yeniye, yalnızca sunucunun kabul edeceği aralıkta. */
    @Query(
        """SELECT * FROM posture_minute
           WHERE deviceId = :deviceId AND syncState = 'PENDING'
             AND minuteStart >= :notBefore AND minuteStart <= :notAfter
           ORDER BY minuteStart LIMIT :limit""",
    )
    suspend fun pending(deviceId: String, notBefore: Instant, notAfter: Instant, limit: Int): List<PostureMinuteEntity>

    /** Tüm cihazların bu aralıktaki gönderilmemiş dakikaları (ana ekrandaki geçici değer, İş 9.1). */
    @Query("SELECT * FROM posture_minute WHERE syncState = 'PENDING' AND minuteStart >= :from AND minuteStart < :to")
    suspend fun pendingBetween(from: Instant, to: Instant): List<PostureMinuteEntity>

    /** Bekleyen dakika sayısı; değiştikçe yayınlanır (ana ekran geçici değeri). */
    @Query("SELECT COUNT(*) FROM posture_minute WHERE syncState = 'PENDING'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT deviceId, COUNT(*) AS count FROM posture_minute WHERE syncState = 'PENDING' GROUP BY deviceId")
    suspend fun pendingCounts(): List<PendingCount>

    @Query(
        """UPDATE posture_minute SET syncState = :state, syncedAt = :at
           WHERE deviceId = :deviceId AND minuteStart IN (:minuteStarts) AND syncState = 'PENDING'""",
    )
    suspend fun setState(deviceId: String, minuteStarts: List<Instant>, state: SyncState, at: Instant?)

    @Query("UPDATE posture_minute SET syncState = 'EXPIRED' WHERE syncState = 'PENDING' AND minuteStart < :before")
    suspend fun expireOlderThan(before: Instant): Int

    /** Gönderilmiş ya da vazgeçilmiş eski satırlar; geçmiş zaten sunucuda (İş 8.5). */
    @Query("DELETE FROM posture_minute WHERE syncState != 'PENDING' AND minuteStart < :before")
    suspend fun deleteFinishedBefore(before: Instant): Int

    @Query("DELETE FROM posture_minute")
    suspend fun clear()
}

@Dao
interface DeviceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: DeviceEntity)

    @Query("SELECT * FROM device")
    suspend fun all(): List<DeviceEntity>

    @Query("DELETE FROM device WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM device")
    suspend fun clear()
}

@Dao
interface FallEventDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(event: FallEventEntity)

    @Query("SELECT * FROM fall_event WHERE synced = 0 ORDER BY occurredAt")
    suspend fun unsynced(): List<FallEventEntity>

    /** Kullanıcının henüz yanıtlamadığı olaylar, en yeni önce (Aşama 13). */
    @Query("SELECT * FROM fall_event WHERE status = 'PENDING' AND occurredAt >= :since ORDER BY occurredAt DESC")
    fun observeUnanswered(since: Instant): Flow<List<FallEventEntity>>

    @Query("UPDATE fall_event SET serverId = :serverId WHERE clientEventId = :id")
    suspend fun setServerId(id: String, serverId: String)

    /** Kullanıcı yanıtı: sunucuya yeniden gönderilmesi gerekir. */
    @Query("UPDATE fall_event SET status = :status, synced = 0 WHERE clientEventId = :id")
    suspend fun answer(id: String, status: String)

    /** Gönderilen durum hâlâ yereldeki durumsa tamam; arada yanıt değiştiyse bekler. */
    @Query("UPDATE fall_event SET synced = 1 WHERE clientEventId = :id AND status = :status")
    suspend fun markSynced(id: String, status: String)

    /** Sunucunun kabul etmeyeceği olay (eski, cihaz silinmiş): bir daha denenmez. */
    @Query("UPDATE fall_event SET synced = 1 WHERE clientEventId = :id")
    suspend fun abandon(id: String)

    @Query("DELETE FROM fall_event WHERE synced = 1 AND occurredAt < :cutoff")
    suspend fun deleteSyncedBefore(cutoff: Instant)

    @Query("DELETE FROM fall_event")
    suspend fun clear()
}

class Converters {
    @TypeConverter fun fromInstant(value: Instant?): Long? = value?.toEpochMilli()
    @TypeConverter fun toInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)
}

@Database(
    entities = [PostureMinuteEntity::class, FallEventEntity::class, DeviceEntity::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class KilyaDatabase : RoomDatabase() {
    abstract fun postureMinutes(): PostureMinuteDao
    abstract fun devices(): DeviceDao
    abstract fun fallEvents(): FallEventDao

    companion object {
        const val NAME = "kilya.db"
    }
}
