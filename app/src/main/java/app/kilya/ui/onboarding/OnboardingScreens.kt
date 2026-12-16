package app.kilya.ui.onboarding

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kilya.R
import app.kilya.domain.model.CONSENT_VERSION
import app.kilya.domain.model.GoalRules
import app.kilya.domain.model.GoalType
import app.kilya.domain.model.ProfileFieldError
import app.kilya.domain.model.ProfileRules
import app.kilya.ui.auth.AuthNavigation
import app.kilya.ui.auth.CollectNavigation
import app.kilya.ui.auth.FormError
import app.kilya.ui.auth.text
import app.kilya.ui.components.KilyaLoading
import app.kilya.ui.components.KilyaMessageCard
import app.kilya.ui.components.durationText
import app.kilya.ui.components.KilyaPrimaryButton
import app.kilya.ui.components.KilyaScreenTitle
import app.kilya.ui.components.KilyaSecondaryButton
import app.kilya.ui.components.KilyaTextField
import app.kilya.ui.components.KilyaTopBar
import app.kilya.ui.components.KilyaWordmark
import app.kilya.ui.components.MessageKind
import app.kilya.ui.theme.InkMuted
import app.kilya.ui.theme.KilyaBlue
import app.kilya.ui.theme.KilyaTheme
import app.kilya.domain.model.Gender
import app.kilya.ui.components.GenderSelector

/*
 * Onboarding ekranları (Aşama 4). Mantık OnboardingViewModels.kt'de; bu dosya
 * yalnızca çizer.
 */

// ---------------------------------------------------------------- Ortak iskelet

@Composable
private fun OnboardingPage(
    title: String?,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState()),
    ) {
        KilyaTopBar()
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            title?.let { KilyaScreenTitle(it) }
            content()
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun FormErrorCard(error: FormError?) {
    error?.let { KilyaMessageCard(title = it.text(), message = "", kind = MessageKind.Error) }
}

// ---------------------------------------------------------------- 05 Kayıt tamamlandı

/**
 * Kayıttan sonra bir kez gösterilir. Hesapsız kullanıcı hesaba geçtiyse
 * verilerinin taşındığı da söylenir ([upgrade]).
 */
@Composable
fun RegistrationCompleteScreen(upgrade: Boolean, onDone: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(140.dp))
        KilyaWordmark(fontSize = 40.sp)
        Spacer(Modifier.height(48.dp))
        Icon(
            painter = painterResource(R.drawable.ic_check_circle),
            contentDescription = null,
            tint = KilyaBlue,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.reg_complete_body),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        if (upgrade) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.reg_complete_upgrade_body),
                style = MaterialTheme.typography.bodyMedium,
                color = InkMuted,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(56.dp))
        KilyaPrimaryButton(stringResource(R.string.reg_complete_done), onClick = onDone)
        Spacer(Modifier.height(32.dp))
    }
}

// ---------------------------------------------------------------- 04 Hedef seçimi

@Composable
fun GoalsScreen(onNavigate: (AuthNavigation) -> Unit, editing: Boolean = false, viewModel: GoalsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollectNavigation(viewModel, onNavigate)
    if (state.loading) KilyaLoading() else GoalsContent(state, viewModel::toggle, viewModel::changeMinutes, viewModel::submit, editing)
}

internal val GoalType.label: Int
    get() = when (this) {
        GoalType.POSTURE -> R.string.goal_posture
        GoalType.BACK_PAIN -> R.string.goal_back_pain
        GoalType.KYPHOSIS -> R.string.goal_kyphosis
    }

private val GoalType.icon: Int
    get() = when (this) {
        GoalType.POSTURE -> R.drawable.ic_goal_posture
        GoalType.BACK_PAIN -> R.drawable.ic_goal_back_pain
        GoalType.KYPHOSIS -> R.drawable.ic_goal_kyphosis
    }

