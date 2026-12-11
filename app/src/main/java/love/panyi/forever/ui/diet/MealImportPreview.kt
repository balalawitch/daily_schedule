package love.panyi.forever.ui.diet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import love.panyi.forever.data.Meal
import love.panyi.forever.data.MealStatus
import love.panyi.forever.data.Profile
import love.panyi.forever.data.WeekMealPlan
import java.time.LocalDate

private val WEEKDAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/** AI 导入周食谱的全屏预览：按星期分 Tab，将写入的为蓝卡，已吃 / 没吃会保留的为灰卡划线。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MealImportPreview(
    plan: WeekMealPlan,
    tab: Int,
    kept: Map<Int, Map<String, MealStatus>>,
    weekStart: LocalDate?,
    profile: Profile?,
    onSelectTab: (Int) -> Unit,
    onMealClick: (String) -> Unit,
    onRegenerate: () -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val weekdays = plan.days.keys.toList()
    val weekday = weekdays.getOrNull(tab) ?: return
    val total = plan.days.values.sumOf { it.size }
    val writable = plan.days.entries.sumOf { (wd, list) -> list.count { it.slot !in kept[wd].orEmpty().keys } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.surface) {
            Box(contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
                    Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("预览本周食谱", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                        TextButton(onClick = onClose) { Text("关闭") }
                    }
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val who = profile?.let { "${it.emoji} ${it.name}" }.orEmpty()
                        val range = weekStart?.let { start ->
                            val first = start.plusDays(weekdays.first() - 1L)
                            val last = start.plusDays(weekdays.last() - 1L)
                            val end = if (last.month == first.month) "${last.dayOfMonth}日" else last.format(mealDateFormatter)
                            if (first == last) first.format(mealDateFormatter) else "${first.format(mealDateFormatter)}–$end"
                        }.orEmpty()
                        Text("识别出 ${weekdays.size} 天 · $total 顿，写入 $who 的 $range", style = MaterialTheme.typography.bodyMedium)
                        Text("点任意一顿可以改；已吃 / 没吃的不会被覆盖", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp) {
                        weekdays.forEachIndexed { i, wd ->
                            Tab(selected = i == tab, onClick = { onSelectTab(i) }, text = { Text(WEEKDAY_NAMES[wd - 1]) })
                        }
                    }
                    LazyColumn(
                        Modifier.weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(plan.days.getValue(weekday), key = { "${weekday}_${it.slot}" }) { meal ->
                            PreviewMealCard(meal, kept = kept[weekday]?.get(meal.slot), onClick = { onMealClick(meal.slot) })
                        }
                    }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onRegenerate, modifier = Modifier.weight(1f)) { Text("重新识别") }
                        Button(onClick = onSave, enabled = writable > 0, modifier = Modifier.weight(2f)) { Text("写入本周（$writable 顿）") }
                    }
                }
            }
        }
    }
}

@Composable
/** [kept] 非 null：当天原有这顿（已吃 / 没吃），保留不覆盖。 */
private fun PreviewMealCard(meal: Meal, kept: MealStatus?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    val content: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(meal.slot, style = MaterialTheme.typography.bodyMedium, fontWeight = if (kept != null) FontWeight.Medium else FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                Text(kept?.let { "${it.label} · 不覆盖" } ?: "将写为已计划", style = MaterialTheme.typography.labelSmall)
            }
            Text(
                meal.dishes,
                style = MaterialTheme.typography.bodyMedium,
                textDecoration = if (kept != null) TextDecoration.LineThrough else null,
            )
        }
    }
    // 会被保留的那顿不能改（改了也不会写入），不当按钮
    if (kept != null) {
        Surface(shape = shape, color = colors.surfaceContainerHigh, contentColor = colors.onSurfaceVariant, content = content)
    } else {
        Surface(onClick = onClick, shape = shape, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer, content = content)
    }
}

/** 预览里改一顿的菜品，或删掉这一顿。 */
@Composable
internal fun PreviewMealDialog(meal: Meal, error: String?, onSave: (String) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var dishes by remember(meal) { mutableStateOf(meal.dishes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(meal.slot) },
        text = {
            OutlinedTextField(
                value = dishes,
                onValueChange = { dishes = it },
                label = { Text("吃什么") },
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                minLines = 2,
            )
        },
        confirmButton = { TextButton(onClick = { onSave(dishes) }) { Text("保存") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("删除这一顿", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}
