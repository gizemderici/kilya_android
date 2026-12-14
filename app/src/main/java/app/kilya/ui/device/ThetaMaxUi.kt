package app.kilya.ui.device

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.kilya.R
import app.kilya.data.device.DeviceManager
import app.kilya.data.fuzzy.ThetaMaxRepository
import app.kilya.data.tracking.TrackingController
import app.kilya.data.tracking.TrackingState
import app.kilya.domain.fuzzy.Direction
import app.kilya.domain.fuzzy.ThetaMaxTrials
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import app.kilya.domain.posture.IgnoreReason
import app.kilya.ui.components.KilyaMessageCard
import app.kilya.ui.components.KilyaPrimaryButton
import app.kilya.ui.components.KilyaScreenTitle
import app.kilya.ui.components.KilyaSecondaryButton
import app.kilya.ui.components.KilyaTopBar
import app.kilya.ui.components.MessageKind
import app.kilya.ui.components.userMessage
import app.kilya.ui.theme.InkMuted
import app.kilya.ui.theme.KilyaBlue
import app.kilya.ui.theme.Warning
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/*
 * Hareket aralığı (θmax) ölçümü (Ek C #40): fuzzy model açıyı kişinin o yönde
 * eğilebildiği en büyük açıya bölerek normalize eder. Kurulumda kalibrasyondan
 * sonra gelir, profilden yeniden açılır. Açılar izleme servisinin canlı
 * örneklerinden; ekran açılınca izleme çalışmıyorsa başlatılır.
 */

/** Cihazdan ölçüm geliyor mu. */
enum class LiveSignal { WAITING, NOT_CALIBRATED, OK }

data class ThetaMaxState(
    val setup: Boolean = false,
    val trials: ThetaMaxTrials = ThetaMaxTrials(),
    /** Ölçülen yön; ölçüm yoksa `null`. */
    val measuring: Direction? = null,
    /** O yöndeki anlık açı (o yöne eğilince pozitif). */
    val current: Double? = null,
    /** Bu denemedeki en büyük açı. */
    val peak: Double? = null,
    val signal: LiveSignal = LiveSignal.WAITING,
    /** Son deneme 10°'nin altında kaldı: muhtemelen tam eğilinmedi. */
    val lowTrial: Direction? = null,
    val saving: Boolean = false,
    val error: AppError? = null,
)

@HiltViewModel
class ThetaMaxViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val tracking: TrackingController,
    private val repository: ThetaMaxRepository,
    private val manager: DeviceManager,
) : ViewModel() {
    // Tip güvenli rota argümanı özellik adıyla saklanır (Route.ThetaMax.setup)
    private val _state = MutableStateFlow(ThetaMaxState(setup = savedStateHandle.get<Boolean>("setup") ?: false))
    val state: StateFlow<ThetaMaxState> = _state.asStateFlow()

    private val _exits = Channel<Unit>(Channel.BUFFERED)
    /** Kaydedildi ya da atlandı: kurulumda ana ekrana, profilden gelindiyse geri. */
    val exits: Flow<Unit> = _exits.receiveAsFlow()

    init {
        viewModelScope.launch {
            val stored = repository.thetaMax.first()
            _state.update { if (it.trials.trials.isEmpty()) it.copy(trials = ThetaMaxTrials.from(stored)) else it }
        }
        viewModelScope.launch {
            if (tracking.state.value !is TrackingState.Active) manager.startTracking()
        }
        viewModelScope.launch {
            tracking.live.collect { sample ->
                val angles = sample?.angles
                _state.update { s ->
                    when {
                        sample?.ignoreReason == IgnoreReason.NOT_CALIBRATED -> s.copy(signal = LiveSignal.NOT_CALIBRATED, current = null)
                        angles == null -> s.copy(signal = LiveSignal.WAITING, current = null)
                        s.measuring == null -> s.copy(signal = LiveSignal.OK, current = null)
                        else -> {
                            val deg = ThetaMaxTrials.directedAngle(s.measuring, angles)
                            s.copy(signal = LiveSignal.OK, current = deg, peak = maxOf(s.peak ?: deg, deg))
                        }
                    }
                }
            }
        }
    }

    fun start(direction: Direction) =
        _state.update { it.copy(measuring = direction, current = null, peak = null, lowTrial = null, error = null) }

    /** Denemeyi bitirir; o yöndeki en büyük açı kaydedilir. */
    fun finish() = _state.update { s ->
        val direction = s.measuring ?: return@update s
        val peak = s.peak ?: return@update s.copy(measuring = null, current = null)
        s.copy(
            trials = s.trials.add(direction, peak),
            measuring = null,
            current = null,
            peak = null,
            lowTrial = direction.takeIf { peak < ThetaMaxTrials.MIN_VALID_DEG },
        )
    }

    fun cancel() = _state.update { it.copy(measuring = null, current = null, peak = null) }

    fun save() {
        val s = _state.value
        if (!s.trials.complete || s.saving || s.measuring != null) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            when (val r = repository.save(s.trials.toThetaMax())) {
                is AppResult.Ok -> {
                    _state.update { it.copy(saving = false) }
                    _exits.send(Unit)
                }
                is AppResult.Err -> _state.update { it.copy(saving = false, error = r.error) }
            }
        }
    }

    /** Yalnızca kurulumda: kas haritası θmax ölçülene kadar boş kalır. */
    fun skip() {
        viewModelScope.launch { _exits.send(Unit) }
    }
}

