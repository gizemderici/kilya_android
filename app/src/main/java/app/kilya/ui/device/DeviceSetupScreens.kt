package app.kilya.ui.device

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kilya.R
import app.kilya.data.ble.BleEnvironment
import app.kilya.data.ble.BleReadiness
import app.kilya.data.ble.ScannedDevice
import app.kilya.ui.components.KilyaMessageCard
import app.kilya.ui.components.KilyaPrimaryButton
import app.kilya.ui.components.KilyaScreenTitle
import app.kilya.ui.components.KilyaTopBar
import app.kilya.ui.components.KilyaWordmark
import app.kilya.ui.components.MessageKind
import app.kilya.ui.components.userMessage
import app.kilya.ui.theme.InkMuted
import app.kilya.ui.theme.KilyaBlue
import app.kilya.ui.theme.Success
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import app.kilya.domain.model.Gender
import app.kilya.ui.components.CharacterGenderViewModel
import app.kilya.ui.components.SIDE_NEUTRAL
import app.kilya.ui.components.SideCharacter

/*
 * Cihaz kurulumu (Aşama 6): 06 cihaz bağlantısı ve 10 kalibrasyon. Mantık
 * DeviceSetupViewModels.kt'de. Tasarımdaki logo ve vücut görselleri yok (Ek C #30).
 */

// ---------------------------------------------------------------- 06 Cihaz bağlantısı

/**
 * Önce Bluetooth izni ve açık Bluetooth gerekir; eksikse izin ekranına gidilir,
 * dönünce arama kaldığı yerden başlar.
 */
@Composable
fun DeviceConnectScreen(
    onNeedPermissions: () -> Unit,
    onPaired: () -> Unit,
    onClose: (() -> Unit)?,
    viewModel: DeviceConnectViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val environment = remember { BleEnvironment(context.applicationContext) }
    var waitingForPermission by rememberSaveable { mutableStateOf(false) }
    val paired by rememberUpdatedState(onPaired)

    LaunchedEffect(viewModel) { viewModel.paired.collect { paired() } }
    LifecycleResumeEffect(waitingForPermission) {
        if (waitingForPermission && environment.readiness(permanentlyDenied = false) == BleReadiness.READY) {
            waitingForPermission = false
            viewModel.scan()
        }
        onPauseOrDispose { }
    }
    val find = {
        if (environment.readiness(permanentlyDenied = false) == BleReadiness.READY) {
            viewModel.scan()
        } else {
            waitingForPermission = true
            onNeedPermissions()
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        KilyaTopBar(onClose = onClose, showWordmark = false)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(40.dp))
            KilyaWordmark(fontSize = 40.sp)
            Spacer(Modifier.height(32.dp))
            KilyaScreenTitle(stringResource(R.string.device_connect_title))
            Text(
                stringResource(R.string.device_connect_body),
                style = MaterialTheme.typography.bodyMedium,
                color = InkMuted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            state.problem?.let { ConnectProblemCard(it) }
            if (state.found.isNotEmpty()) {
                Text(stringResource(R.string.device_found_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.device_found_hint), style = MaterialTheme.typography.bodySmall, color = InkMuted, modifier = Modifier.fillMaxWidth())
                state.found.forEach { d -> FoundDevice(d, connecting = state.connecting == d.address, enabled = state.connecting == null) { viewModel.connect(d) } }
            }
            when {
                state.scanning -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = KilyaBlue)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.device_scanning), style = MaterialTheme.typography.bodyMedium)
                }
                state.connecting == null -> KilyaPrimaryButton(
                    text = stringResource(if (state.problem != null || state.found.isNotEmpty()) R.string.device_try_again else R.string.device_find),
                    onClick = find,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ConnectProblemCard(problem: ConnectProblem) {
    val text = when (problem) {
        ConnectProblem.NotFound -> stringResource(R.string.device_not_found)
        ConnectProblem.TakenByOther -> stringResource(R.string.device_taken)
        is ConnectProblem.Ble -> stringResource(R.string.device_connect_failed)
        is ConnectProblem.App -> problem.error.userMessage()
    }
    KilyaMessageCard(title = text, message = "", kind = if (problem == ConnectProblem.NotFound) MessageKind.Empty else MessageKind.Error)
}

@Composable
private fun FoundDevice(device: ScannedDevice, connecting: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_bluetooth_searching), contentDescription = null, tint = KilyaBlue)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(device.name ?: device.address, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (connecting) stringResource(R.string.device_connecting) else stringResource(R.string.device_signal, device.rssi),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkMuted,
                )
            }
            if (connecting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = KilyaBlue)
        }
    }
}

// ---------------------------------------------------------------- 10 Kalibrasyon

