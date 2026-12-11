package love.panyi.forever.ui.diet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import love.panyi.forever.data.FEEDBACK_TAGS
import love.panyi.forever.data.MealStatus
import love.panyi.forever.data.Profile
import love.panyi.forever.data.formatMinute
import java.time.LocalDate

/** 状态分段的四项；null = 待定（保存即删除这一餐）。 */
private val STATUS_OPTIONS: List<MealStatus?> = listOf(null, MealStatus.PLANNED, MealStatus.EATEN, MealStatus.MISSED)

/** 「加一餐」名字的错误显示在名字框下，其余在菜品框下。 */
private fun isSlotNameError(error: String) = error.startsWith("这天已有") || error.startsWith("名字") || error.startsWith("最多 6")

/** 记一顿面板：状态 / 菜品 / 吃得怎么样（仅已吃）/ 同一顿饭也记给其他成员。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MealSheet(
    edit: MealEdit,
    date: LocalDate,
    others: List<Profile>,
    error: String?,
    onSave: (slot: String, status: MealStatus?, dishes: String, tags: List<String>, note: String, syncTo: List<String>) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val meal = edit.meal
    var name by remember(edit) { mutableStateOf(edit.slot) }
    var status by remember(edit) { mutableStateOf<MealStatus?>(edit.status) }
    var dishes by remember(edit) { mutableStateOf(meal?.dishes.orEmpty()) }
    var tags by remember(edit) { mutableStateOf(meal?.tags.orEmpty().toSet()) }
    var note by remember(edit) { mutableStateOf(meal?.note.orEmpty()) }
    var sync by remember(edit) { mutableStateOf(emptySet<String>()) }
    val colors = MaterialTheme.colorScheme

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val dayText = "${date.format(mealDateFormatter)} ${date.format(mealWeekdayFormatter)}" +
                (edit.start?.let { " · ${formatMinute(it)}" } ?: "")
            if (edit.isNew) {
                Text("加一餐 · $dayText", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("餐次名") },
                    placeholder = { Text("如：夜宵、上午加餐") },
                    singleLine = true,
                    isError = error != null && isSlotNameError(error),
                    supportingText = error?.takeIf { isSlotNameError(it) }?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(edit.slot, style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.width(10.dp))
                    Text(dayText, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("状态", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                // 加一餐时「待定」没有意义（还没有这一餐），不给选
                val options = if (edit.isNew) STATUS_OPTIONS.filterNotNull() else STATUS_OPTIONS
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { i, s ->
                        SegmentedButton(
                            selected = status == s,
                            onClick = { status = s },
                            shape = SegmentedButtonDefaults.itemShape(i, options.size),
                            // 不要勾选图标：360dp 屏每格只有 80dp，带图标「已计划」会折行
                            icon = {},
                        ) { Text(s?.label ?: "待定", maxLines = 1) }
                    }
                }
            }

            if (status != null) {
                val dishError = error?.takeIf { !isSlotNameError(it) }
                OutlinedTextField(
                    value = dishes,
                    onValueChange = { dishes = it },
                    label = {
                        Text(
                            when (status) {
                                MealStatus.EATEN -> "实际吃了什么"
                                MealStatus.MISSED -> "原本打算吃什么"
                                else -> "打算吃什么"
                            }
                        )
                    },
                    isError = dishError != null,
                    supportingText = { Text(dishError ?: "一句大白话就行，不用填克数和热量") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (status == MealStatus.EATEN) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("吃得怎么样（选填）", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FEEDBACK_TAGS.forEach { tag ->
                            FilterChip(
                                selected = tag in tags,
                                onClick = { tags = if (tag in tags) tags - tag else tags + tag },
                                label = { Text(tag) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        placeholder = { Text("记一笔，比如：西兰花剩了一半") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (status != null && others.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("同一顿饭也记给（家里一起吃时）", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        others.forEach { p ->
                            FilterChip(
                                selected = p.id in sync,
                                onClick = { sync = if (p.id in sync) sync - p.id else sync + p.id },
                                label = { Text("${p.emoji} ${p.name}") },
                            )
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (meal != null) TextButton(onClick = onClear) { Text("清空这顿", color = colors.error) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    onSave(name, status, dishes, FEEDBACK_TAGS.filter { it in tags }, note, others.map { it.id }.filter { it in sync })
                }) { Text("保存") }
            }
        }
    }
}