@Composable
fun ThetaMaxScreen(onDone: () -> Unit, onBack: () -> Unit, viewModel: ThetaMaxViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(viewModel) { viewModel.exits.collect { done() } }
    ThetaMaxContent(state, viewModel::start, viewModel::finish, viewModel::cancel, viewModel::save, viewModel::skip, onBack)
}

@Composable
internal fun ThetaMaxContent(
    state: ThetaMaxState,
    onStart: (Direction) -> Unit,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        KilyaTopBar(onClose = if (state.setup) null else onBack)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column {
                KilyaScreenTitle(stringResource(R.string.theta_title))
                Text(stringResource(R.string.theta_subtitle), style = MaterialTheme.typography.bodyMedium, color = InkMuted)
            }
            KilyaMessageCard(title = stringResource(R.string.theta_info), message = "", kind = MessageKind.Empty)
            when (state.signal) {
                LiveSignal.NOT_CALIBRATED -> KilyaMessageCard(title = stringResource(R.string.theta_not_calibrated), message = "")
                LiveSignal.WAITING -> KilyaMessageCard(title = stringResource(R.string.theta_waiting), message = "", kind = MessageKind.Empty)
                LiveSignal.OK -> Unit
            }
            ThetaMaxTrials.DIRECTIONS.forEach { d ->
                DirectionCard(
                    direction = d,
                    state = state,
                    onStart = { onStart(d) },
                    onFinish = onFinish,
                    onCancel = onCancel,
                )
            }
            state.error?.let { KilyaMessageCard(title = it.userMessage(), message = "") }
            KilyaPrimaryButton(
                stringResource(if (state.setup) R.string.theta_save_continue else R.string.action_save),
                onClick = onSave,
                enabled = state.trials.complete && state.measuring == null,
                loading = state.saving,
            )
            if (!state.trials.complete) {
                Text(
                    stringResource(R.string.theta_incomplete),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkMuted,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }
            if (state.setup) {
                KilyaSecondaryButton(stringResource(R.string.theta_skip), onClick = onSkip, enabled = !state.saving)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private val Direction.label: Int
    get() = when (this) {
        Direction.FORWARD -> R.string.theta_forward
        Direction.BACKWARD -> R.string.theta_backward
        Direction.RIGHT -> R.string.theta_right
        Direction.LEFT -> R.string.theta_left
        Direction.NEUTRAL -> error("Nötr ölçülmez")
    }

private val Direction.hint: Int
    get() = when (this) {
        Direction.FORWARD -> R.string.theta_forward_hint
        Direction.BACKWARD -> R.string.theta_backward_hint
        Direction.RIGHT -> R.string.theta_right_hint
        Direction.LEFT -> R.string.theta_left_hint
        Direction.NEUTRAL -> error("Nötr ölçülmez")
    }

private fun deg(value: Double) = "${value.roundToInt()}°"

@Composable
private fun DirectionCard(
    direction: Direction,
    state: ThetaMaxState,
    onStart: () -> Unit,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
) {
    val active = state.measuring == direction
    val trials = state.trials.of(direction)
    // Ölçülen kart (Bitir düğmesiyle) ekranda kalsın: kullanıcı eğilirken kaydıramaz
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(active) { if (active) requester.bringIntoView() }
    Card(
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (active) BorderStroke(2.dp, KilyaBlue) else null,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(direction.label), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                    Text(
                        if (trials.isEmpty()) {
                            stringResource(R.string.theta_not_measured)
                        } else {
                            stringResource(R.string.theta_trials, trials.joinToString(" · ") { deg(it) })
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = InkMuted,
                    )
                }
                state.trials.value(direction)?.let {
                    Text(deg(it), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
            }
            if (state.lowTrial == direction) {
                Text(stringResource(R.string.theta_low_trial), style = MaterialTheme.typography.bodySmall, color = Warning)
            }
            if (active) {
                Text(stringResource(direction.hint), style = MaterialTheme.typography.bodyMedium)
                Text(
                    state.current?.let { deg(it) } ?: "—",
                    fontSize = 44.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = KilyaBlue,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                )
                Text(
                    stringResource(R.string.theta_peak, state.peak?.let { deg(it) } ?: "—"),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_cancel)) }
                    OutlinedButton(onClick = onFinish, enabled = state.peak != null, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.theta_finish))
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onStart,
                    enabled = state.measuring == null && state.signal == LiveSignal.OK && !state.saving,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(if (trials.isEmpty()) R.string.theta_measure else R.string.theta_measure_again))
                }
            }
        }
    }
}
