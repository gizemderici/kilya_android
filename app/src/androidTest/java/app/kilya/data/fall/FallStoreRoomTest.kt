package app.kilya.data.fall

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.kilya.data.local.KilyaDatabase
import app.kilya.domain.model.FallStatus
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** İş 8.4: düşme olayının telefondaki yaşamı gerçek SQLite'ta. */
@RunWith(AndroidJUnit4::class)
class FallStoreRoomTest {

    private lateinit var db: KilyaDatabase
    private lateinit var store: RoomFallStore
    private val t0 = Instant.parse("2026-11-02T10:00:00Z")

    private fun event(id: String, at: Instant = t0) = LocalFall(id, "dev", at, 0.8, FallStatus.PENDING, null, synced = false)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), KilyaDatabase::class.java).build()
        store = RoomFallStore(db.fallEvents())
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun answerWhileSendingKeepsEventUnsynced() = runBlocking {
        store.insert(event("a"))
        store.insert(event("a").copy(confidence = 0.1)) // aynı kimlik: yok sayılır
        store.setServerId("a", "srv-1")
        // Gönderilen PENDING iken kullanıcı yanıtladı
        store.answer("a", FallStatus.CONFIRMED)
        store.markSynced("a", FallStatus.PENDING)
        val row = store.unsynced().single()
        assertEquals(FallStatus.CONFIRMED, row.status)
        assertEquals("srv-1", row.serverId)
        assertEquals(0.8, row.confidence, 0.0)

        store.markSynced("a", FallStatus.CONFIRMED)
        assertTrue(store.unsynced().isEmpty())
    }

    @Test
    fun unansweredIsNewestFirstWithinWindow() = runBlocking {
        store.insert(event("old", t0.minusSeconds(90_000)))
        store.insert(event("a", t0.minusSeconds(60)))
        store.insert(event("b", t0))
        store.insert(event("c", t0.minusSeconds(30)))
        store.answer("c", FallStatus.DISMISSED)
        val list = store.observeUnanswered(t0.minusSeconds(86_400)).first()
        assertEquals(listOf("b", "a"), list.map { it.clientEventId })
    }

    @Test
    fun cleanupDeletesOnlyFinishedOldEvents() = runBlocking {
        store.insert(event("sent", t0.minusSeconds(8 * 86_400)))
        store.insert(event("waiting", t0.minusSeconds(8 * 86_400)))
        store.abandon("sent")
        store.deleteSyncedBefore(t0.minusSeconds(7 * 86_400))
        val left = store.unsynced().map { it.clientEventId }
        assertEquals(listOf("waiting"), left)
        assertFalse(store.observeUnanswered(Instant.EPOCH).first().any { it.clientEventId == "sent" })
    }
}
