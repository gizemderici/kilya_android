package app.kilya.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kilya.R
import app.kilya.data.fall.FallFeature
import app.kilya.ui.fall.FallPrompt
import app.kilya.domain.fuzzy.BodyRegion
import app.kilya.domain.fuzzy.Side
import app.kilya.domain.home.GroupLoad
import app.kilya.domain.home.LoadLevel
import app.kilya.domain.home.ProvisionalToday
import app.kilya.domain.model.GoalProgress
import app.kilya.domain.model.Recommendation
import app.kilya.domain.model.TodayStats
import app.kilya.ui.components.KilyaMessageCard
import app.kilya.ui.components.durationText
import app.kilya.ui.components.KilyaWordmark
import app.kilya.ui.components.MessageKind
import app.kilya.ui.theme.Error
import app.kilya.ui.theme.InkMuted
import app.kilya.ui.theme.KilyaBlue
import app.kilya.ui.theme.KilyaGreen
import app.kilya.ui.theme.KilyaTheme
import app.kilya.ui.theme.Success
import app.kilya.ui.theme.SuccessContainer
import app.kilya.ui.theme.Warning
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import app.kilya.domain.model.Gender
import app.kilya.ui.components.CharacterPose
import app.kilya.ui.components.FrontCharacter
import app.kilya.ui.components.SideCharacter
import androidx.compose.foundation.layout.fillMaxHeight
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/*
 * Ana ekran (Aşama 9, tasarım 08 ve 09). Tasarımdaki vücut görselleri ve kas
 * yükü haritası PC istemcisindeki bölge koordinatları gelince eklenecek (İş 9.2);
 * şimdilik grupların yük listesi var.
 */

/** Ana ekrandan gidilebilecek yerler. */
data class HomeActions(
    val onConnectDevice: () -> Unit,
    val onCalibrate: () -> Unit,
    val onConsent: () -> Unit,
    /** Cihaz kayıtlı ama izleme kapalıyken: izlemeyi başlat. */
    val onStartTracking: () -> Unit = {},
    /** Bluetooth kapalıyken: açma isteği (açılınca izleme kendiliğinden döner). */
    val onEnableBluetooth: () -> Unit = {},
    /** Bluetooth izni yokken: izin ekranı (kalıcı reddedildiyse ayarlara yönlendirir). */
    val onFixPermissions: () -> Unit = {},
)