@Composable
fun CalibrationScreen(
    onThetaMax: () -> Unit,
    onBack: () -> Unit,
    viewModel: CalibrationViewModel = hiltViewModel(),
    characterGender: CharacterGenderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val gender by characterGender.gender.collectAsStateWithLifecycle()
    val thetaMax by rememberUpdatedState(onThetaMax)
    val back by rememberUpdatedState(onBack)
    LaunchedEffect(viewModel) {
        viewModel.exits.collect { if (it == CalibrationExit.THETA_MAX) thetaMax() else back() }
    }
    // Android 13+: izleme başlamadan kalıcı bildirim izni; verilmese de izleme çalışır
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.finish()
    }
    val finish = {
        if (state.setup && Build.VERSION.SDK_INT >= 33) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.finish()
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        KilyaTopBar(onClose = if (state.setup) null else onBack)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column {
                KilyaScreenTitle(stringResource(R.string.title_calibration))
                Text(stringResource(R.string.calibration_subtitle), style = MaterialTheme.typography.bodyMedium, color = InkMuted)
            }
            KilyaMessageCard(title = stringResource(R.string.calibration_info), message = "", kind = MessageKind.Empty)
            Steps(gender)
            state.problem?.let { KilyaMessageCard(title = calibrationProblemText(it), message = "", kind = MessageKind.Error) }
            if (state.resetDone) {
                KilyaMessageCard(title = stringResource(R.string.calibration_reset_done), message = "", kind = MessageKind.Empty)
            }
            when (state.phase) {
                CalibrationPhase.IDLE -> KilyaPrimaryButton(stringResource(R.string.calibration_start), onClick = viewModel::start)
                CalibrationPhase.RUNNING, CalibrationPhase.SAVING -> {
                    val description = stringResource(R.string.calibration_progress_cd, state.percent)
                    Text(
                        stringResource(if (state.phase == CalibrationPhase.RUNNING) R.string.calibration_running else R.string.calibration_saving),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center,
                    )
                    LinearProgressIndicator(
                        progress = { state.percent / 100f },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(MaterialTheme.shapes.small).semantics { contentDescription = description },
                        color = KilyaBlue,
                        drawStopIndicator = {},
                    )
                }
                CalibrationPhase.DONE -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, tint = Success)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(stringResource(R.string.calibration_done), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.calibration_done_body), style = MaterialTheme.typography.bodySmall, color = InkMuted)
                        }
                    }
                    KilyaPrimaryButton(stringResource(R.string.action_continue), onClick = finish)
                }
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        state.lastCalibratedAt?.let { stringResource(R.string.calibration_last, formatDate(it)) }
                            ?: stringResource(R.string.calibration_never),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.phase == CalibrationPhase.IDLE) {
                        TextButton(onClick = viewModel::reset) { Text(stringResource(R.string.calibration_reset)) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun Steps(gender: Gender?) {
    val steps = listOf(
        R.string.calibration_step1_title to R.string.calibration_step1_body,
        R.string.calibration_step2_title to R.string.calibration_step2_body,
        R.string.calibration_step3_title to R.string.calibration_step3_body,
        R.string.calibration_step4_title to R.string.calibration_step4_body,
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        // Tasarımdaki gibi: solda referans duruş (dik karakter), sağda adımlar
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            SideCharacter(gender, frame = SIDE_NEUTRAL, modifier = Modifier.weight(0.38f).height(220.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(0.62f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            steps.forEachIndexed { i, (title, body) ->
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        "${i + 1}",
                        style = MaterialTheme.typography.labelLarge,
                        color = Success,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.size(28.dp).clip(CircleShape).padding(top = 4.dp),
                    )
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(body), style = MaterialTheme.typography.bodySmall, color = InkMuted)
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun calibrationProblemText(problem: CalibrationProblem): String = when (problem) {
    CalibrationProblem.Moving -> stringResource(R.string.calibration_error_moving)
    CalibrationProblem.Busy -> stringResource(R.string.calibration_error_busy)
    CalibrationProblem.SensorError -> stringResource(R.string.calibration_error_sensor)
    CalibrationProblem.NotConnected -> stringResource(R.string.calibration_error_not_connected)
    CalibrationProblem.NoDevice -> stringResource(R.string.calibration_error_no_device)
    CalibrationProblem.Timeout -> stringResource(R.string.calibration_error_timeout)
    is CalibrationProblem.DeviceStatusError -> stringResource(R.string.calibration_error_status, problem.raw)
    is CalibrationProblem.Save -> stringResource(R.string.calibration_error_save) + " " + problem.error.userMessage()
}

private fun formatDate(at: Instant): String =
    DateTimeFormatter.ofPattern("d MMMM yyyy HH:mm", Locale.forLanguageTag("tr")).format(at.atZone(ZoneId.systemDefault()))
