package app.kilya.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import app.kilya.domain.model.OnboardingStatusSource
import app.kilya.domain.model.startPointFor
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

/** Açılışta hangi ekrandan başlanacağını bir kez hesaplar; `null` = hâlâ hesaplanıyor. */
@HiltViewModel
class AppStartViewModel @Inject constructor(
    statusSource: OnboardingStatusSource,
    sessionManager: SessionManager,
) : ViewModel() {

    /** Oturum düşerse (refresh token reddedildi) arayüz karşılama ekranına döner (İş 3.6). */
    val session: StateFlow<Session> = sessionManager.session

    val startRoute: StateFlow<Route?> = flow {
        emit(startPointFor(statusSource.current()).toRoute())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}
