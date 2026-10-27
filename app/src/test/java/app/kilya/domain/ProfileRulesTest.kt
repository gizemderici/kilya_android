package app.kilya.domain

import app.kilya.domain.model.ProfileFieldError
import app.kilya.domain.model.ProfileRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileRulesTest {

    @Test
    fun emptyFieldsAreValidAndNotSent() {
        assertNull(ProfileRules.number("", ProfileRules.HEIGHT_CM))
        assertNull(ProfileRules.number("  ", ProfileRules.WEIGHT_KG))
        assertNull(ProfileRules.name(""))
    }

    @Test
    fun limitsMatchBackend() {
        assertNull(ProfileRules.number("50", ProfileRules.HEIGHT_CM))
        assertNull(ProfileRules.number("250", ProfileRules.HEIGHT_CM))
        assertEquals(ProfileFieldError.OUT_OF_RANGE, ProfileRules.number("251", ProfileRules.HEIGHT_CM))
        assertEquals(ProfileFieldError.OUT_OF_RANGE, ProfileRules.number("19", ProfileRules.WEIGHT_KG))
        assertEquals(ProfileFieldError.OUT_OF_RANGE, ProfileRules.number("2027", ProfileRules.birthYears(2026)))
        assertNull(ProfileRules.number("1998", ProfileRules.birthYears(2026)))
        assertEquals(ProfileFieldError.NOT_A_NUMBER, ProfileRules.number("168,5", ProfileRules.HEIGHT_CM))
        assertEquals(ProfileFieldError.TOO_LONG, ProfileRules.name("a".repeat(61)))
        assertNull(ProfileRules.name("a".repeat(60)))
    }
}
