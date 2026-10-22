package app.kilya.data.repository.fake

import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.PostureMinute
import app.kilya.domain.model.ProfileUpdate
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sahte depoların backend kurallarını doğru taklit ettiğini denetler. */
class FakeRepositoriesTest {

    @Test
    fun duplicateEmailIsConflict() = runBlocking {
        val auth = FakeAuthRepository()
        auth.register("ayse@example.com", "parola123")
        assertEquals(AppResult.Err(AppError.Conflict), auth.register("ayse@example.com", "baska"))
    }

    @Test
    fun failNextAffectsOnlyOneCall() = runBlocking {
        val stats = FakeStatsRepository()
        stats.failNext = AppError.Network
        assertEquals(AppResult.Err(AppError.Network), stats.today())
        assertTrue(stats.today() is AppResult.Ok)
        assertEquals(listOf("today", "today"), stats.calls)
    }

    @Test
    fun sameMinuteIsCountedAsDuplicate() = runBlocking {
        val posture = FakePostureRepository()
        val minute = PostureMinute(Instant.parse("2026-10-22T09:15:00Z"), 42, 18, 1.0, 2.0, 70)
        posture.uploadBatch("d-1", listOf(minute))
        val second = (posture.uploadBatch("d-1", listOf(minute)) as AppResult.Ok).value
        assertEquals(0, second.inserted)
        assertEquals(1, second.duplicates)
    }

    @Test
    fun partialUpdateKeepsOtherFields() = runBlocking {
        val user = FakeUserRepository()
        user.updateProfile(ProfileUpdate(heightCm = 168, weightKg = 62))
        user.updateProfile(ProfileUpdate(displayName = "Ayşe"))
        assertEquals(168, user.user.heightCm)
        assertEquals(62, user.user.weightKg)
    }

    @Test
    fun deviceOwnedByOtherAccountIsConflict() = runBlocking {
        val devices = FakeDeviceRepository().apply { ownedByOthers += "90:70:69:B1:F6:A2" }
        assertEquals(AppResult.Err(AppError.Conflict), devices.pair("90:70:69:B1:F6:A2", null, "1.0.0", 1))
    }
}
