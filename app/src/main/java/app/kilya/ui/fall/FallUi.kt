package app.kilya.ui.fall

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.kilya.R
import app.kilya.data.fall.FallPreferences
import app.kilya.data.fall.FallRecorder
import app.kilya.data.fall.FallStore
import app.kilya.data.fall.LocalFall
import app.kilya.domain.model.AppClock
import app.kilya.domain.model.FallStatus
import app.kilya.ui.theme.ErrorContainer
import app.kilya.ui.theme.InkMuted
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/*
 * Düşme algılama arayüzü (Aşama 13): ana ekranda yanıtlanmamış olay kartı, profilde
 * aç/kapa. Bildirim kaçırılsa da kullanıcı ana ekrandan yanıtlayabilir.
 */

/** Ana ekran: son 24 saatte yanıtlanmamış en yeni olay. */
@HiltViewModel
class FallPromptViewModel @Inject constructor(
    store: FallStore,
    private val recorder: FallRecorder,
    clock: AppClock,
) : ViewModel() {
    val pending: StateFlow<LocalFall?> = store.observeUnanswered(clock.now().minus(PROMPT_WINDOW))
        .map { it.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun answer(event: LocalFall, status: FallStatus) {
        viewModelScope.launch { recorder.answer(event.clientEventId, status) }
    }

    private companion object {
        val PROMPT_WINDOW: Duration = Duration.ofHours(24)
    }
}

@Composable
fun FallPrompt(viewModel: FallPromptViewModel = hiltViewModel()) {
    val event by viewModel.pending.collectAsStateWithLifecycle()
    event?.let { FallPromptCard(it) { status -> viewModel.answer(it, status) } }
}

@Composable
internal fun FallPromptCard(event: LocalFall, onAnswer: (FallStatus) -> Unit) {
    val time = DateTimeFormatter.ofPattern("HH:mm").format(event.occurredAt.atZone(ZoneId.systemDefault()))
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = ErrorContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.fall_prompt_title, time),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.fall_prompt_body), style = MaterialTheme.typography.bodySmall, color = InkMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onAnswer(FallStatus.DISMISSED) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.fall_answer_no))
                }
                Button(onClick = { onAnswer(FallStatus.CONFIRMED) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.fall_answer_yes))
                }
            }
        }
    }
}

/** Profil: deneysel algılamayı aç/kapa. */
@HiltViewModel
class FallSettingsViewModel @Inject constructor(private val preferences: FallPreferences) : ViewModel() {
    val enabled: StateFlow<Boolean> = preferences.enabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setEnabled(on: Boolean) {
        viewModelScope.launch { preferences.setEnabled(on) }
    }
}

/** Açarken uyarı penceresi: tıbbi cihaz değil, acil durum çözümü yerine geçmez. */
@Composable
fun FallDetectionSetting(viewModel: FallSettingsViewModel = hiltViewModel()) {
    val enabled by viewModel.enabled.collectAsStateWithLifecycle()
    var confirming by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.fall_setting), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.fall_setting_body), style = MaterialTheme.typography.bodySmall, color = InkMuted)
        }
        Switch(checked = enabled, onCheckedChange = { on -> if (on) confirming = true else viewModel.setEnabled(false) })
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.fall_confirm_title)) },
            text = { Text(stringResource(R.string.fall_confirm_body), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { confirming = false; viewModel.setEnabled(true) }) { Text(stringResource(R.string.fall_confirm_action)) }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
