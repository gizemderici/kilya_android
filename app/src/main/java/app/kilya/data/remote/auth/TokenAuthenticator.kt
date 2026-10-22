package app.kilya.data.remote.auth

import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import timber.log.Timber

/** Refresh token'la yeni çift alan çağrının sonucu. */
sealed interface RefreshResult {
    data class Success(val pair: TokenPair) : RefreshResult

    /** Sunucu reddetti (401/400/403): refresh token geçersiz, oturum bitti. */
    data object Rejected : RefreshResult

    /** Ağ hatası, 429 ya da 5xx: oturum hâlâ geçerli olabilir, çıkış yapılmaz. */
    data object TransientFailure : RefreshResult
}

fun interface TokenRefresher {
    suspend fun refresh(refreshToken: String): RefreshResult
}

/**
 * 401 alan isteği bir kez token yenileyip tekrarlar (OkHttp `Authenticator`).
 *
 * - Refresh token tek kullanımlık: aynısı iki kez gönderilirse sunucu bunu
 *   çalıntı sayar ve **tüm oturumları kapatır**. Bu yüzden yenileme tek bir
 *   kilit altında yapılır; kilidi bekleyen istekler, token zaten yenilendiyse
 *   tekrar yenilemeden yeni token'la devam eder.
 * - Yeni çift **önce kaydedilir**, sonra istek tekrarlanır.
 * - Yenileme reddedilirse token'lar silinir ve [SessionExpiredListener] çağrılır.
 *   Geçici hatada (ağ, 5xx) oturum korunur, istek 401 olarak döner.
 * - Sonsuz döngü koruması: aynı istek zinciri ikinci kez 401 alırsa vazgeçilir.
 *
 * OkHttp bu metodu kendi iş parçacığında çağırır; ana iş parçacığını bloklamaz.
 */
class TokenAuthenticator(
    private val tokenStore: TokenStore,
    private val refresher: TokenRefresher,
    private val sessionListener: SessionExpiredListener,
) : Authenticator {

    private val lock = Any()

    override fun authenticate(route: Route?, response: Response): Request? {
        val failedRequest = response.request
        // Herkese açık uç noktanın 401'i (ör. yanlış parolayla giriş) oturumla ilgili değil
        if (failedRequest.isPublicAuthEndpoint()) return null
        // Başlık olmayabilir: uygulama yeniden açılınca access token yoktur (yalnızca
        // diskteki refresh token); bu istek de yenilemeyi tetiklemeli
        val sentAuthorization = failedRequest.header(AuthInterceptor.AUTHORIZATION)
        if (response.priorResponseCount() >= 1) {
            Timber.w("Yenilemeden sonra yine 401; vazgeçiliyor")
            return null
        }

        synchronized(lock) {
            val current = tokenStore.accessToken
            if (current != null && "Bearer $current" != sentAuthorization) {
                // Kilidi beklerken başka bir istek token'ı yeniledi
                return failedRequest.withBearer(current)
            }

            // Token yok: oturum başka bir istekte zaten kapatıldı (olay bir kez yayınlandı)
            val refreshToken = tokenStore.refreshToken ?: return null

            return when (val result = runBlocking { refresher.refresh(refreshToken) }) {
                is RefreshResult.Success -> {
                    runBlocking { tokenStore.save(result.pair) }
                    failedRequest.withBearer(result.pair.accessToken)
                }
                RefreshResult.Rejected -> {
                    Timber.i("Refresh token reddedildi; oturum kapanıyor")
                    expireSession()
                    null
                }
                RefreshResult.TransientFailure -> null
            }
        }
    }

    private fun expireSession() {
        runBlocking { tokenStore.clear() }
        sessionListener.onSessionExpired()
    }

    private fun Response.priorResponseCount(): Int =
        generateSequence(priorResponse) { it.priorResponse }.count()
}
