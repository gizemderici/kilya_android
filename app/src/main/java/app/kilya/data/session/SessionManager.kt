package app.kilya.data.session

import app.kilya.core.di.ApplicationScope
import app.kilya.data.remote.auth.SessionEvents
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.model.ProfileUpdate
import app.kilya.domain.model.User
import app.kilya.domain.repository.AuthRepository
import app.kilya.domain.repository.UserRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface Session {
    /** Açılışta henüz kontrol edilmedi. */
    data object Unknown : Session
    data object SignedOut : Session

    /**
     * [user] `null`: yerelde oturum var ama sunucuya ulaşılamadı (çevrimdışı).
     * Uygulama internetsiz de çalışır (Genel mimari, kural 2).
     */
    data class SignedIn(val user: User?) : Session
}

/**
 * Oturumun tek sahibi (İş 3.6). Açılışta token varsa `/me` ile doğrular; token
 * yenileme reddedilince ([SessionEvents]) `SignedOut`'a geçer, arayüz de bunu
 * görüp karşılama ekranına döner.
 */
@Singleton
class SessionManager @Inject constructor(
    private val auth: AuthRepository,
    private val users: UserRepository,
    private val deviceTimeZone: DeviceTimeZone,
    sessionEvents: SessionEvents,
    @ApplicationScope scope: CoroutineScope,
) {
    private val _session = MutableStateFlow<Session>(Session.Unknown)
    val session: StateFlow<Session> = _session.asStateFlow()

    init {
        scope.launch { sessionEvents.expired.collect { _session.value = Session.SignedOut } }
    }

    /** Oturumu sunucuyla doğrular (açılışta ve giriş/kayıttan sonra). */
    suspend fun refresh(): Session {
        val session = if (!auth.hasSession) {
            Session.SignedOut
        } else {
            when (val profile = users.getProfile()) {
                is AppResult.Ok -> Session.SignedIn(syncTimeZone(profile.value))
                // 401 + yenileme de reddedildi: token'lar zaten silindi
                is AppResult.Err -> if (profile.error == AppError.Unauthorized || !auth.hasSession) {
                    Session.SignedOut
                } else {
                    Session.SignedIn(null)
                }
            }
        }
        _session.value = session
        return session
    }

    /**
     * Telefonun saat dilimi sunucudakinden farklıysa günceller (İş 4.3): ilk girişte
     * ve saat dilimi değişince. Güncellenemezse (ağ) eski kullanıcı bilgisiyle devam;
     * bir sonraki doğrulamada yine denenir.
     */
    private suspend fun syncTimeZone(user: User): User {
        val current = deviceTimeZone.id()
        if (user.timezone == current) return user
        return when (val updated = users.updateProfile(ProfileUpdate(timezone = current))) {
            is AppResult.Ok -> updated.value
            is AppResult.Err -> user
        }
    }

    /**
     * Çıkış. Sunucuya bildirilemese de yerel token'lar silinir. Bekleyen duruş
     * verisini göndermeyi denemek Aşama 8'de buraya eklenecek.
     */
    suspend fun signOut() {
        auth.logout()
        _session.value = Session.SignedOut
    }

    /** Hesap silindi: token'lar depoda zaten silindi, sunucuya çıkış isteği gerekmez. */
    fun onAccountDeleted() {
        _session.value = Session.SignedOut
    }
}
