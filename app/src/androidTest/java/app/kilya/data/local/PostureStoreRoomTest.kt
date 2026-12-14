package app.kilya.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.kilya.domain.model.PostureMinute
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** İş 8.1: ekleme, okuma, aynı anahtarla tekrar yazma ve durum geçişleri gerçek SQLite'ta. */
@RunWith(AndroidJUnit4::class)
class PostureStoreRoomTest {

    private lateinit var db: KilyaDatabase
    private lateinit var store: RoomPostureStore
    private val t0 = Instant.parse("2026-10-28T12:00:00Z")

    private fun minute(offsetMin: Long, good: Int = 50, bad: Int = 10) =
        PostureMinute(t0.plusSeconds(60 * offsetMin), good, bad, avgPitch = 12.34, avgRoll = -5.5, score = 83,
            regionLoads = mapOf("orta_bel_sag" to 0.4))

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), KilyaDatabase::class.java).build()
        store = RoomPostureStore(db)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun insertAndReadOldestFirst() = runBlocking {
        store.save(DEV, minute(2))
        store.save(DEV, minute(0))
        store.save(DEV, minute(1))
        store.save(OTHER, minute(0))

        val pending = store.pending(DEV, t0.minusSeconds(3600), t0.plusSeconds(3600), limit = 2)
        assertEquals(listOf(minute(0), minute(1)), pending)
        assertEquals(mapOf(DEV to 3, OTHER to 1), store.pendingCounts())
    }

    @Test
    fun sameMinuteMergesWhilePendingAndIsIgnoredAfterSync() = runBlocking {
        store.save(DEV, minute(0, good = 20, bad = 0))
        store.save(DEV, minute(0, good = 10, bad = 10))
        val merged = store.pending(DEV, t0, t0, 10).single()
        assertEquals(30, merged.goodSeconds)
        assertEquals(10, merged.badSeconds)

        store.mark(DEV, listOf(t0), SyncState.SYNCED, t0)
        store.save(DEV, minute(0, good = 5, bad = 5))
        assertEquals(emptyMap<String, Int>(), store.pendingCounts())
        assertEquals(30, db.postureMinutes().find(DEV, t0)!!.goodSeconds)
    }

    @Test
    fun windowExpiryAndCleanup() = runBlocking {
        store.save(DEV, minute(-100))
        store.save(DEV, minute(0))
        store.save(DEV, minute(100))

        // Pencere dışı (gelecek) dakika okunmaz
        assertEquals(listOf(minute(-100), minute(0)), store.pending(DEV, t0.minusSeconds(86_400), t0, 10))

        assertEquals(1, store.expireOlderThan(t0.minusSeconds(60)))
        assertEquals(SyncState.EXPIRED, db.postureMinutes().find(DEV, minute(-100).minuteStart)!!.syncState)

        store.mark(DEV, listOf(t0), SyncState.SYNCED, t0)
        assertEquals(2, store.deleteFinishedBefore(t0.plusSeconds(1)))
        assertNull(db.postureMinutes().find(DEV, t0))
        assertEquals(mapOf(DEV to 1), store.pendingCounts()) // gelecek dakika duruyor
    }

    private companion object {
        const val DEV = "dev-a"
        const val OTHER = "dev-b"
    }
}
