package app.kilya.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kilya.R
import app.kilya.domain.model.WeeklyStat
import app.kilya.domain.stats.DayDetail
import app.kilya.domain.stats.MinutePoint
import app.kilya.domain.stats.DayPoint
import app.kilya.domain.stats.StatsRange
import app.kilya.domain.stats.StatsSummary
import app.kilya.domain.stats.weeklyAverage
import app.kilya.ui.components.KilyaLoading
import app.kilya.ui.components.KilyaMessageCard
import app.kilya.ui.components.durationText
import app.kilya.ui.components.KilyaScreenTitle
import app.kilya.ui.components.KilyaWordmark
import app.kilya.ui.components.MessageKind
import app.kilya.ui.theme.InkMuted
import app.kilya.ui.theme.KilyaBlue
import app.kilya.ui.theme.KilyaGreen
import app.kilya.ui.theme.KilyaTheme
import app.kilya.ui.theme.Warning
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/*
 * İstatistikler (İş 10.1, tasarım 11). Tasarımdaki uyarı grafikleri titreşim
 * verisine dayanıyor; titreşim kararı Aşama 11'de, o zamana kadar uyarı sayısı
 * yalnızca özet kutusunda.
 */

private val TR = Locale.forLanguageTag("tr")

@Composable
fun StatsScreen(viewModel: StatsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Sekmeye ya da uygulamaya geri dönünce yeni gönderilen dakikalar görünsün
    LifecycleResumeEffect(Unit) {
        viewModel.onShown()
        onPauseOrDispose { }
    }
    StatsContent(
        state, viewModel::selectTab, viewModel::selectRange, { viewModel.load() }, viewModel::refresh,
        viewModel::shiftDetail, viewModel::retryDetail,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatsContent(
    state: StatsState,
    onTab: (StatsTab) -> Unit,
    onRange: (StatsRange) -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onShiftDetail: (Long) -> Unit,
    onRetryDetail: () -> Unit,
) {
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            KilyaWordmark()
            Column {
                KilyaScreenTitle(stringResource(R.string.title_stats))
                Text(stringResource(R.string.stats_subtitle), style = MaterialTheme.typography.bodyMedium, color = InkMuted)
            }
            SecondaryTabRow(selectedTabIndex = state.tab.ordinal, containerColor = MaterialTheme.colorScheme.background) {
                Tab(selected = state.tab == StatsTab.DAILY, onClick = { onTab(StatsTab.DAILY) }, text = { Text(stringResource(R.string.stats_tab_daily)) })
                Tab(selected = state.tab == StatsTab.WEEKLY, onClick = { onTab(StatsTab.WEEKLY) }, text = { Text(stringResource(R.string.stats_tab_weekly)) })
            }
            state.error?.let {
                KilyaMessageCard(
                    title = stringResource(R.string.stats_error),
                    message = "",
                    kind = MessageKind.Error,
                    actionLabel = stringResource(R.string.action_retry),
                    onAction = onRetry,
                )
            }
            when (state.tab) {
                StatsTab.DAILY -> Daily(state, onRange, onShiftDetail, onRetryDetail)
                StatsTab.WEEKLY -> Weekly(state.weeks)
            }
        }
    }
}

// ---------------------------------------------------------------- Günlük

