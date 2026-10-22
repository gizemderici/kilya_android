package app.kilya.data.remote.auth

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.GeneralSecurityException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** Gerçek Android Keystore + Tink ile şifreleme (yalnızca cihazda/emülatörde çalışır). */
@RunWith(AndroidJUnit4::class)
class TinkSecretCipherTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val ad = "kilya.refresh_token.v1".toByteArray()

    @Test
    fun roundTrip() {
        val cipher = TinkSecretCipher(context)
        val secret = "refresh-token-örnek".toByteArray()

        val encrypted = cipher.encrypt(secret, ad)

        assertFalse(encrypted.contentEquals(secret))
        assertArrayEquals(secret, cipher.decrypt(encrypted, ad))
    }

    @Test
    fun sameKeyAcrossInstances() {
        // Uygulama yeniden açılınca aynı anahtar Keystore'dan geri gelmeli
        val encrypted = TinkSecretCipher(context).encrypt("x".toByteArray(), ad)
        assertArrayEquals("x".toByteArray(), TinkSecretCipher(context).decrypt(encrypted, ad))
    }

    @Test
    fun wrongAssociatedDataIsRejected() {
        val cipher = TinkSecretCipher(context)
        val encrypted = cipher.encrypt("x".toByteArray(), ad)

        assertThrows(GeneralSecurityException::class.java) {
            cipher.decrypt(encrypted, "baska.alan".toByteArray())
        }
    }
}
