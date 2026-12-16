package app.kilya.ui.components

import app.kilya.R
import app.kilya.domain.model.Gender
import org.junit.Assert.assertEquals
import org.junit.Test

/** Duruş karakterinin pozu: öne eğilme yandan, yana eğilme önden. */
class CharacterPoseTest {

    private val threshold = 20.0

    @Test
    fun uprightWhenNoAngles() {
        assertEquals(CharacterPose.UPRIGHT, CharacterPose.of(null, null, threshold))
        assertEquals(0, CharacterPose.UPRIGHT.side)
        assertEquals(FRONT_BALANCED, CharacterPose.UPRIGHT.front)
    }

    @Test
    fun forwardLeanFillsSideFramesAndBackwardStaysUpright() {
        assertEquals(0, CharacterPose.of(0.0, 0.0, threshold).side)
        assertEquals("eşik ortada", 5, CharacterPose.of(20.0, 0.0, threshold).side) // 0,5 × 9 = 4,5 → 5
        assertEquals(SIDE_FRAMES - 1, CharacterPose.of(40.0, 0.0, threshold).side)
        assertEquals(SIDE_FRAMES - 1, CharacterPose.of(75.0, 0.0, threshold).side)
        assertEquals("geriye eğilme için kare yok", 0, CharacterPose.of(-30.0, 0.0, threshold).side)
    }

    @Test
    fun rightLeanLoadsLeftSide() {
        // Sağa eğilme (+roll) → "Sol yük" kareleri (0, 1); sola eğilme → "Sağ yük" (3, 4)
        assertEquals(0, CharacterPose.of(0.0, 40.0, threshold).front)
        assertEquals(1, CharacterPose.of(0.0, 20.0, threshold).front)
        assertEquals(FRONT_BALANCED, CharacterPose.of(0.0, 5.0, threshold).front)
        assertEquals(3, CharacterPose.of(0.0, -20.0, threshold).front)
        assertEquals(4, CharacterPose.of(0.0, -60.0, threshold).front)
    }

    @Test
    fun genderPicksCharacterAndUnsetIsFemale() {
        assertEquals(R.drawable.posture_side_male_00, sideDrawable(Gender.MALE, 0))
        assertEquals(R.drawable.posture_side_female_09, sideDrawable(Gender.FEMALE, 99))
        assertEquals(R.drawable.posture_side_female_00, sideDrawable(null, 0))
        assertEquals(R.drawable.posture_front_male_2, frontDrawable(Gender.MALE, FRONT_BALANCED))
    }
}
