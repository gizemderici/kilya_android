package app.kilya.data.remote.auth

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Ağ katmanının oturum düştüğünü bildirdiği yer. */
fun interface SessionExpiredListener {
    fun onSessionExpired()
}

/**
 * Token yenileme reddedildiğinde (refresh token geçersiz, iptal edilmiş ya da
 * süresi dolmuş) yayın yapar. Oturum yönetimi (İş 3.6) bunu dinleyip
 * kullanıcıyı giriş ekranına götürür.
 */
@Singleton
class SessionEvents @Inject constructor() : SessionExpiredListener {
    private val _expired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val expired: SharedFlow<Unit> = _expired.asSharedFlow()

    override fun onSessionExpired() {
        _expired.tryEmit(Unit)
    }
}
