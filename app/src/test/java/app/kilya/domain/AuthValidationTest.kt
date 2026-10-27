package app.kilya.domain

import app.kilya.domain.model.AuthValidation
import app.kilya.domain.model.FieldError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthValidationTest {

    @Test
    fun email() {
        assertNull(AuthValidation.email("ayse@example.com"))
        assertNull("baştaki/sondaki boşluk sorun değil", AuthValidation.email("  ayse@example.com "))
        assertEquals(FieldError.REQUIRED, AuthValidation.email(" "))
        assertEquals(FieldError.INVALID_EMAIL, AuthValidation.email("ayse"))
        assertEquals(FieldError.INVALID_EMAIL, AuthValidation.email("ayse@example"))
        assertEquals(FieldError.INVALID_EMAIL, AuthValidation.email("ay se@example.com"))
    }

    @Test
    fun newPasswordMatchesBackendLimits() {
        assertEquals(FieldError.REQUIRED, AuthValidation.newPassword(""))
        assertEquals(FieldError.PASSWORD_TOO_SHORT, AuthValidation.newPassword("1234567"))
        assertNull(AuthValidation.newPassword("12345678"))
        assertNull(AuthValidation.newPassword("x".repeat(128)))
        assertEquals(FieldError.PASSWORD_TOO_LONG, AuthValidation.newPassword("x".repeat(129)))
    }

    @Test
    fun loginPasswordOnlyChecksEmpty() {
        assertEquals(FieldError.REQUIRED, AuthValidation.loginPassword(""))
        // Kısa parola girişte "hatalı" sayılır, uzunluk ipucu verilmez
        assertNull(AuthValidation.loginPassword("123"))
    }

    @Test
    fun resetCode() {
        assertNull(AuthValidation.resetCode("012345"))
        assertEquals(FieldError.INVALID_CODE, AuthValidation.resetCode("12345"))
        assertEquals(FieldError.INVALID_CODE, AuthValidation.resetCode("12a456"))
        assertEquals(FieldError.REQUIRED, AuthValidation.resetCode(""))
    }
}
