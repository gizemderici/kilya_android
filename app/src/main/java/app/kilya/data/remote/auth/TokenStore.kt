package app.kilya.data.remote.auth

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