@Composable
private fun Daily(state: StatsState, onRange: (StatsRange) -> Unit, onShiftDetail: (Long) -> Unit, onRetryDetail: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatsRange.entries.forEach { r ->
            FilterChip(
                selected = state.range == r,
                onClick = { onRange(r) },
                label = { Text(stringResource(r.label)) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = KilyaBlue.copy(alpha = 0.15f)),
            )
        }
    }
    if (state.loading && state.days.isEmpty()) {
        KilyaLoading(Modifier.height(240.dp))
        return
    }
    state.summary?.let { Summary(it) }
    if (state.summary?.daysWithData == 0) {
        KilyaMessageCard(title = stringResource(R.string.stats_empty), message = "", kind = MessageKind.Empty)
    }
    val withData = state.days.count { it.score != null }
    ChartCard(
        title = stringResource(R.string.stats_score_chart),
        description = stringResource(R.string.stats_chart_cd, stringResource(R.string.stats_score_chart), state.days.size, withData),
    ) {
        ScoreLineChart(state.days, Modifier.fillMaxWidth().height(180.dp))
        DateAxis(state.days.map { it.date })
    }
    ChartCard(
        title = stringResource(R.string.stats_good_chart),
        description = stringResource(R.string.stats_chart_cd, stringResource(R.string.stats_good_chart), state.days.size, withData),
    ) {
        state.goalMinutes?.let {
            Text(stringResource(R.string.stats_goal_line, durationText(it)), style = MaterialTheme.typography.labelSmall, color = Warning)
        }
        GoodMinutesChart(state.days, state.goalMinutes, Modifier.fillMaxWidth().height(160.dp))
        DateAxis(state.days.map { it.date })
    }
    DayDetailCard(state, onShiftDetail, onRetryDetail)
}

// ---------------------------------------------------------------- Gün ayrıntısı

/** Bir günün dakikaları (İş 10.2): skor yüksekliğinde, iyi/kötü renginde çubuklar. */
@Composable
private fun DayDetailCard(state: StatsState, onShift: (Long) -> Unit, onRetry: () -> Unit) {
    val date = state.detailDate ?: return
    val today = state.days.lastOrNull()?.date
    val dateLabel = if (date == today) stringResource(R.string.stats_detail_today) else DateTimeFormatter.ofPattern("d MMMM EEEE", TR).format(date)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.stats_detail_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onShift(-1) }, enabled = state.canGoBack) { Text(stringResource(R.string.stats_detail_prev)) }
                Text(
                    dateLabel,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).semantics { stateDescription = dateLabel },
                )
                TextButton(onClick = { onShift(1) }, enabled = state.canGoForward) { Text(stringResource(R.string.stats_detail_next)) }
            }
            val detail = state.detail
            when {
                state.detailError -> KilyaMessageCard(
                    title = stringResource(R.string.stats_detail_error),
                    message = "",
                    kind = MessageKind.Error,
                    actionLabel = stringResource(R.string.action_retry),
                    onAction = onRetry,
                )
                detail == null -> KilyaLoading(Modifier.height(140.dp))
                detail.points.isEmpty() -> Text(stringResource(R.string.stats_detail_empty), style = MaterialTheme.typography.bodyMedium, color = InkMuted)
                else -> DayDetailBody(detail)
            }
            if (date == today) {
                Text(stringResource(R.string.stats_detail_sync_note), style = MaterialTheme.typography.labelSmall, color = InkMuted)
            }
        }
    }
}

@Composable
private fun DayDetailBody(detail: DayDetail) {
    Text(
        stringResource(R.string.stats_detail_summary, durationText(detail.wearMinutes), durationText(detail.goodMinutes), detail.goodPercent ?: 0),
        style = MaterialTheme.typography.bodyMedium,
    )
    val description = stringResource(R.string.stats_detail_cd, detail.wearMinutes, detail.goodMinutes)
    Column(Modifier.clearAndSetSemantics { contentDescription = description }) {
        MinuteChart(detail.points, detail.dayMinutes, Modifier.fillMaxWidth().height(140.dp))
        HourAxis()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Legend(KilyaGreen, stringResource(R.string.stats_detail_good))
        Legend(Warning, stringResource(R.string.stats_detail_bad))
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(10.dp)) { drawCircle(color) }
        Text(label, style = MaterialTheme.typography.labelSmall, color = InkMuted)
    }
}

