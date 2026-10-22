package app.kilya.data.remote.auth

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.util.Base64
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import timber.log.Timber

/**
 * | Token   | Nerede |
 * |---------|--------|
 * | Access  | Yalnızca bellekte |
 * | Refresh | DataStore'da, [SecretCipher] ile şifreli |
 *
 * Uygulama yeniden açılınca refresh token diskten okunur; access token yoktur,
 * ilk korumalı istek 401 alır ve [TokenAuthenticator] yenisini alır.
 *
 * Şifre çözülemezse (Keystore anahtarı kaybolmuş, veri bozuk) uygulama çökmez:
 * kayıt silinir ve oturum yokmuş gibi davranılır, kullanıcı yeniden giriş yapar.
 */
class EncryptedTokenStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: SecretCipher,
) : TokenStore {

    @Volatile private var memoryAccess: String? = null
    @Volatile private var memoryRefresh: String? = null
    @Volatile private var loaded = false
    private val loadLock = Any()

    override val accessToken: String?
        get() = memoryAccess

    /**
     * İlk erişimde diskten okunur (bloklayarak). Ağ katmanı bunu OkHttp'nin iş
     * parçacığında çağırır; arayüz tarafı açılışta [restore] ile önceden yüklemeli.
     */
    override val refreshToken: String?
        get() {
            ensureLoaded()
            return memoryRefresh
        }

    /** Açılışta arka planda çağrılır; refresh token'ı belleğe alır. */
    suspend fun restore() {
        if (loaded) return
        val stored = dataStore.data.first()[REFRESH_KEY]
        val token = stored?.let { decryptOrNull(it) }
        val applied = synchronized(loadLock) {
            if (loaded) {
                false // bu arada save/clear çalıştı; onların değeri geçerli
            } else {
                memoryRefresh = token
                loaded = true
                true
            }
        }
        if (applied && stored != null && token == null) {
            // Yalnızca okuduğumuz bozuk değer hâlâ duruyorsa sil
            dataStore.edit { if (it[REFRESH_KEY] == stored) it.remove(REFRESH_KEY) }
        }
    }

    override suspend fun save(pair: TokenPair) {
        val encrypted = cipher.encrypt(pair.refreshToken.toByteArray(Charsets.UTF_8), ASSOCIATED_DATA)
        // Önce diske yaz: arada uygulama kapanırsa yeni (geçerli) token kalsın
        dataStore.edit { it[REFRESH_KEY] = Base64.getEncoder().encodeToString(encrypted) }
        synchronized(loadLock) {
            memoryAccess = pair.accessToken
            memoryRefresh = pair.refreshToken
            loaded = true
        }
    }

    override suspend fun clear() {
        synchronized(loadLock) {
            memoryAccess = null
            memoryRefresh = null
            loaded = true
        }
        dataStore.edit { it.remove(REFRESH_KEY) }
    }

    private fun ensureLoaded() {
        if (!loaded) runBlocking { restore() }
    }

    private fun decryptOrNull(stored: String): String? = try {
        cipher.decrypt(Base64.getDecoder().decode(stored), ASSOCIATED_DATA).toString(Charsets.UTF_8)
    } catch (e: Exception) {
        // Değerin kendisi asla loglanmaz
        Timber.w("Kayıtlı refresh token çözülemedi (%s); oturum sıfırlanıyor", e.javaClass.simpleName)
        null
    }

    private companion object {
        val REFRESH_KEY = stringPreferencesKey("refresh_token_enc")
        val ASSOCIATED_DATA = "kilya.refresh_token.v1".toByteArray(Charsets.UTF_8)
    }
}
