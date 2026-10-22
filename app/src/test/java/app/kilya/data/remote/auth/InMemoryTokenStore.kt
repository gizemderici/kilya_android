package app.kilya.data.remote.auth

/** Testler için yalnızca bellekte tutan depo. Uygulama [EncryptedTokenStore] kullanır. */
class InMemoryTokenStore : TokenStore {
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
