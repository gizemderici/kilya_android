package app.kilya.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
) : ViewModel() {

    val startRoute: StateFlow<Route?> = flow {
        emit(startPointFor(statusSource.current()).toRoute())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
}
