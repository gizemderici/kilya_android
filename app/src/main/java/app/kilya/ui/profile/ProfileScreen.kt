package app.kilya.ui.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kilya.BuildConfig
import app.kilya.R
import app.kilya.data.fall.FallFeature
import app.kilya.ui.fall.FallDetectionSetting
import app.kilya.domain.model.ConsentType
import app.kilya.domain.model.GoalType
import app.kilya.domain.model.VibrationMode
import app.kilya.domain.model.ProfileRules
import app.kilya.ui.auth.text
import app.kilya.ui.components.KilyaMessageCard
import app.kilya.ui.components.durationText
import app.kilya.ui.components.KilyaScreenTitle
import app.kilya.ui.components.KilyaTextField
import app.kilya.ui.components.KilyaWordmark
import app.kilya.ui.components.MessageKind
import app.kilya.ui.components.userMessage
import app.kilya.ui.onboarding.label
import app.kilya.ui.onboarding.text
import app.kilya.ui.theme.InkMuted
import java.time.LocalDate
import kotlinx.coroutines.launch
import kotlin.math.abs
import app.kilya.ui.components.GenderSelector
import app.kilya.ui.components.label

/*
 * Profil (İş 10.3, tasarım 12). Cihaz yönetimi (İş 6.5) ve uyarı ayarları
 * (Aşama 11) o aşamalarda eklenecek; tasarımdaki hatırlatma/sessiz saat/ses
 * anahtarları da Aşama 11'e bağlı.
 */

data class ProfileNav(
    val onCreateAccount: () -> Unit,
    val onEditGoals: () -> Unit,
    /** Çıkış ya da hesap silme sonrası: karşılama ekranı, yığın temizlenir. */
    val onSignedOut: () -> Unit,
    /** Cihaz yokken ya da eşleştirme kaldırılınca (İş 6.5). */
    val onConnectDevice: () -> Unit,
    val onCalibrate: () -> Unit,
    /** Hareket aralığı (θmax, Ek C #40). */
    val onThetaMax: () -> Unit = {},
)

