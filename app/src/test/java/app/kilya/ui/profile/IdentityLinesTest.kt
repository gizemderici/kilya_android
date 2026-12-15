package app.kilya.ui.profile

import org.junit.Assert.assertEquals
import org.junit.Test

/** Profil kimlik kartı: e-posta iki kez yazılmaz. */
class IdentityLinesTest {

    @Test
    fun withoutNameEmailShownOnce() {
        assertEquals("ekran@kilya.test" to null, identityLines(null, "ekran@kilya.test"))
        assertEquals("ekran@kilya.test" to null, identityLines("  ", "ekran@kilya.test"))
    }

    @Test
    fun withNameEmailIsSubtitle() {
        assertEquals("Gizem" to "ekran@kilya.test", identityLines("Gizem", "ekran@kilya.test"))
    }

    @Test
    fun nameWithoutEmail() {
        assertEquals("Gizem" to null, identityLines("Gizem", null))
    }
}
