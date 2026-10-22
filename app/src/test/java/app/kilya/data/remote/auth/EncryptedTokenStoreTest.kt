package app.kilya.data.remote.auth

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import java.io.File
import java.security.GeneralSecurityException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Şifreli token deposunun mantığı: kalıcılık, diskte düz metin olmaması,
 * temizleme ve çözülemeyen kayıtta çökmeden oturumu sıfırlama. Gerçek Keystore
 * telefonda; burada şifreleme sahte ama amaç bağlamı (associated data) denetleniyor.
 */
class EncryptedTokenStoreTest {

    @get:Rule val folder = TemporaryFolder()

    private lateinit var file: File
    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() = runBlocking {
        scopes.forEach { it.coroutineContext[Job]!!.cancelAndJoin() }
    }

    @Test
    fun refreshTokenSurvivesRestartButAccessTokenDoesNot() = runBlocking {
        file = folder.newFile("kilya_session.preferences_pb").also { it.delete() }
        val first = EncryptedTokenStore(newDataStore(), FakeCipher())
        first.save(TokenPair("access-1", "refresh-1"))
        assertEquals("access-1", first.accessToken)
        closeAll()

        val second = EncryptedTokenStore(newDataStore(), FakeCipher())
        second.restore()

        assertEquals("refresh-1", second.refreshToken)
        assertNull("Access token yalnızca bellekte", second.accessToken)
    }

    @Test
    fun refreshTokenIsNotStoredInPlainText() = runBlocking {
        file = folder.newFile("kilya_session.preferences_pb").also { it.delete() }
        val store = EncryptedTokenStore(newDataStore(), FakeCipher())
        store.save(TokenPair("access-1", "gizli-refresh-token-123"))
        closeAll()

        val raw = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(raw.contains("gizli-refresh-token-123"))
        assertFalse(raw.contains("access-1"))
    }

    @Test
    fun clearRemovesTokensFromDisk() = runBlocking {
        file = folder.newFile("kilya_session.preferences_pb").also { it.delete() }
        val first = EncryptedTokenStore(newDataStore(), FakeCipher())
        first.save(TokenPair("access-1", "refresh-1"))
        first.clear()
        assertNull(first.refreshToken)
        closeAll()

        val second = EncryptedTokenStore(newDataStore(), FakeCipher())
        assertNull(second.refreshToken)
    }

    @Test
    fun undecryptableTokenResetsSessionInsteadOfCrashing() = runBlocking {
        file = folder.newFile("kilya_session.preferences_pb").also { it.delete() }
        EncryptedTokenStore(newDataStore(), FakeCipher()).save(TokenPair("access-1", "refresh-1"))
        closeAll()

        // Keystore anahtarı kaybolmuş gibi: şifre çözülemiyor
        val broken = EncryptedTokenStore(newDataStore(), FakeCipher(failDecrypt = true))
        assertNull(broken.refreshToken)
        closeAll()

        // Bozuk kayıt silindi; sağlam şifreleyiciyle de artık oturum yok
        val again = EncryptedTokenStore(newDataStore(), FakeCipher())
        assertNull(again.refreshToken)
    }

    @Test
    fun lazyReadWorksWithoutExplicitRestore() = runBlocking {
        file = folder.newFile("kilya_session.preferences_pb").also { it.delete() }
        EncryptedTokenStore(newDataStore(), FakeCipher()).save(TokenPair("access-1", "refresh-1"))
        closeAll()

        // Ağ katmanı restore() çağrılmadan da okuyabilmeli (OkHttp iş parçacığında)
        val store = EncryptedTokenStore(newDataStore(), FakeCipher())
        assertEquals("refresh-1", store.refreshToken)
    }

    private fun newDataStore(): DataStore<Preferences> {
        val scope = CoroutineScope(Dispatchers.IO + Job()).also { scopes += it }
        return PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
    }

    /** Aynı dosyaya ikinci DataStore açılmadan önce ilki kapatılmalı. */
    private suspend fun closeAll() {
        scopes.forEach { it.coroutineContext[Job]!!.cancelAndJoin() }
        scopes.clear()
    }

    /** Ters çevir + XOR; associated data eşleşmezse çözmez (AEAD gibi). */
    private class FakeCipher(private val failDecrypt: Boolean = false) : SecretCipher {
        override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray =
            associatedData.size.toByte().let { tag -> byteArrayOf(tag) + plaintext.reversedArray().map { (it.toInt() xor 0x5A).toByte() } }

        override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray {
            if (failDecrypt || ciphertext.first() != associatedData.size.toByte()) {
                throw GeneralSecurityException("çözülemedi")
            }
            return ciphertext.drop(1).map { (it.toInt() xor 0x5A).toByte() }.toByteArray().reversedArray()
        }
    }
}
