package app.kilya.ui.profile

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.kilya.R
import app.kilya.data.session.Session
import app.kilya.data.session.SessionManager
import app.kilya.ui.navigation.PlaceholderAction
import app.kilya.ui.navigation.PlaceholderScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class AccountViewModel @Inject constructor(private val session: SessionManager) : ViewModel() {

    /** Bilinmiyorsa (çevrimdışı) anonim sayılır: uyarı göstermek, veri kaybettirmekten iyidir. */
    val isAnonymous: StateFlow<Boolean> = session.session
        .map { (it as? Session.SignedIn)?.user?.isAnonymous ?: true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun signOut(onDone: () -> Unit) {
        viewModelScope.launch {
            session.signOut()
            onDone()
        }
    }
}

/**
 * Geçici profil ekranı (gerçeği Aşama 10). Şimdilik yalnızca hesap işlemleri:
 * anonim kullanıcı için "Hesap oluştur" (İş 3.7) ve çıkış. Anonim kullanıcı çıkış
 * yaparsa hesabı geri alınamaz; önce uyarı gösterilir (İş 3.6).
 */
@Composable
fun ProfilePlaceholder(
    onCreateAccount: () -> Unit,
    onSignedOut: () -> Unit,
    viewModel: AccountViewModel = hiltViewModel(),
) {
    val anonymous by viewModel.isAnonymous.collectAsStateWithLifecycle()
    var confirmAnonymousSignOut by rememberSaveable { mutableStateOf(false) }

    PlaceholderScreen(
        title = R.string.title_profile,
        actions = buildList {
            if (anonymous) add(PlaceholderAction(R.string.upgrade_title, onCreateAccount))
            add(
                PlaceholderAction(R.string.action_sign_out) {
                    if (anonymous) confirmAnonymousSignOut = true else viewModel.signOut(onSignedOut)
                },
            )
        },
    )

    if (confirmAnonymousSignOut) {
        AlertDialog(
            onDismissRequest = { confirmAnonymousSignOut = false },
            title = { Text(stringResource(R.string.anonymous_sign_out_title)) },
            text = { Text(stringResource(R.string.anonymous_sign_out_body), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { confirmAnonymousSignOut = false; onCreateAccount() }) {
                    Text(stringResource(R.string.upgrade_title))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmAnonymousSignOut = false; viewModel.signOut(onSignedOut) }) {
                    Text(stringResource(R.string.anonymous_sign_out_anyway), color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
}
