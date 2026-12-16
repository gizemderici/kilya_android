package app.kilya.ui.components

import app.kilya.R
import app.kilya.domain.model.Gender
import org.junit.Assert.assertEquals
import org.junit.Test

/** Duruş karakteri (rig v1): gerçek açıya en yakın 3°'lik kare, sınırda titreme yok. */
class CharacterPoseTest {

    @Test
    fun uprightWhenNoAngles() {
        assertEquals(CharacterPose.UPRIGHT, CharacterPose.of(null, null))
        assertEquals(0, CharacterPose.UPRIGHT.sideDeg)
        assertEquals(0, CharacterPose.UPRIGHT.frontDeg)
        assertEquals(10, SIDE_NEUTRAL)
        assertEquals(10, FRONT_NEUTRAL)
    }

    /** Rehberdeki örnekler: yan +4 → 3, +44 → 45, −33 → geri 30; ön +17 → sağ 18, −29 → sol 30. */
    @Test
    fun nearestThreeDegreeFrame() {
        assertEquals(3, CharacterPose.of(4.0, 0.0).sideDeg)
        assertEquals(45, CharacterPose.of(44.0, 0.0).sideDeg)
        assertEquals(-30, CharacterPose.of(-33.0, 0.0).sideDeg)
        assertEquals(18, CharacterPose.of(0.0, 17.0).frontDeg)
        assertEquals(-30, CharacterPose.of(0.0, -29.0).frontDeg)
        assertEquals("öne üst sınır", 25, CharacterPose.of(90.0, 0.0).side)
        assertEquals("geri alt sınır", 0, CharacterPose.of(-90.0, 0.0).side)
        assertEquals(CharacterPose.UPRIGHT, CharacterPose.of(Double.NaN, Double.NaN))
    }

    @Test
    fun selectorDoesNotFlickerAtFrameBoundary() {
        val s = PoseSelector(marginDeg = 0.8)
        assertEquals(3, s.next(3.0, 0.0).sideDeg)
        // 4,4 ve 4,6 arasında gidip gelen ölçüm: sınır 4,5 ama pay yüzünden kare sabit
        repeat(5) {
            assertEquals(3, s.next(4.6, 0.0).sideDeg)
            assertEquals(3, s.next(4.4, 0.0).sideDeg)
        }
        assertEquals("belirgin değişimde geçer", 6, s.next(6.0, 0.0).sideDeg)
        assertEquals("hızlı harekette doğrudan hedefe", 45, s.next(45.0, 0.0).sideDeg)
        s.reset()
        assertEquals(CharacterPose.UPRIGHT, s.next(0.5, -0.5))
    }

    @Test
    fun personsRightIsHigherFrontFrame() {
        // Kişinin sağına eğilme (+roll) → "on-sag" kareleri (nötrden büyük sıra)
        assertEquals(FRONT_NEUTRAL + 10, CharacterPose.of(0.0, 30.0).front)
        assertEquals(FRONT_NEUTRAL - 10, CharacterPose.of(0.0, -30.0).front)
    }

    @Test
    fun genderPicksCharacterAndUnsetIsFemale() {
        assertEquals(R.drawable.posture_side_male_10, sideDrawable(Gender.MALE, SIDE_NEUTRAL))
        assertEquals(R.drawable.posture_side_female_25, sideDrawable(Gender.FEMALE, 99))
        assertEquals(R.drawable.posture_side_female_10, sideDrawable(null, SIDE_NEUTRAL))
        assertEquals(R.drawable.posture_front_male_00, frontDrawable(Gender.MALE, 0))
    }
}
