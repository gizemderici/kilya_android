package app.kilya.data.remote.auth

/** Testler için yalnızca bellekte tutan depo. Uygulama [EncryptedTokenStore] kullanır. */
class InMemoryTokenStore : TokenStore {
    @Volatile private var pair: TokenPair? = null
    @Volatile private var restoredRefresh: String? = null

    override val accessToken: String? get() = pair?.accessToken
    override val refreshToken: String? get() = pair?.refreshToken ?: restoredRefresh

    override suspend fun save(pair: TokenPair) {
        this.pair = pair
        restoredRefresh = null
    }

    override suspend fun clear() {
        pair = null
        restoredRefresh = null
    }

    /** Uygulama yeniden açılmış gibi: yalnızca refresh token kalır, access token bellekteydi. */
    fun simulateRestart() {
        restoredRefresh = pair?.refreshToken ?: restoredRefresh
        pair = null
    }
}