/** Arayüz testleri için `internal` (İş 14.3). */
@Composable
internal fun GoalsContent(
    state: GoalsState,
    onToggle: (GoalType) -> Unit,
    onChangeMinutes: (Int) -> Unit,
    onSubmit: () -> Unit,
    editing: Boolean = false,
) = OnboardingPage(stringResource(R.string.title_goals)) {
    Text(stringResource(R.string.goals_hint), style = MaterialTheme.typography.bodyMedium, color = InkMuted)
    // Tasarımdaki dördüncü "Başka bir şey" kartı yok: sunucu yalnızca bu üç hedefi tanıyor
    GoalType.entries.forEach { type ->
        GoalCard(type, selected = type in state.selected, onToggle = { onToggle(type) })
        if (type == GoalType.POSTURE && type in state.selected) {
            DailyTargetStepper(state.dailyTargetMinutes, onChangeMinutes)
        }
    }
    FormErrorCard(state.error)
    Spacer(Modifier.height(8.dp))
    KilyaPrimaryButton(
        // Profilden düzenlerken sonraki adım yok, değişiklik kaydedilip geri dönülür
        text = stringResource(goalsButtonLabel(editing)),
        onClick = onSubmit,
        enabled = state.selected.isNotEmpty(),
        loading = state.submitting,
    )
}

internal fun goalsButtonLabel(editing: Boolean): Int = if (editing) R.string.action_save else R.string.action_continue

@Composable
private fun GoalCard(type: GoalType, selected: Boolean, onToggle: () -> Unit) {
    val shape = MaterialTheme.shapes.large
    val selectedText = stringResource(R.string.goals_selected)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) KilyaBlue else MaterialTheme.colorScheme.outline, shape)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics { if (selected) stateDescription = selectedText },
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(type.icon), contentDescription = null, tint = KilyaBlue, modifier = Modifier.size(32.dp))
            Text(
                stringResource(type.label),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            )
            if (selected) {
                Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, tint = KilyaBlue)
            }
        }
    }
}


@Composable
private fun DailyTargetStepper(minutes: Int, onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Text(stringResource(R.string.goals_daily_target), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.goals_daily_target_hint), style = MaterialTheme.typography.bodySmall, color = InkMuted)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            IconButton(
                onClick = { onChange(-GoalRules.STEP_MINUTES) },
                enabled = minutes > GoalRules.DAILY_MINUTES.first,
            ) {
                Icon(painterResource(R.drawable.ic_remove), contentDescription = stringResource(R.string.goals_decrease))
            }
            Text(
                durationText(minutes),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { onChange(GoalRules.STEP_MINUTES) },
                enabled = minutes < GoalRules.DAILY_MINUTES.last,
            ) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.goals_increase))
            }
        }
    }
}

// ---------------------------------------------------------------- KVKK onayı

@Composable
fun ConsentScreen(onNavigate: (AuthNavigation) -> Unit, viewModel: ConsentViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollectNavigation(viewModel, onNavigate)
    if (state.loading) {
        KilyaLoading()
    } else {
        ConsentContent(state, viewModel::setHealthData, viewModel::setResearchSharing, viewModel::submit)
    }
}

/** Arayüz testleri için `internal` (İş 14.3). */
@Composable
internal fun ConsentContent(
    state: ConsentState,
    onHealth: (Boolean) -> Unit,
    onResearch: (Boolean) -> Unit,
    onSubmit: () -> Unit,
) = OnboardingPage(stringResource(R.string.title_consent)) {
    Text(stringResource(R.string.consent_intro), style = MaterialTheme.typography.bodyMedium, color = InkMuted)
    ConsentItem(
        title = stringResource(R.string.consent_health_title),
        short = stringResource(R.string.consent_health_short),
        full = stringResource(R.string.consent_health_full),
        checked = state.healthData,
        onChange = onHealth,
    )
    ConsentItem(
        title = stringResource(R.string.consent_research_title),
        short = stringResource(R.string.consent_research_short),
        full = stringResource(R.string.consent_research_full),
        checked = state.researchSharing,
        onChange = onResearch,
    )
    Text(
        stringResource(R.string.consent_version, CONSENT_VERSION),
        style = MaterialTheme.typography.bodySmall,
        color = InkMuted,
    )
    FormErrorCard(state.error)
    if (!state.healthData) {
        Text(stringResource(R.string.consent_required_hint), style = MaterialTheme.typography.bodySmall, color = InkMuted)
    }
    KilyaPrimaryButton(
        text = stringResource(R.string.consent_continue),
        onClick = onSubmit,
        enabled = state.healthData,
        loading = state.submitting,
    )
}