@Composable
fun ProfileScreen(nav: ProfileNav, viewModel: ProfileViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val currentNav by rememberUpdatedState(nav)
    // Hedef düzenlemeden geri dönünce özet güncel olsun
    LifecycleResumeEffect(Unit) {
        viewModel.refreshGoals()
        onPauseOrDispose { }
    }

    var editing by rememberSaveable { mutableStateOf<ProfileField?>(null) }
    var changingPassword by rememberSaveable { mutableStateOf(false) }
    var confirmRevokeHealth by rememberSaveable { mutableStateOf(false) }
    var deleteStep by rememberSaveable { mutableIntStateOf(0) }
    var confirmAnonymousSignOut by rememberSaveable { mutableStateOf(false) }
    var renamingDevice by rememberSaveable { mutableStateOf(false) }
    var choosingGender by rememberSaveable { mutableStateOf(false) }
    var editingDeviceSettings by rememberSaveable { mutableStateOf(false) }
    var confirmUnpair by rememberSaveable { mutableStateOf(false) }
    var editingHold by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.exits.collect {
            if (it == ProfileExit.DEVICE_REMOVED) currentNav.onConnectDevice() else currentNav.onSignedOut()
        }
    }

    val createFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        viewModel.writeExport(context.contentResolver, uri)
    }
    LaunchedEffect(state.exportJson) {
        if (state.exportJson != null) createFile.launch("kilya-verilerim-${LocalDate.now()}.json")
    }

    val noticeText = state.notice?.let {
        stringResource(
            when (it) {
                ProfileNotice.SAVED -> R.string.profile_saved
                ProfileNotice.PASSWORD_CHANGED -> R.string.profile_password_changed
                ProfileNotice.EXPORTED -> R.string.profile_exported
            },
        )
    }
    LaunchedEffect(noticeText) {
        if (noticeText != null) {
            snackbar.showSnackbar(noticeText)
            viewModel.dismissNotice()
        }
    }

    val user = state.user
    val anonymous = user?.isAnonymous ?: true

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            KilyaWordmark()
            Column {
                KilyaScreenTitle(stringResource(R.string.title_profile))
                Text(stringResource(R.string.profile_subtitle), style = MaterialTheme.typography.bodyMedium, color = InkMuted)
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let {
                KilyaMessageCard(title = stringResource(R.string.profile_error), message = it.userMessage(), kind = MessageKind.Error)
            }

            // Kimlik
            Section {
                if (anonymous) {
                    Text(stringResource(R.string.profile_anonymous), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.profile_anonymous_body), style = MaterialTheme.typography.bodySmall, color = InkMuted)
                    TextButton(onClick = nav.onCreateAccount) { Text(stringResource(R.string.upgrade_title)) }
                } else {
                    val (title, subtitle) = identityLines(user?.displayName, user?.email)
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = InkMuted) }
                }
            }

            // Kişisel bilgiler
            SectionTitle(R.string.profile_section_info)
            Section {
                val notSet = stringResource(R.string.profile_not_set)
                InfoRow(R.string.profile_name, user?.displayName ?: notSet) { editing = ProfileField.NAME }
                Divider()
                InfoRow(R.string.profile_birth_year, user?.birthYear?.toString() ?: notSet) { editing = ProfileField.BIRTH_YEAR }
                Divider()
                InfoRow(R.string.profile_height, user?.heightCm?.let { stringResource(R.string.profile_cm, it) } ?: notSet) { editing = ProfileField.HEIGHT }
                Divider()
                InfoRow(R.string.profile_weight, user?.weightKg?.let { stringResource(R.string.profile_kg, it) } ?: notSet) { editing = ProfileField.WEIGHT }
                Divider()
                InfoRow(R.string.gender_label, user?.gender?.let { stringResource(it.label) } ?: notSet) { choosingGender = true }
                Divider()
                InfoRow(R.string.profile_timezone, user?.timezone.orEmpty(), note = stringResource(R.string.profile_timezone_note))
            }

            // Hedefler
            SectionTitle(R.string.profile_section_goals)
            Section {
                val goals = state.goals
                val names = if (goals.isEmpty()) stringResource(R.string.profile_goals_none) else goals.map { stringResource(it.type.label) }.joinToString(", ")
                val daily = goals.firstOrNull { it.type == GoalType.POSTURE }?.dailyTargetMinutes
                val note = listOfNotNull(names, daily?.let { stringResource(R.string.profile_goal_daily, durationText(it)) }).joinToString(" · ")
                InfoRow(R.string.profile_goals_edit, "", note = note, onClick = nav.onEditGoals)
            }

            // Cihaz (İş 6.2, 6.5)
            SectionTitle(R.string.profile_section_device)
            Section {
                val device = state.device
                if (device == null) {
                    InfoRow(R.string.profile_device_connect, "", note = stringResource(R.string.profile_device_none), onClick = nav.onConnectDevice)
                } else {
                    InfoRow(R.string.profile_device_name, device.name) { renamingDevice = true }
                    Divider()
                    InfoRow(R.string.profile_device_firmware, device.firmwareVersion.orEmpty())
                    state.deviceSettings?.let { s ->
                        Divider()
                        InfoRow(
                            R.string.profile_device_settings,
                            "",
                            note = stringResource(R.string.profile_threshold) + ": " +
                                stringResource(R.string.profile_threshold_value, s.angleThresholdDeg.toInt()) + " · " +
                                stringResource(R.string.profile_period) + ": " +
                                stringResource(R.string.profile_period_value, s.streamPeriodMs),
                        ) { editingDeviceSettings = true }
                    }
                    Divider()
                    InfoRow(R.string.profile_device_calibrate, "", onClick = nav.onCalibrate)
                    Divider()
                    InfoRow(R.string.profile_device_theta, "", note = stringResource(R.string.profile_device_theta_body), onClick = nav.onThetaMax)
                    Divider()
                    InfoRow(R.string.profile_device_unpair, "", danger = true) { confirmUnpair = true }
                }
            }

            // Uyarılar (İş 11.1)
            state.deviceSettings?.let { s ->
                SectionTitle(R.string.alert_section)
                Section {
                    // Cihazda titreşim motoru yok: uyarıyı telefon verir (titreşim + bildirim)
                    SwitchRow(R.string.alert_enabled, R.string.alert_enabled_body, s.vibrationMode != VibrationMode.OFF, !state.busy) { on ->
                        viewModel.saveAlertSettings(if (on) VibrationMode.SOFT else VibrationMode.OFF, s.holdSeconds)
                    }
                    Divider()
                    InfoRow(
                        R.string.alert_hold,
                        stringResource(R.string.alert_hold_value, s.holdSeconds),
                        note = stringResource(R.string.alert_hold_body),
                    ) { editingHold = true }
                    Divider()
                    SwitchRow(R.string.alert_quiet, R.string.alert_quiet_body, state.nightQuiet, true, viewModel::setNightQuiet)
                    if (s.vibrationMode != VibrationMode.OFF) {
                        Divider()
                        InfoRow(R.string.alert_test, "", onClick = viewModel::testAlert)
                    }
                }
            }

            // Arka planda çalışma (İş 7.5): yalnızca cihaz varken anlamlı
            if (state.device != null) {
                SectionTitle(R.string.background_section)
                Section { BackgroundStatus() }
                // Düşme algılama (Aşama 13): şimdilik sunulmuyor
                if (FallFeature.AVAILABLE) {
                    SectionTitle(R.string.fall_section)
                    Section { FallDetectionSetting() }
                }
            }

            // Onaylar
            SectionTitle(R.string.profile_section_consents)
            Section {
                SwitchRow(R.string.profile_consent_health, R.string.profile_consent_health_body, state.healthConsent, !state.busy) { on ->
                    if (on) viewModel.setConsent(ConsentType.HEALTH_DATA, true) else confirmRevokeHealth = true
                }
                Divider()
                SwitchRow(R.string.profile_consent_research, R.string.profile_consent_research_body, state.researchConsent, !state.busy) { on ->
                    viewModel.setConsent(ConsentType.RESEARCH_SHARING, on)
                }
            }

            // Hesap
            SectionTitle(R.string.profile_section_account)
            Section {
                if (user?.hasPassword == true) {
                    InfoRow(R.string.profile_change_password, "", note = stringResource(R.string.profile_change_password_body)) { changingPassword = true }
                    Divider()
                }
                if (user != null) {
                    InfoRow(R.string.profile_export, "", note = stringResource(R.string.profile_export_body)) { viewModel.export() }
                    Divider()
                }
                InfoRow(R.string.action_sign_out, "") {
                    if (anonymous) confirmAnonymousSignOut = true else viewModel.signOut()
                }
                Divider()
                InfoRow(R.string.profile_delete, "", danger = true) { deleteStep = 1 }
            }
            Text(
                stringResource(R.string.profile_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.labelSmall,
                color = InkMuted,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    // ---------------------------------------------------------------- Pencereler

    if (choosingGender) {
        AlertDialog(
            onDismissRequest = { choosingGender = false },
            title = { Text(stringResource(R.string.gender_label)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.gender_hint), style = MaterialTheme.typography.bodyMedium, color = InkMuted)
                    GenderSelector(
                        selected = user?.gender,
                        onSelect = { g -> scope.launch { if (viewModel.saveGender(g)) choosingGender = false } },
                    )
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosingGender = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    editing?.let { field ->
        EditFieldDialog(
            field = field,
            initial = when (field) {
                ProfileField.NAME -> user?.displayName
                ProfileField.BIRTH_YEAR -> user?.birthYear?.toString()
                ProfileField.HEIGHT -> user?.heightCm?.toString()
                ProfileField.WEIGHT -> user?.weightKg?.toString()
            }.orEmpty(),
            error = state.fieldError?.text(
                when (field) {
                    ProfileField.NAME -> null
                    ProfileField.BIRTH_YEAR -> ProfileRules.birthYears()
                    ProfileField.HEIGHT -> ProfileRules.HEIGHT_CM
                    ProfileField.WEIGHT -> ProfileRules.WEIGHT_KG
                },
            ),
            busy = state.busy,
            onChange = viewModel::clearFieldError,
            onSave = { value -> scope.launch { if (viewModel.saveField(field, value)) editing = null } },
            onDismiss = { viewModel.clearFieldError(); editing = null },
        )
    }

    if (changingPassword) {
        PasswordDialog(
            problem = state.passwordProblem,
            busy = state.busy,
            onChange = viewModel::clearPasswordProblem,
            onSave = { current, new -> scope.launch { if (viewModel.changePassword(current, new)) changingPassword = false } },
            onDismiss = { viewModel.clearPasswordProblem(); changingPassword = false },
        )
    }

    if (renamingDevice) {
        TextDialog(
            title = R.string.profile_device_name,
            initial = state.device?.name.orEmpty(),
            busy = state.busy,
            onSave = { value -> scope.launch { if (viewModel.renameDevice(value)) renamingDevice = false } },
            onDismiss = { renamingDevice = false },
        )
    }

    if (editingDeviceSettings) {
        state.deviceSettings?.let { s ->
            DeviceSettingsDialog(
                thresholdDeg = s.angleThresholdDeg.toInt(),
                periodMs = s.streamPeriodMs,
                onSave = { t, period -> editingDeviceSettings = false; viewModel.saveDeviceSettings(t.toDouble(), period) },
                onDismiss = { editingDeviceSettings = false },
            )
        }
    }

    if (editingHold) {
        state.deviceSettings?.let { s ->
            HoldDialog(
                initial = s.holdSeconds,
                onSave = { hold -> editingHold = false; viewModel.saveAlertSettings(s.vibrationMode, hold) },
                onDismiss = { editingHold = false },
            )
        }
    }

    if (confirmUnpair) {
        ConfirmDialog(
            title = R.string.profile_unpair_title,
            body = stringResource(R.string.profile_unpair_body),
            confirm = R.string.profile_device_unpair,
            onConfirm = { confirmUnpair = false; viewModel.unpairDevice() },
            onDismiss = { confirmUnpair = false },
        )
    }

    if (confirmRevokeHealth) {
        ConfirmDialog(
            title = R.string.profile_revoke_health_title,
            body = stringResource(R.string.profile_revoke_health_body),
            confirm = R.string.profile_revoke,
            onConfirm = { confirmRevokeHealth = false; viewModel.setConsent(ConsentType.HEALTH_DATA, false) },
            onDismiss = { confirmRevokeHealth = false },
        )
    }

    // Hesap silme iki aşamalı onayla (İş 10.3)
    when (deleteStep) {
        1 -> ConfirmDialog(
            title = R.string.profile_delete_title,
            body = stringResource(R.string.profile_delete_body),
            confirm = R.string.profile_delete_continue,
            onConfirm = { deleteStep = 2 },
            onDismiss = { deleteStep = 0 },
        )
        2 -> ConfirmDialog(
            title = R.string.profile_delete_confirm_title,
            body = stringResource(R.string.profile_delete_confirm_body),
            confirm = R.string.profile_delete_final,
            onConfirm = { deleteStep = 0; viewModel.deleteAccount() },
            onDismiss = { deleteStep = 0 },
        )
    }

    state.unsentBeforeSignOut?.let { unsent ->
        ConfirmDialog(
            title = R.string.profile_unsent_title,
            body = stringResource(R.string.profile_unsent_body, unsent),
            confirm = R.string.profile_sign_out_anyway,
            onConfirm = viewModel::confirmSignOut,
            onDismiss = viewModel::cancelSignOut,
        )
    }

    // Anonim kullanıcı çıkarsa hesabı geri alınamaz (İş 3.6)
    if (confirmAnonymousSignOut) {
        AlertDialog(
            onDismissRequest = { confirmAnonymousSignOut = false },
            title = { Text(stringResource(R.string.anonymous_sign_out_title)) },
            text = { Text(stringResource(R.string.anonymous_sign_out_body), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { confirmAnonymousSignOut = false; nav.onCreateAccount() }) {
                    Text(stringResource(R.string.upgrade_title))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmAnonymousSignOut = false; viewModel.confirmSignOut() }) {
                    Text(stringResource(R.string.anonymous_sign_out_anyway), color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
}

// ---------------------------------------------------------------- Parçalar

@Composable
private fun SectionTitle(text: Int) =
    Text(stringResource(text), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })

@Composable
private fun Section(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { content() }
    }
}

@Composable
private fun Divider() = HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

@Composable
private fun InfoRow(label: Int, value: String, note: String? = null, danger: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(label),
                style = MaterialTheme.typography.bodyMedium,
                color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = InkMuted) }
        }
        if (value.isNotEmpty()) Text(value, style = MaterialTheme.typography.bodyMedium, color = InkMuted)
    }
}

@Composable
private fun SwitchRow(label: Int, body: Int, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(body), style = MaterialTheme.typography.bodySmall, color = InkMuted)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun ConfirmDialog(title: Int, body: String, confirm: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(confirm), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun EditFieldDialog(
    field: ProfileField,
    initial: String,
    error: String?,
    busy: Boolean,
    onChange: () -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by rememberSaveable(field) { mutableStateOf(initial) }
    val numeric = field != ProfileField.NAME
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    when (field) {
                        ProfileField.NAME -> R.string.profile_name_label
                        ProfileField.BIRTH_YEAR -> R.string.profile_birth_year_label
                        ProfileField.HEIGHT -> R.string.profile_height_label
                        ProfileField.WEIGHT -> R.string.profile_weight_label
                    },
                ),
            )
        },
        text = {
            KilyaTextField(
                value = value,
                onValueChange = { v -> value = if (numeric) v.filter(Char::isDigit).take(4) else v; onChange() },
                label = "",
                error = error,
                keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(value) }, enabled = !busy) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun TextDialog(title: Int, initial: String, busy: Boolean, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var value by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { KilyaTextField(value = value, onValueChange = { value = it.take(40) }, label = "") },
        confirmButton = { TextButton(onClick = { onSave(value) }, enabled = !busy) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Eşik 5–45° (1° adım), ölçüm aralığı hazır seçeneklerden (İş 6.2). */
@Composable
private fun DeviceSettingsDialog(thresholdDeg: Int, periodMs: Int, onSave: (Int, Int) -> Unit, onDismiss: () -> Unit) {
    var threshold by rememberSaveable { mutableIntStateOf(thresholdDeg) }
    var period by rememberSaveable { mutableIntStateOf(periodChoiceFor(periodMs)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_device_settings)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.profile_threshold), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.profile_threshold_body), style = MaterialTheme.typography.bodySmall, color = InkMuted)
                Text(stringResource(R.string.profile_threshold_value, threshold), style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = threshold.toFloat(),
                    onValueChange = { threshold = it.toInt() },
                    valueRange = 5f..45f,
                    steps = 39,
                )
                Text(stringResource(R.string.profile_period), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.profile_period_body), style = MaterialTheme.typography.bodySmall, color = InkMuted)
                // Sığmayan seçenek alt satıra geçer: büyük yazı boyutunda "400 ms" bölünmez ya da kırpılmaz
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PERIOD_CHOICES.forEach { choice ->
                        FilterChip(
                            selected = period == choice,
                            onClick = { period = choice },
                            label = { Text(stringResource(R.string.profile_period_value, choice), maxLines = 1, softWrap = false) },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(threshold, period) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/**
 * Kimlik kartının başlığı ve alt satırı: ad varsa ad ve altında e-posta; ad
 * girilmemişse yalnızca e-posta (alt satırda tekrar edilmez).
 */
internal fun identityLines(name: String?, email: String?): Pair<String, String?> {
    val n = name?.trim().orEmpty()
    val e = email?.trim()?.takeIf { it.isNotEmpty() }
    return if (n.isEmpty()) e.orEmpty() to null else n to e
}

/**
 * Fuzzy kas modeli 10 Hz akışa göre kuruldu (Ek C #40): açısal hız art arda
 * gelen ölçümlerden hesaplanır ve 1 sn'den uzun boşlukta sıfırlanır; bu yüzden
 * 1000 ms seçeneği kaldırıldı.
 */
internal val PERIOD_CHOICES = listOf(100, 200, 400)

/** Kayıtlı aralık seçeneklerden biri değilse (eski 1000 ms gibi) en yakını seçili gelir. */
internal fun periodChoiceFor(periodMs: Int): Int = PERIOD_CHOICES.minBy { abs(it - periodMs) }

/** Uyarı süresi 1–60 sn (backend sınırı). */
@Composable
private fun HoldDialog(initial: Int, onSave: (Int) -> Unit, onDismiss: () -> Unit) {
    var hold by rememberSaveable { mutableIntStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.alert_hold)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.alert_hold_body), style = MaterialTheme.typography.bodySmall, color = InkMuted)
                Text(stringResource(R.string.alert_hold_value, hold), style = MaterialTheme.typography.titleMedium)
                Slider(value = hold.toFloat(), onValueChange = { hold = it.toInt() }, valueRange = 1f..60f, steps = 58)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(hold) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun PasswordDialog(
    problem: PasswordProblem?,
    busy: Boolean,
    onChange: () -> Unit,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var current by rememberSaveable { mutableStateOf("") }
    var new by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_change_password)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.profile_change_password_body), style = MaterialTheme.typography.bodySmall, color = InkMuted)
                KilyaTextField(
                    value = current,
                    onValueChange = { current = it; onChange() },
                    label = stringResource(R.string.profile_current_password),
                    isPassword = true,
                    error = if (problem == PasswordProblem.WrongCurrent) stringResource(R.string.profile_wrong_current_password) else null,
                )
                KilyaTextField(
                    value = new,
                    onValueChange = { new = it; onChange() },
                    label = stringResource(R.string.profile_new_password),
                    isPassword = true,
                    error = when (problem) {
                        is PasswordProblem.NewPassword -> problem.error.text()
                        is PasswordProblem.Other -> problem.error.userMessage()
                        else -> null
                    },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(current, new) }, enabled = !busy && current.isNotEmpty()) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

