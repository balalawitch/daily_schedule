package love.panyi.forever.ui.schedule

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import love.panyi.forever.data.ScheduleTemplate
import love.panyi.forever.data.buildTimeline
import love.panyi.forever.data.summary
import java.time.LocalDate

/** 模板的全部界面：列表、预览、改名 / 删除 / 替换确认。状态都在 ScheduleViewModel 里。 */
@Composable
internal fun TemplateScreen(state: ScheduleUiState, viewModel: ScheduleViewModel) {
    val templates = state.templates ?: return
    val index = state.previewIndex
    if (index == null) {
        TemplateListSheet(templates, onOpen = viewModel::previewTemplate, onDismiss = viewModel::closeTemplates)
        return
    }
    val template = templates.getOrNull(index) ?: return
    val builtin = index == 0
    var confirmApply by remember(index) { mutableStateOf(false) }
    var confirmDelete by remember(index) { mutableStateOf(false) }

    TemplatePreview(
        template = template,
        date = state.date,
        builtin = builtin,
        onApply = { if (state.schedules.isEmpty()) viewModel.applyTemplate() else confirmApply = true },
        onRename = viewModel::startRename,
        onDelete = { confirmDelete = true },
        onBack = viewModel::closePreview,
    )

    if (confirmApply) {
        AlertDialog(
            onDismissRequest = { confirmApply = false },
            title = { Text("替换这天的日程？") },
            text = { Text("${monthDay(state.date)}已有 ${state.schedules.size} 项日程，套用后会整天替换，完成记录也会清空。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmApply = false
                    viewModel.applyTemplate()
                }) { Text("替换") }
            },
            dismissButton = { TextButton(onClick = { confirmApply = false }) { Text("取消") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除模板「${template.name}」？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.deleteTemplate()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }

    if (state.renaming && !builtin) {
        RenameDialog(
            initial = template.name,
            error = state.renameError,
            onSave = viewModel::renameTemplate,
            onDismiss = viewModel::cancelRename,
        )
    }
}

private fun monthDay(date: LocalDate) = "${date.monthValue}月${date.dayOfMonth}日"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TemplateListSheet(templates: List<ScheduleTemplate>, onOpen: (Int) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("模板", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
            templates.forEachIndexed { i, t ->
                Surface(
                    onClick = { onOpen(i) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceContainer,
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t.name, style = MaterialTheme.typography.titleMedium)
                            if (i == 0) {
                                Spacer(Modifier.width(8.dp))
                                Tag("内置", colors.secondaryContainer, colors.onSecondaryContainer)
                            }
                        }
                        Text(t.summary(), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                }
            }
            if (templates.size == 1) {
                Text(
                    "用 ✨ AI 导入可以生成更多模板",
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TemplatePreview(
    template: ScheduleTemplate,
    date: LocalDate,
    builtin: Boolean,
    onApply: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.surface) {
            Box(contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
                    Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            template.name,
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                        if (!builtin) {
                            TextButton(onClick = onRename) { Text("改名") }
                            TextButton(onClick = onDelete) { Text("删除", color = colors.error) }
                        }
                        TextButton(onClick = onBack) { Text("返回") }
                    }
                    // 只显示第一条到最后一条之间的块，首尾的大段空闲不展示
                    val blocks = remember(template) {
                        val first = template.items.minOfOrNull { it.start } ?: 0
                        val last = template.items.maxOfOrNull { it.end } ?: 0
                        buildTimeline(template.items).filter { it.start >= first && it.end <= last }
                    }
                    LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
                        items(blocks, key = { "b${it.start}" }) { block ->
                            TimeRow(
                                block = block,
                                backup = null,
                                done = false,
                                record = null,
                                onClick = {},
                                readOnly = true,
                                showDescription = true,
                                clickable = false,
                            )
                        }
                    }
                    HorizontalDivider()
                    Button(onClick = onApply, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("套用到 ${monthDay(date)}")
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameDialog(initial: String, error: String?, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("模板改名") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
