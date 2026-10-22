package app.kilya.data.remote.auth

import javax.inject.Inject
import javax.inject.Singleton

/** Sunucunun verdiği token çifti. */
data class TokenPair(val accessToken: String, val refreshToken: String)

/**
 * Oturum token'larının deposu. Okumalar ağ katmanında her istekte yapıldığı
 * için anlık (bellekten); yazmalar diske gidebileceği için `suspend`.
 *
 * Kural: yeni çift **önce kaydedilir**, sonra kullanılır. Eski refresh token
 * yenisi kaydedilmeden silinmez; arada uygulama kapanırsa kullanıcı gereksiz
 * yere çıkış yapmış olur (MOBIL-SOZLESME §2).
 */
interface TokenStore {
    val accessToken: String?
    val refreshToken: String?

    suspend fun save(pair: TokenPair)

    suspend fun clear()
}

/**
 * Geçici: yalnızca bellekte tutar, uygulama kapanınca oturum düşer. İş 2.3'te
 * refresh token'ı şifreli depoda saklayan uygulamayla değişecek.
 */
@Singleton
class InMemoryTokenStore @Inject constructor() : TokenStore {
    @Volatile private var pair: TokenPair? = null

    override val accessToken: String? get() = pair?.accessToken
    override val refreshToken: String? get() = pair?.refreshToken

    override suspend fun save(pair: TokenPair) {
        this.pair = pair
    }

    override suspend fun clear() {
        pair = null
    }
}
