package app.kilya.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.kilya.data.device.DeviceManager
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import app.kilya.domain.model.OnboardingStatusSource
import app.kilya.domain.model.StartPoint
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
    devices: DeviceManager,
) : ViewModel() {

    /** Oturum düşerse (refresh token reddedildi) arayüz karşılama ekranına döner (İş 3.6). */
    val session: StateFlow<Session> = sessionManager.session

    val startRoute: StateFlow<Route?> = flow {
        val start = startPointFor(statusSource.current())
        emit(start.toRoute())
        // Kurulum tamamsa izleme sürer (İş 6.6); kullanıcı durdurduysa durur (İş 7.5)
        if (start == StartPoint.Home) devices.resumeTracking()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}