/** Günün her dakikası bir çubuk; takılı olmayan zaman boş kalır. */
@Composable
private fun MinuteChart(points: List<MinutePoint>, dayMinutes: Int, modifier: Modifier = Modifier) {
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
    Canvas(modifier.padding(vertical = 8.dp)) {
        grid(gridColor)
        if (dayMinutes <= 0) return@Canvas
        val slot = size.width / dayMinutes
        val barWidth = maxOf(slot, 1.dp.toPx())
        val minHeight = 2.dp.toPx()
        points.forEach { p ->
            val h = maxOf(size.height * (p.score / 100f).coerceIn(0f, 1f), minHeight)
            drawRect(
                color = if (p.good) KilyaGreen else Warning,
                topLeft = Offset(p.minuteOfDay * slot, size.height - h),
                size = Size(barWidth, h),
            )
        }
    }
}

@Composable
private fun HourAxis() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("00", "06", "12", "18", "24").forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = InkMuted)
        }
    }
}

private val StatsRange.label: Int
    get() = when (this) {
        StatsRange.WEEK -> R.string.stats_range_week
        StatsRange.MONTH -> R.string.stats_range_month
        StatsRange.QUARTER -> R.string.stats_range_quarter
    }

@Composable
private fun Summary(s: StatsSummary) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SummaryTile(
            label = stringResource(R.string.stats_avg_score),
            value = s.avgScore?.let { "$it/100" } ?: "—",
            note = s.scoreChange?.let {
                when {
                    it > 0 -> stringResource(R.string.stats_change_up, it)
                    it < 0 -> stringResource(R.string.stats_change_down, -it)
                    else -> stringResource(R.string.stats_change_same)
                }
            },
            modifier = Modifier.weight(1f),
        )
        SummaryTile(stringResource(R.string.stats_total_wear), durationText(s.totalWearMinutes), null, Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SummaryTile(stringResource(R.string.stats_days_with_data), s.daysWithData.toString(), null, Modifier.weight(1f))
        SummaryTile(stringResource(R.string.stats_alerts), s.totalVibrations.toString(), null, Modifier.weight(1f))
    }
}

@Composable
private fun SummaryTile(label: String, value: String, note: String?, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = InkMuted)
            Text(value, style = MaterialTheme.typography.titleMedium)
            note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = KilyaGreen) }
        }
    }
}

// ---------------------------------------------------------------- Haftalık

