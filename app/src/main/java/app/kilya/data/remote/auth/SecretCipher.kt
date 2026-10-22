package app.kilya.data.remote.auth

import android.content.Context
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import java.security.GeneralSecurityException

/**
 * Küçük gizli değerleri (refresh token) şifreler. [associatedData] şifreli
 * metni amacına bağlar: başka bir alana kopyalanan şifreli değer çözülemez.
 */
interface SecretCipher {
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray

    /** @throws GeneralSecurityException anahtar kayıpsa ya da veri bozuksa */
    fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray
}

/**
 * Tink AEAD (AES-256-GCM). Tink anahtarı uygulamanın SharedPreferences'ında
 * durur ama kendisi Android Keystore'daki bir ana anahtarla şifrelidir; ana
 * anahtar cihazdan çıkarılamaz. `allowBackup=false` olduğu için bu dosya
 * yedeğe girmez (zaten başka cihazda çözülemezdi).
 *
 * `androidx.security:security-crypto` (EncryptedSharedPreferences) 1.1.0'da
 * kullanımdan kaldırıldığı için yerine Tink seçildi (İş 2.3).
 */
class TinkSecretCipher(context: Context) : SecretCipher {

    private val aead: Aead by lazy {
        AeadConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(context.applicationContext, KEYSET_NAME, KEYSET_PREFS)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray =
        aead.encrypt(plaintext, associatedData)

    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray =
        aead.decrypt(ciphertext, associatedData)

    private companion object {
        const val KEYSET_NAME = "kilya_token_keyset"
        const val KEYSET_PREFS = "kilya_token_keyset_prefs"
        const val MASTER_KEY_URI = "android-keystore://kilya_token_master_key"
    }
}
