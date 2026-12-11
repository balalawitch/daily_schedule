package love.panyi.forever.ui.diet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import love.panyi.forever.data.DEFAULT_SLOTS
import love.panyi.forever.data.MealRow
import love.panyi.forever.data.hasRepeat
import love.panyi.forever.data.MealStatus
import love.panyi.forever.data.formatMinute
import love.panyi.forever.ui.schedule.ActionHint
import love.panyi.forever.ui.schedule.ImportEntryButton
import love.panyi.forever.ui.schedule.LineIcons
import love.panyi.forever.ui.schedule.ProfileChip
import love.panyi.forever.ui.schedule.ScheduleUiState
import love.panyi.forever.ui.schedule.ScheduleViewModel
import love.panyi.forever.ui.schedule.Tag
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val mealDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)
internal val mealWeekdayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.CHINA)
internal val weekLabels = listOf("一", "二", "三", "四", "五", "六", "日")

/** 饮食页：日视图 / 周视图。日期与日程页共用（存在 ScheduleViewModel）。 */
@Composable
internal fun DietScreen(
    scheduleState: ScheduleUiState,
    scheduleViewModel: ScheduleViewModel,
    dietViewModel: DietViewModel,
    onImport: () -> Unit,
) {
    val state by dietViewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(scheduleState.date) { dietViewModel.show(scheduleState.date) }
    var weekView by rememberSaveable { mutableStateOf(false) }
    // 和日程页一样：高度不足 480dp 时 header 跟着列表滚走
    val compactHeight = LocalConfiguration.current.screenHeightDp < 480
    val date = scheduleState.date

    val header: @Composable () -> Unit = {
        Column {
            ProfileChip(scheduleState.activeProfile, onClick = scheduleViewModel::openProfiles)
            DietHeader(
                date = date,
                today = state.today,
                weekView = weekView,
                week = state,
                onSelect = scheduleViewModel::selectDate,
                onToday = scheduleViewModel::goToToday,
                onWeekView = { weekView = it },
                onImport = onImport,
            )
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp)) {
            if (!compactHeight) header()
            LazyColumn(contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)) {
                if (compactHeight) item("header") { header() }
                // 还没加载完（或切换成员 / 换周的瞬间）不渲染内容
                if (state.week == null || state.date != date) return@LazyColumn
                if (weekView) {
                    weekItems(state) { day ->
                        scheduleViewModel.selectDate(day)
                        weekView = false
                    }
                    return@LazyColumn
                }
                item("summary") { DaySummary(state) }
                items(state.rows, key = { "m_${it.slot}" }) { row ->
                    MealRowItem(
                        row = row,
                        status = state.statusOf(row),
                        onClick = { dietViewModel.editMeal(row.slot) },
                        onConfirm = { dietViewModel.editMeal(row.slot, confirm = true) },
                        onEaten = { dietViewModel.markEaten(row.slot) },
                    )
                }
                item("add") {
                    TextButton(onClick = dietViewModel::addMeal, modifier = Modifier.padding(start = 60.dp)) { Text("＋ 加一餐") }
                }
            }
        }
    }

    state.editing?.let { edit ->
        MealSheet(
            edit = edit,
            date = state.date,
            others = state.others,
            error = state.error,
            onSave = dietViewModel::saveMeal,
            onClear = { dietViewModel.clearMeal(edit.slot) },
            onDismiss = dietViewModel::cancelEdit,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DietHeader(
    date: LocalDate,
    today: LocalDate,
    weekView: Boolean,
    week: DietUiState,
    onSelect: (LocalDate) -> Unit,
    onToday: () -> Unit,
    onWeekView: (Boolean) -> Unit,
    onImport: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dates = weekOf(date)
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                if (weekView) {
                    IconButton(onClick = { onSelect(date.minusWeeks(1)) }) { Icon(LineIcons.ChevronLeft, contentDescription = "上一周") }
                    val first = dates.first()
                    val last = dates.last()
                    val end = if (last.month == first.month) "${last.dayOfMonth}日" else last.format(mealDateFormatter)
                    // 窄屏放不下「11月30日 – 12月6日」时换成数字短格式
                    var fullFits by remember(first) { mutableStateOf(true) }
                    Text(
                        if (fullFits) "${first.format(mealDateFormatter)} – $end"
                        else "${first.monthValue}/${first.dayOfMonth} – ${last.monthValue}/${last.dayOfMonth}",
                        Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (fullFits && it.hasVisualOverflow) fullFits = false },
                    )
                    IconButton(onClick = { onSelect(date.plusWeeks(1)) }) { Icon(LineIcons.ChevronRight, contentDescription = "下一周") }
                } else {
                    Text(date.format(mealDateFormatter), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(10.dp))
                    // 窄屏放不下时整个隐藏星期（下面的星期条已高亮当天），同日程页 WeekHeader
                    var weekdayFits by remember { mutableStateOf(true) }
                    Text(
                        date.format(mealWeekdayFormatter),
                        Modifier
                            .weight(1f, fill = false)
                            .alpha(if (weekdayFits) 1f else 0f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        onTextLayout = { weekdayFits = !it.hasVisualOverflow },
                    )
                    Spacer(Modifier.width(10.dp))
                    if (date == today) Tag("今天", colors.primaryContainer, colors.onPrimaryContainer)
                }
            }
            if (!weekView && date != today) {
                OutlinedButton(onClick = onToday, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("今天") }
                Spacer(Modifier.width(4.dp))
            }
            // 88dp：360dp 屏周视图要给日期区间留出位置（每格仍放得下一个字）
            SingleChoiceSegmentedButtonRow(Modifier.width(88.dp).height(36.dp)) {
                listOf("日", "周").forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = weekView == (i == 1),
                        onClick = { onWeekView(i == 1) },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                        icon = {},
                    ) { Text(label) }
                }
            }
            ImportEntryButton(onImport)
        }
        if (!weekView) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                dates.forEachIndexed { i, day ->
                    val selected = day == date
                    val meals = week.week?.get(day).orEmpty()
                    val statuses = meals.map { week.weekStatus(day, it) }
                    val dots = "●".repeat(statuses.count { it == MealStatus.EATEN }) + "○".repeat(statuses.count { it == MealStatus.PLANNED })
                    Surface(
                        onClick = { onSelect(day) },
                        modifier = Modifier
                            .weight(1f)
                            .height(60.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) colors.primary else colors.surface,
                        contentColor = when {
                            selected -> colors.onPrimary
                            day == today -> colors.primary
                            else -> colors.onSurfaceVariant
                        },
                        border = if (day == today && !selected) BorderStroke(1.5.dp, colors.primary) else null,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text(weekLabels[i], style = MaterialTheme.typography.bodySmall)
                            Text("${day.dayOfMonth}", style = MaterialTheme.typography.titleMedium, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                            Text(
                                dots.take(5).ifEmpty { " " },
                                fontSize = 8.sp,
                                lineHeight = 10.sp,
                                color = if (selected) colors.onPrimary else colors.primary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DaySummary(state: DietUiState) {
    val statuses = state.rows.map { state.statusOf(it) }
    val parts = buildList {
        add("已吃 ${statuses.count { it == MealStatus.EATEN }}")
        add("已计划 ${statuses.count { it == MealStatus.PLANNED }}")
        add("待定 ${statuses.count { it == null }}")
        statuses.count { it == MealStatus.MISSED }.takeIf { it > 0 }?.let { add("没吃 $it") }
    }
    Text(
        parts.joinToString(" · "),
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 日视图的一行：左侧时间栏（取自匹配的日程）+ 按推导状态分四种样式。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MealRowItem(row: MealRow, status: MealStatus?, onClick: () -> Unit, onConfirm: () -> Unit, onEaten: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    val meal = row.meal
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
    ) {
        Text(
            row.start?.let { formatMinute(it) }.orEmpty(),
            Modifier
                .width(48.dp)
                .padding(top = 12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        val cardModifier = Modifier.weight(1f)
        when {
            meal == null || status == null -> Row(
                cardModifier
                    .heightIn(min = 44.dp)
                    .clip(shape)
                    .drawBehind {
                        drawRoundRect(
                            colors.outlineVariant,
                            cornerRadius = CornerRadius(12.dp.toPx()),
                            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                        )
                    }
                    .clickable(onClick = onClick)
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(row.slot, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(8.dp))
                Text("待定", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                ActionHint("＋ 记一笔")
            }

            status == MealStatus.PLANNED -> Surface(onClick, cardModifier, shape = shape, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MealTitle(row.slot, MealStatus.PLANNED.label, meal.source, FontWeight.Bold)
                    Text(meal.dishes, style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onConfirm, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("改一改再确认") }
                        Button(onClick = onEaten, contentPadding = PaddingValues(horizontal = 14.dp)) {
                            Icon(LineIcons.Check, contentDescription = null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("吃了")
                        }
                    }
                }
            }

            status == MealStatus.EATEN -> Surface(onClick, cardModifier, shape = shape, color = colors.surfaceContainerHigh, contentColor = colors.onSurfaceVariant) {
                Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)) {
                    Icon(LineIcons.Check, contentDescription = "已吃", Modifier.padding(top = 2.dp).size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MealTitle(row.slot, MealStatus.EATEN.label, meal.source, FontWeight.Medium)
                        Text(meal.dishes, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                        if (meal.tags.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                meal.tags.forEach { Tag(it, colors.surfaceContainerLowest, colors.onSurface) }
                            }
                        }
                        if (meal.note.isNotEmpty()) Text(meal.note, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            else -> Surface(onClick, cardModifier, shape = shape, color = colors.surfaceContainer, contentColor = colors.onSurfaceVariant) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MealTitle(row.slot, MealStatus.MISSED.label, "", FontWeight.Medium)
                    if (meal.dishes.isNotEmpty()) {
                        Text(meal.dishes, style = MaterialTheme.typography.bodyMedium, textDecoration = TextDecoration.LineThrough)
                    }
                }
            }
        }
    }
}

@Composable
private fun MealTitle(slot: String, label: String, source: String, weight: FontWeight) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(slot, style = MaterialTheme.typography.bodyMedium, fontWeight = weight)
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            Modifier
                .clip(RoundedCornerShape(50))
                .background(colors.surfaceContainerLowest)
                .padding(horizontal = 6.dp),
            style = MaterialTheme.typography.labelSmall,
        )
        if (source.isNotEmpty()) {
            Spacer(Modifier.weight(1f))
            Text(source, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 周视图：图例 + 表头 + 周一到周日七行；整行可点，选中那天并回到日视图。只列默认四餐。 */
internal fun LazyListScope.weekItems(state: DietUiState, onPickDay: (LocalDate) -> Unit) {
    item("legend") { WeekLegend() }
    item("columns") {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Spacer(Modifier.width(40.dp))
            DEFAULT_SLOTS.forEach {
                Text(
                    it,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
    items(state.weekDates, key = { "w_$it" }) { day -> WeekRow(state, day, onClick = { onPickDay(day) }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeekLegend() {
    val colors = MaterialTheme.colorScheme
    @Composable
    fun swatch(label: String, fill: androidx.compose.ui.graphics.Color?, dashed: Boolean = false) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(12.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .then(if (fill != null) Modifier.background(fill) else Modifier)
                    .then(if (dashed) Modifier.dashedBorder(colors.outline, 3.dp) else Modifier)
            )
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
    FlowRow(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        swatch("已吃", colors.surfaceContainerHigh)
        swatch("已计划", colors.primaryContainer)
        swatch("待定", null, dashed = true)
        swatch("没吃", colors.surfaceContainer)
        Row(verticalAlignment = Alignment.CenterVertically) {
            RepeatBadge()
            Spacer(Modifier.width(4.dp))
            Text("本周出现过", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun RepeatBadge() {
    val colors = MaterialTheme.colorScheme
    Text(
        "重样",
        Modifier
            .clip(RoundedCornerShape(50))
            .background(colors.tertiaryContainer)
            .padding(horizontal = 5.dp),
        style = MaterialTheme.typography.labelSmall,
        color = colors.onTertiaryContainer,
    )
}

private fun Modifier.dashedBorder(color: androidx.compose.ui.graphics.Color, radius: androidx.compose.ui.unit.Dp) = drawBehind {
    drawRoundRect(
        color,
        cornerRadius = CornerRadius(radius.toPx()),
        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
    )
}

@Composable
private fun WeekRow(state: DietUiState, day: LocalDate, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val today = day == state.today
    val meals = state.week?.get(day).orEmpty()
    val repeated = state.repeated
    Row(
        Modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 4.dp)
            .fillMaxWidth()
            .height(76.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(
            Modifier
                .width(40.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .then(if (today) Modifier.background(colors.primary) else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val content = if (today) colors.onPrimary else colors.onSurfaceVariant
            Text(weekLabels[day.dayOfWeek.value - 1], style = MaterialTheme.typography.labelSmall, color = content)
            Text("${day.dayOfMonth}", style = MaterialTheme.typography.titleSmall, fontWeight = if (today) FontWeight.Bold else FontWeight.Medium, color = content)
        }
        DEFAULT_SLOTS.forEach { slot ->
            val meal = meals.firstOrNull { it.slot == slot }
            val cell = Modifier.weight(1f).fillMaxHeight()
            if (meal == null) {
                Box(cell.dashedBorder(colors.outlineVariant, 10.dp))
                return@forEach
            }
            val status = state.weekStatus(day, meal)
            val (bg, fg) = when (status) {
                MealStatus.PLANNED -> colors.primaryContainer to colors.onPrimaryContainer
                MealStatus.EATEN -> colors.surfaceContainerHigh to colors.onSurface
                MealStatus.MISSED -> colors.surfaceContainer to colors.onSurfaceVariant
            }
            Column(
                cell
                    .clip(RoundedCornerShape(10.dp))
                    .background(bg)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    meal.dishes.ifEmpty { status.label },
                    style = MaterialTheme.typography.bodySmall,
                    color = fg,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (status == MealStatus.MISSED) TextDecoration.LineThrough else null,
                )
                if (hasRepeat(meal, repeated)) RepeatBadge()
            }
        }
    }
}