/** Onay kutusu ve kısa metin; tam metin isteğe bağlı açılır (okunmadan geçilebilir ama gizli değil). */
@Composable
private fun ConsentItem(title: String, short: String, full: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
                verticalAlignment = Alignment.Top,
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = null,
                    colors = CheckboxDefaults.colors(checkedColor = KilyaBlue),
                    modifier = Modifier.padding(top = 2.dp, end = 12.dp),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(short, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(
                text = stringResource(if (expanded) R.string.consent_read_less else R.string.consent_read_more),
                style = MaterialTheme.typography.labelMedium,
                color = KilyaBlue,
                modifier = Modifier
                    .padding(start = 32.dp)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(horizontal = 4.dp, vertical = 12.dp),
            )
            if (expanded) {
                Text(full, style = MaterialTheme.typography.bodySmall, color = InkMuted, modifier = Modifier.padding(start = 36.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- Profil bilgileri

@Composable
fun ProfileInfoScreen(onNavigate: (AuthNavigation) -> Unit, viewModel: ProfileInfoViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CollectNavigation(viewModel, onNavigate)
    if (state.loading) {
        KilyaLoading()
    } else {
        ProfileInfoContent(
            state = state,
            onName = viewModel::onName,
            onBirthYear = viewModel::onBirthYear,
            onHeight = viewModel::onHeight,
            onWeight = viewModel::onWeight,
            onGender = viewModel::onGender,
            onSave = viewModel::save,
            onSkip = viewModel::skip,
        )
    }
}

@Composable
internal fun ProfileFieldError.text(range: IntRange?): String = when (this) {
    ProfileFieldError.NOT_A_NUMBER -> stringResource(R.string.profile_error_not_a_number)
    ProfileFieldError.TOO_LONG -> stringResource(R.string.profile_error_too_long)
    ProfileFieldError.OUT_OF_RANGE -> stringResource(R.string.profile_error_out_of_range, range!!.first, range.last)
}

@Composable
private fun ProfileInfoContent(
    state: ProfileInfoState,
    onName: (String) -> Unit,
    onBirthYear: (String) -> Unit,
    onHeight: (String) -> Unit,
    onWeight: (String) -> Unit,
    onGender: (Gender) -> Unit,
    onSave: () -> Unit,
    onSkip: () -> Unit,
) = OnboardingPage(stringResource(R.string.profile_info_title)) {
    Text(stringResource(R.string.profile_info_body), style = MaterialTheme.typography.bodyMedium, color = InkMuted)
    Text(stringResource(R.string.gender_label), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.gender_hint), style = MaterialTheme.typography.bodySmall, color = InkMuted)
    GenderSelector(selected = state.gender, onSelect = onGender)
    val number = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
    KilyaTextField(
        value = state.displayName,
        onValueChange = onName,
        label = stringResource(R.string.profile_name_label),
        error = state.nameError?.text(null),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
    )
    KilyaTextField(
        value = state.birthYear,
        onValueChange = onBirthYear,
        label = stringResource(R.string.profile_birth_year_label),
        error = state.birthYearError?.text(ProfileRules.birthYears()),
        keyboardOptions = number,
    )
    KilyaTextField(
        value = state.heightCm,
        onValueChange = onHeight,
        label = stringResource(R.string.profile_height_label),
        error = state.heightError?.text(ProfileRules.HEIGHT_CM),
        keyboardOptions = number,
    )
    KilyaTextField(
        value = state.weightKg,
        onValueChange = onWeight,
        label = stringResource(R.string.profile_weight_label),
        error = state.weightError?.text(ProfileRules.WEIGHT_KG),
        keyboardOptions = number.copy(imeAction = ImeAction.Done),
    )
    FormErrorCard(state.error)
    Spacer(Modifier.height(8.dp))
    KilyaPrimaryButton(stringResource(R.string.profile_save_continue), onClick = onSave, loading = state.submitting)
    KilyaSecondaryButton(stringResource(R.string.profile_skip), onClick = onSkip, enabled = !state.submitting)
}

// ---------------------------------------------------------------- Önizlemeler

@Preview(showBackground = true)
@Composable
private fun GoalsPreview() {
    KilyaTheme { GoalsContent(GoalsState(loading = false, selected = setOf(GoalType.POSTURE)), {}, {}, {}) }
}

@Preview(showBackground = true)
@Composable
private fun ConsentPreview() {
    KilyaTheme { ConsentContent(ConsentState(loading = false), {}, {}, {}) }
}

@Preview(showBackground = true)
@Composable
private fun RegistrationCompletePreview() {
    KilyaTheme { RegistrationCompleteScreen(upgrade = true, onDone = {}) }
}
