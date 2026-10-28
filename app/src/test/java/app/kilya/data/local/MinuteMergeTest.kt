package app.kilya.data.local

import app.kilya.domain.model.PostureMinute
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/** Bağlantı dakika ortasında kopunca aynı dakikanın iki parçası birleşir. */
class MinuteMergeTest {

    private val t = Instant.parse("2026-10-28T12:00:00Z")

    @Test
    fun partsAreSummedAndAnglesWeighted() {
        val a = PostureMinute(t, goodSeconds = 20, badSeconds = 0, avgPitch = 5.0, avgRoll = 179.0, score = 100)
        val b = PostureMinute(t, goodSeconds = 10, badSeconds = 30, avgPitch = 35.0, avgRoll = -179.0, score = 25)

        val m = MinuteMerge.merge(a, b)

        assertEquals(30, m.goodSeconds)
        assertEquals(30, m.badSeconds)
        assertEquals(50, m.score)
        assertEquals(25.0, m.avgPitch, 0.0) // (20×5 + 40×35) / 60
        assertEquals(-179.67, m.avgRoll, 0.0) // ±180 çevresinde dairesel
    }

    @Test
    fun totalNeverExceedsSixty() {
        val a = PostureMinute(t, 40, 0, 0.0, 0.0, 100, vibrationCount = 2)
        val b = PostureMinute(t, 10, 20, 0.0, 0.0, 33, vibrationCount = 3)
        val m = MinuteMerge.merge(a, b)
        assertEquals(60, m.goodSeconds + m.badSeconds)
        assertEquals(43, m.goodSeconds) // 50/70 oranı korunur
        assertEquals(5, m.vibrationCount)
    }
}