@Composable
private fun Weekly(weeks: List<WeeklyStat>) {
    val avg = weeklyAverage(weeks)
    ChartCard(
        title = stringResource(R.string.stats_weekly_chart),
        description = stringResource(R.string.stats_chart_cd, stringResource(R.string.stats_weekly_chart), weeks.size, weeks.count { it.avgScore != null }),
    ) {
        Text(
            stringResource(R.string.stats_weekly_average, avg?.let { "$it/100" } ?: "—"),
            style = MaterialTheme.typography.labelMedium,
            color = InkMuted,
        )
        BarChart(weeks.map { it.avgScore?.toFloat() }, max = 100f, Modifier.fillMaxWidth().height(180.dp))
        Row(Modifier.fillMaxWidth()) {
            weeks.forEach { w ->
                Text(
                    DateTimeFormatter.ofPattern("d MMM", TR).format(w.weekStart),
                    style = MaterialTheme.typography.labelSmall,
                    color = InkMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    weeks.lastOrNull()?.let { w ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SummaryTile(stringResource(R.string.stats_total_wear), durationText(w.wearMinutes), null, Modifier.weight(1f))
            SummaryTile(stringResource(R.string.stats_days_with_data), w.daysWithData.toString(), null, Modifier.weight(1f))
        }
    }
}

// ---------------------------------------------------------------- Grafikler

@Composable
private fun ChartCard(title: String, description: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Column(Modifier.clearAndSetSemantics { contentDescription = description }) { content() }
        }
    }
}

private fun DrawScope.grid(color: Color, lines: Int = 4) {
    for (i in 0..lines) {
        val y = size.height * i / lines
        drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
    }
}

/** Skor çizgisi; verisi olmayan günde çizgi kesilir (İş 10.1). */
@Composable
private fun ScoreLineChart(points: List<DayPoint>, modifier: Modifier = Modifier) {
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
    Canvas(modifier.padding(vertical = 8.dp)) {
        grid(gridColor)
        if (points.isEmpty()) return@Canvas
        val step = if (points.size > 1) size.width / (points.size - 1) else 0f
        fun at(i: Int, score: Int) = Offset(if (points.size > 1) i * step else size.width / 2, size.height * (1 - score / 100f))
        points.zipWithNext().forEachIndexed { i, (a, b) ->
            if (a.score != null && b.score != null) {
                drawLine(KilyaGreen, at(i, a.score), at(i + 1, b.score), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        val radius = if (points.size > 40) 2.dp.toPx() else 4.dp.toPx()
        points.forEachIndexed { i, p -> p.score?.let { drawCircle(KilyaGreen, radius, at(i, it)) } }
    }
}

/** İyi duruş dakikası çubukları ve kesikli hedef çizgisi. */
@Composable
private fun GoodMinutesChart(points: List<DayPoint>, goal: Int?, modifier: Modifier = Modifier) {
    val values = points.map { it.goodMinutes?.toFloat() }
    val max = maxOf(values.filterNotNull().maxOrNull() ?: 0f, goal?.toFloat() ?: 0f, 60f) * 1.1f
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
    Canvas(modifier.padding(vertical = 8.dp)) {
        grid(gridColor)
        bars(values, max, KilyaBlue)
        goal?.let {
            val y = size.height * (1 - it / max)
            drawLine(Warning, Offset(0f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
        }
    }
}

@Composable
private fun BarChart(values: List<Float?>, max: Float, modifier: Modifier = Modifier) {
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
    Canvas(modifier.padding(vertical = 8.dp)) {
        grid(gridColor)
        bars(values, max, KilyaGreen)
    }
}

/** `null` değer çubuksuz kalır (boş gün/hafta). */
private fun DrawScope.bars(values: List<Float?>, max: Float, color: Color) {
    if (values.isEmpty() || max <= 0f) return
    val slot = size.width / values.size
    val barWidth = slot * 0.6f
    values.forEachIndexed { i, v ->
        if (v == null || v <= 0f) return@forEachIndexed
        val h = size.height * (v / max).coerceIn(0f, 1f)
        drawRoundRect(
            color = color,
            topLeft = Offset(i * slot + (slot - barWidth) / 2, size.height - h),
            size = Size(barWidth, h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
        )
    }
}

/** Kısa aralıkta gün adları, uzunda başlangıç-orta-son tarihleri. */
@Composable
private fun DateAxis(dates: List<LocalDate>) {
    if (dates.isEmpty()) return
    val labels = if (dates.size <= 7) {
        dates.map { it.dayOfWeek.getDisplayName(TextStyle.SHORT, TR) }
    } else {
        val f = DateTimeFormatter.ofPattern("d MMM", TR)
        listOf(f.format(dates.first()), f.format(dates[dates.size / 2]), f.format(dates.last()))
    }
    Row(Modifier.fillMaxWidth()) {
        labels.forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = InkMuted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        }
    }
}


@Preview(showBackground = true, heightDp = 1200)
@Composable
private fun StatsPreview() {
    val today = LocalDate.of(2026, 10, 31)
    val days = (0 until 7).map { i ->
        val score = if (i == 2) null else 60 + i * 4
        DayPoint(today.minusDays(6L - i), score, score?.let { it * 2 }, if (score == null) 0 else 200)
    }
    KilyaTheme {
        StatsContent(
            StatsState(
                loading = false, days = days, summary = StatsSummary(70, 1200, 4, 6, 5), goalMinutes = 150,
                detailDate = today,
                detail = DayDetail(today, (480 until 1020 step 2).map { MinutePoint(it, 40 + it % 60, it % 7 != 0) }, 1440, 270, 230, 85),
            ),
            {}, {}, {}, {}, {}, {},
        )
    }
}