@Composable
fun HomeScreen(actions: HomeActions, viewModel: HomeViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val live by viewModel.live.collectAsStateWithLifecycle()
    val pose by viewModel.characterPose.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    // İzin ekranından ya da ayarlardan dönünce izin durumunu yenile
    LifecycleResumeEffect(viewModel) {
        viewModel.onShown()
        onPauseOrDispose { }
    }
    val gender by viewModel.gender.collectAsStateWithLifecycle()
    HomeContent(state, live, viewModel::refresh, actions.copy(
            onStartTracking = viewModel::startTracking,
            onEnableBluetooth = {
                // Android'in "Bluetooth açılsın mı?" penceresi; izin yoksa ayarlar
                try {
                    enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                } catch (_: SecurityException) {
                    context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                } catch (_: ActivityNotFoundException) {
                    context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
            },
        ), gender, pose) {
        if (FallFeature.AVAILABLE) FallPrompt()
    }
}

/** Arayüz testleri için `internal` (İş 14.3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeContent(
    state: HomeState,
    live: LiveStatus,
    onRefresh: () -> Unit,
    actions: HomeActions,
    /** Duruş karakteri: kadın/erkek ve anlık pozu. */
    gender: Gender? = null,
    pose: CharacterPose = CharacterPose.UPRIGHT,
    /** Yanıtlanmamış düşme olayı (Aşama 13); ayrı ViewModel'i olduğu için yuva. */
    fallPrompt: @Composable () -> Unit = {},
) {
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KilyaWordmark(Modifier.weight(1f))
                LiveChip(live)
            }
            Column {
                Text(
                    state.displayName?.let { stringResource(R.string.home_greeting_name, it) } ?: stringResource(R.string.home_greeting),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(stringResource(R.string.home_subtitle), style = MaterialTheme.typography.bodyMedium, color = InkMuted)
            }
            fallPrompt()
            ProblemCard(state, live, actions)
            ScoreCard(state, gender, pose)
            StatsRow(state)
            LoadCard(state.groups, state.regionLoads, gender)
            if (state.recommendations.isNotEmpty()) Recommendations(state.recommendations)
            if (showCalibrationShortcut(state.hasDevice, live)) {
                ShortcutCard(
                    title = stringResource(R.string.home_shortcut_calibration),
                    body = stringResource(R.string.home_shortcut_calibration_body),
                    onClick = actions.onCalibrate,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * "Yeniden kalibre et" kısayolu yalnızca eşleşmiş cihaz varken. Kalibrasyon
 * gerekiyorsa üstteki sorun kartı zaten "Kalibre et" diyor; ikisi birden görünmez.
 */
internal fun showCalibrationShortcut(hasDevice: Boolean?, live: LiveStatus): Boolean =
    hasDevice == true && live != LiveStatus.NEEDS_CALIBRATION

// ---------------------------------------------------------------- Canlı durum

@Composable
private fun LiveChip(live: LiveStatus) {
    val (text, color) = when (live) {
        LiveStatus.NOT_TRACKING -> R.string.live_not_tracking to InkMuted
        LiveStatus.BLUETOOTH_OFF -> R.string.live_bluetooth_off to Warning
        LiveStatus.PERMISSION_MISSING -> R.string.live_permission_missing to Warning
        LiveStatus.CONNECTING -> R.string.live_connecting to Warning
        LiveStatus.RECONNECTING -> R.string.live_reconnecting to Warning
        LiveStatus.WAITING -> R.string.live_waiting to Success
        LiveStatus.GOOD -> R.string.live_good to Success
        LiveStatus.BAD -> R.string.live_bad to Error
        LiveStatus.MOVING -> R.string.live_moving to KilyaBlue
        LiveStatus.NEEDS_CALIBRATION -> R.string.live_needs_calibration to Warning
    }
    Row(
        modifier = Modifier
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(text), style = MaterialTheme.typography.labelMedium)
    }
}

// ---------------------------------------------------------------- Sorunlar (İş 9.4)

@Composable
private fun ProblemCard(state: HomeState, live: LiveStatus, actions: HomeActions) {
    val (message, action, onAction) = when {
        state.problem == HomeProblem.CONSENT_REQUIRED ->
            Triple(R.string.home_problem_consent, R.string.home_problem_consent_action, actions.onConsent)
        state.hasDevice == false && (live == LiveStatus.NOT_TRACKING || live == LiveStatus.BLUETOOTH_OFF) ->
            Triple(R.string.home_no_device, R.string.home_no_device_action, actions.onConnectDevice)
        live == LiveStatus.BLUETOOTH_OFF ->
            Triple(R.string.home_bluetooth_off, R.string.home_bluetooth_off_action, actions.onEnableBluetooth)
        state.hasDevice != false && live == LiveStatus.PERMISSION_MISSING ->
            Triple(R.string.home_permission_missing, R.string.home_permission_missing_action, actions.onFixPermissions)
        live == LiveStatus.NEEDS_CALIBRATION ->
            Triple(R.string.home_needs_calibration, R.string.home_needs_calibration_action, actions.onCalibrate)
        state.hasDevice == true && live == LiveStatus.NOT_TRACKING ->
            Triple(R.string.home_not_tracking, R.string.home_not_tracking_action, actions.onStartTracking)
        state.problem == HomeProblem.OFFLINE -> Triple(R.string.home_problem_offline, null, null)
        state.problem == HomeProblem.SERVER -> Triple(R.string.home_problem_server, null, null)
        else -> return
    }
    val kind = if (state.problem == HomeProblem.SERVER || state.problem == HomeProblem.CONSENT_REQUIRED) MessageKind.Error else MessageKind.Empty
    KilyaMessageCard(
        title = stringResource(message),
        message = "",
        kind = kind,
        actionLabel = action?.let { stringResource(it) },
        onAction = onAction,
    )
}

// ---------------------------------------------------------------- Skor (İş 9.1)

@Composable
private fun ScoreCard(state: HomeState, gender: Gender?, pose: CharacterPose) {
    HomeCard {
        // Yandan (öne eğilme) ve önden (yana eğilme) karakter, anlık duruşa göre
        Row(
            Modifier.fillMaxWidth().height(CHARACTER_HEIGHT),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SideCharacter(gender, pose.side, Modifier.weight(1f).fillMaxHeight())
            FrontCharacter(gender, pose.front, Modifier.weight(1f).fillMaxHeight())
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScoreRing(state.score, Modifier.size(112.dp))
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.home_score_label), style = MaterialTheme.typography.titleSmall)
                val tip = when {
                    state.score == null -> R.string.home_tip_no_data
                    state.score!! >= GOOD_SCORE -> R.string.home_tip_good
                    else -> R.string.home_tip_bad
                }
                Text(stringResource(tip), style = MaterialTheme.typography.bodySmall, color = InkMuted)
            }
        }
        Spacer(Modifier.height(12.dp))
        state.provisional?.let {
            Text(
                pluralStringResource(R.plurals.home_unsynced, it.unsyncedMinutes, it.unsyncedMinutes),
                style = MaterialTheme.typography.labelSmall,
                color = Warning,
            )
        }
        Text(
            state.lastSyncedAt?.let { stringResource(R.string.home_last_sync, formatSyncTime(it)) }
                ?: stringResource(R.string.home_last_sync_never),
            style = MaterialTheme.typography.labelSmall,
            color = InkMuted,
        )
    }
}

