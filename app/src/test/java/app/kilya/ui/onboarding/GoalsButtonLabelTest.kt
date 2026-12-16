package app.kilya.ui.onboarding

import app.kilya.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** Hedef ekranı: onboarding'de "Devam et", profilden düzenlerken "Kaydet". */
class GoalsButtonLabelTest {

    @Test
    fun onboardingContinues() {
        assertEquals(R.string.action_continue, goalsButtonLabel(editing = false))
    }

    @Test
    fun editingSaves() {
        assertEquals(R.string.action_save, goalsButtonLabel(editing = true))
    }
}
