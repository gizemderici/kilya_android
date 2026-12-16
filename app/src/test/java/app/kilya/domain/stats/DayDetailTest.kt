package app.kilya.domain.stats

import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.StoredPostureMinute
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** İş 10.2: günün dakikaları, saat dilimi, iki cihaz, 24 saat sınırı. */
class DayDetailTest {

    private val istanbul = ZoneId.of("Europe/Istanbul")
    private val date = LocalDate.of(2026, 11, 2)

    private fun minute(at: String, good: Int, bad: Int, score: Int, device: String = "d1") =
        StoredPostureMinute(device, PostureMinute(Instant.parse(at), good, bad, 0.0, 0.0, score))

    @Test
    fun placesMinutesOnTheLocalDay() {
        val d = DayDetail.of(
            date, istanbul,
            listOf(
                minute("2026-11-01T21:00:00Z", 60, 0, 100), // İstanbul 00:00 → günün ilk dakikası
                minute("2026-11-02T06:30:00Z", 20, 40, 33), // 09:30
                minute("2026-11-01T20:59:00Z", 60, 0, 100), // önceki gün
                minute("2026-11-02T21:00:00Z", 60, 0, 100), // sonraki gün
            ),
        )
        assertEquals(listOf(0, 570), d.points.map { it.minuteOfDay })
        assertTrue(d.points[0].good)
        assertFalse(d.points[1].good)
        assertEquals(1440, d.dayMinutes)
        assertEquals(2, d.wearMinutes)
        assertEquals(1, d.goodMinutes) // 80 sn iyi → 1 dk
        assertEquals(67, d.goodPercent) // 80 / 120 sn
    }

    @Test
    fun wearTimeComesFromSecondsNotMinuteCount() {
        // Kısmen dolu 3 dakika: 3 kayıt ama yalnızca 60 sn ölçüm
        val d = DayDetail.of(
            date, istanbul,
            listOf(
                minute("2026-11-02T06:00:00Z", 20, 0, 100),
                minute("2026-11-02T06:01:00Z", 20, 0, 100),
                minute("2026-11-02T06:02:00Z", 20, 0, 100),
            ),
        )
        assertEquals(3, d.points.size)
        assertEquals(1, d.wearMinutes)
        assertEquals(1, d.goodMinutes)
        assertEquals(100, d.goodPercent) // takılı = iyi, oran tutarlı
    }

    @Test
    fun sameMinuteFromTwoDevicesCountsOnce() {
        val d = DayDetail.of(
            date, istanbul,
            listOf(minute("2026-11-02T06:00:00Z", 10, 0, 100, "d1"), minute("2026-11-02T06:00:00Z", 30, 30, 50, "d2")),
        )
        assertEquals(1, d.points.size)
        assertEquals(50, d.points.single().score)
    }

    @Test
    fun emptyDayHasNoPercent() {
        val d = DayDetail.of(date, istanbul, emptyList())
        assertTrue(d.points.isEmpty())
        assertNull(d.goodPercent)
    }

    @Test
    fun longDstDayIsSplitIntoTwoRequests() {
        val berlin = ZoneId.of("Europe/Berlin")
        val oneWindow = DayDetail.windows(date, istanbul)
        assertEquals(1, oneWindow.size)
        assertEquals(Instant.parse("2026-11-01T21:00:00Z"), oneWindow.single().first)
        assertEquals(Instant.parse("2026-11-02T21:00:00Z"), oneWindow.single().second)

        // 25 Ekim 2026: Berlin'de saat geri alındı, gün 25 saat
        val dst = DayDetail.windows(LocalDate.of(2026, 10, 25), berlin)
        assertEquals(2, dst.size)
        assertEquals(dst[0].second, dst[1].first)
        assertEquals(Instant.parse("2026-10-25T23:00:00Z"), dst[1].second)
        assertEquals(1500, DayDetail.of(LocalDate.of(2026, 10, 25), berlin, emptyList()).dayMinutes)
    }
}