private val CHARACTER_HEIGHT = 200.dp

@Composable
private fun ScoreRing(score: Int?, modifier: Modifier = Modifier) {
    val description = score?.let { stringResource(R.string.home_score_cd, it) } ?: stringResource(R.string.home_tip_no_data)
    val track = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    Box(modifier.clearAndSetSemantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 12.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(track, -90f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            if (score != null && score > 0) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(KilyaBlue, KilyaGreen, KilyaBlue)),
                    startAngle = -90f,
                    sweepAngle = 360f * score / 100f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(score?.toString() ?: stringResource(R.string.home_no_score), fontSize = 36.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.home_score_of), style = MaterialTheme.typography.labelSmall, color = InkMuted)
        }
    }
}

@Composable
private fun StatsRow(state: HomeState) {
    val wear = state.provisional?.wearMinutes ?: state.today?.wearMinutes
    val ratio = state.provisional?.goodRatio ?: state.today?.goodRatio
    val goal = state.today?.goalProgress
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatTile(stringResource(R.string.home_wear), wear?.let { durationText(it) } ?: "—", Modifier.weight(1f))
        StatTile(
            stringResource(R.string.home_good_ratio),
            ratio?.let { stringResource(R.string.home_percent, Math.round(it * 100).toInt()) } ?: "—",
            Modifier.weight(1f),
        )
        StatTile(
            stringResource(R.string.home_goal),
            goal?.let { stringResource(R.string.home_goal_value, it.goodMinutes, it.targetMinutes) } ?: "—",
            Modifier.weight(1f),
            progress = goal?.let { (it.goodMinutes.toFloat() / it.targetMinutes.coerceAtLeast(1)).coerceIn(0f, 1f) },
        )
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier, progress: Float? = null) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = InkMuted)
            Text(value, style = MaterialTheme.typography.titleSmall)
            progress?.let {
                LinearProgressIndicator(
                    progress = { it },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    color = KilyaGreen,
                    trackColor = SuccessContainer,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Kas yükü (İş 9.2)

private val BodyRegion.label: Int
    get() = when (this) {
        BodyRegion.MID_BACK -> R.string.region_orta_bel
        BodyRegion.SIDE_BACK -> R.string.region_yan_bel
        BodyRegion.FRONT_ABDOMEN -> R.string.region_karin_on
        BodyRegion.SIDE_ABDOMEN -> R.string.region_karin_yan
    }

private val LoadLevel.color: Color
    get() = when (this) {
        LoadLevel.LOW -> Success
        LoadLevel.MEDIUM -> Warning
        LoadLevel.HIGH -> Error
    }

private val LoadLevel.label: Int
    get() = when (this) {
        LoadLevel.LOW -> R.string.home_load_low
        LoadLevel.MEDIUM -> R.string.home_load_medium
        LoadLevel.HIGH -> R.string.home_load_high
    }

@Composable
private fun LoadCard(groups: List<GroupLoad>, regionLoads: Map<String, Double>, gender: Gender?) {
    HomeCard {
        Text(stringResource(R.string.home_load_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        if (groups.isEmpty()) {
            Text(stringResource(R.string.home_load_empty), style = MaterialTheme.typography.bodySmall, color = InkMuted)
            Spacer(Modifier.height(8.dp))
            LoadNote()
            return@HomeCard
        }
        CharacterLoadMap(gender, regionLoads)
        Spacer(Modifier.height(12.dp))
        groups.firstOrNull { it.level != LoadLevel.LOW && it.heavierSide != null }?.let { g ->
            Text(
                stringResource(if (g.heavierSide == Side.RIGHT) R.string.home_load_side_right else R.string.home_load_side_left) +
                    " (" + stringResource(g.group.label) + ")",
                style = MaterialTheme.typography.bodySmall,
                color = Error,
            )
            Spacer(Modifier.height(8.dp))
        }
        groups.forEach { g ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(g.group.label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(110.dp))
                LinearProgressIndicator(
                    progress = { g.load.toFloat() },
                    modifier = Modifier.weight(1f).height(8.dp).clip(MaterialTheme.shapes.small),
                    color = g.level.color,
                    trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                    drawStopIndicator = {},
                )
                Text(
                    stringResource(g.level.label),
                    style = MaterialTheme.typography.labelSmall,
                    color = g.level.color,
                    modifier = Modifier.width(64.dp).padding(start = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        LoadNote()
    }
}

/** Model kas yükünü yalnız eğilip doğrulurken üretir; sabit eğik duruş "geçiş" sayılır (PC istemcisiyle aynı). */
@Composable
private fun LoadNote() {
    Row(verticalAlignment = Alignment.Top) {
        Icon(painterResource(R.drawable.ic_info_outline), contentDescription = null, tint = InkMuted, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.home_load_note), style = MaterialTheme.typography.labelSmall, color = InkMuted)
    }
}

// ---------------------------------------------------------------- Öneriler (İş 9.3)

@Composable
private fun Recommendations(items: List<Recommendation>) {
    HomeCard {
        Text(stringResource(R.string.home_recs_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        items.take(3).forEachIndexed { i, r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text("%02d".format(i + 1), style = MaterialTheme.typography.labelMedium, color = KilyaBlue, modifier = Modifier.width(32.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(r.body, style = MaterialTheme.typography.bodySmall, color = InkMuted)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Top) {
            Icon(painterResource(R.drawable.ic_info_outline), contentDescription = null, tint = InkMuted, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.home_recs_disclaimer), style = MaterialTheme.typography.labelSmall, color = InkMuted)
        }
    }
}

// ---------------------------------------------------------------- Ortak

@Composable
private fun HomeCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(20.dp)) { content() }
    }
}

@Composable
private fun ShortcutCard(title: String, body: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = InkMuted)
        }
    }
}


private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.forLanguageTag("tr"))

/** Bugünse saat, değilse gün ve saat; telefonun saat diliminde. */
private fun formatSyncTime(at: Instant): String {
    val local = at.atZone(ZoneId.systemDefault())
    return if (local.toLocalDate() == LocalDate.now()) TIME.format(local)
    else DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.forLanguageTag("tr")).format(local)
}

private const val GOOD_SCORE = 70

// ---------------------------------------------------------------- Önizleme

@Preview(showBackground = true, heightDp = 1400)
@Composable
private fun HomePreview() {
    KilyaTheme {
        HomeContent(
            state = HomeState(
                loading = false,
                displayName = "Gizem",
                today = TodayStats(
                    LocalDate.now(), 72, 185, 0.68, 4, GoalProgress(240, 126),
                    mapOf("orta_bel_sag" to 0.72, "orta_bel_sol" to 0.41, "yan_bel_sag" to 0.5, "yan_bel_sol" to 0.48, "karin_on_sol" to 0.2),
                ),
                provisional = ProvisionalToday(74, 190, 0.7, 5),
                groups = GroupLoad.from(mapOf("orta_bel_sag" to 0.72, "orta_bel_sol" to 0.41, "yan_bel_sag" to 0.5, "yan_bel_sol" to 0.48, "karin_on_sol" to 0.2)),
                recommendations = listOf(
                    Recommendation("A", "trap", 0.7, "Omuzlarını gevşet", "Omuzlarını kulaklarına doğru kaldırıp bırak."),
                    Recommendation("B", "es_lumb", 0.5, "Kısa bir mola ver", "Kalk, birkaç dakika yürü."),
                ),
                lastSyncedAt = Instant.now(),
                hasDevice = true,
            ),
            live = LiveStatus.GOOD,
            onRefresh = {},
            actions = HomeActions({}, {}, {}),
        )
    }
}
