package love.panyi.forever.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import love.panyi.forever.data.PROFILE_EMOJIS
import love.panyi.forever.data.Profile

/** 顶部栏上方的成员胶囊「emoji 名字 ▾」，点按打开切换面板。 */
@Composable
internal fun ProfileChip(profile: Profile?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier
            .padding(start = 16.dp, top = 8.dp)
            .height(30.dp),
        shape = RoundedCornerShape(50),
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
    ) {
        Row(Modifier.padding(start = 10.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(profile?.emoji.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(6.dp))
            Text(
                profile?.name.orEmpty(),
                Modifier.widthIn(max = 180.dp),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(LineIcons.ChevronDown, contentDescription = "切换成员", Modifier.size(16.dp))
        }
    }
}

/** 成员相关的底部面板；编辑面板打开时只显示它，两个面板不叠放。 */
@Composable
internal fun ProfileScreen(state: ScheduleUiState, viewModel: ScheduleViewModel) {
    val editing = state.editingProfile
    when {
        editing != null -> ProfileEditSheet(
            initial = editing,
            canDelete = editing.id.isNotEmpty() && state.profiles.size > 1,
            error = state.profileError,
            onSave = viewModel::saveProfile,
            onDelete = viewModel::deleteProfile,
            onDismiss = viewModel::cancelEditProfile,
        )

        state.profilesOpen -> ProfileListSheet(
            profiles = state.profiles,
            activeId = state.activeProfileId,
            onSelect = viewModel::switchProfile,
            onEdit = viewModel::editProfile,
            onAdd = viewModel::newProfile,
            onDismiss = viewModel::closeProfiles,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileListSheet(
    profiles: List<Profile>,
    activeId: String,
    onSelect: (String) -> Unit,
    onEdit: (Profile) -> Unit,
    onAdd: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerLow,
    ) {
        // 成员多或手机横屏时面板放不下，要能滚动
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("切换成员", style = MaterialTheme.typography.titleLarge)
            for (p in profiles) {
                val active = p.id == activeId
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (active) colors.primaryContainer else Color.Transparent)
                        .clickable { onSelect(p.id) }
                        .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EmojiBadge(p.emoji)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        p.name,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (active) Icon(LineIcons.Check, contentDescription = "当前成员", Modifier.size(18.dp), tint = colors.primary)
                    TextButton(onClick = { onEdit(p) }) { Text("编辑") }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .drawBehind {
                        drawRoundRect(
                            colors.outlineVariant,
                            cornerRadius = CornerRadius(16.dp.toPx()),
                            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                        )
                    }
                    .clickable(onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) {
                Text("＋ 新增成员", style = MaterialTheme.typography.labelLarge, color = colors.primary)
            }
        }
    }
}

@Composable
private fun EmojiBadge(emoji: String) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) { Text(emoji, style = MaterialTheme.typography.titleMedium) }
}

/** 新增 / 编辑共用（initial.id 为空表示新增）。名字和标识在保存前只是界面状态。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ProfileEditSheet(
    initial: Profile,
    canDelete: Boolean,
    error: String?,
    onSave: (name: String, emoji: String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var name by rememberSaveable(initial.id) { mutableStateOf(initial.name) }
    var emoji by rememberSaveable(initial.id) { mutableStateOf(initial.emoji) }
    var confirmDelete by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerLow,
    ) {
        Column(
            Modifier
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(if (initial.id.isEmpty()) "新增成员" else "编辑成员", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("名字") },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("标识", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (e in PROFILE_EMOJIS) {
                        val selected = e == emoji
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(if (selected) colors.primaryContainer else Color.Transparent)
                                .selectable(selected = selected, role = Role.RadioButton) { emoji = e },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, style = MaterialTheme.typography.titleLarge) }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (canDelete) {
                    TextButton(onClick = { confirmDelete = true }) { Text("删除成员", color = colors.error) }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("取消") }
                Button(onClick = { onSave(name, emoji) }) { Text("保存") }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除「${initial.name}」？") },
            text = { Text("${initial.name} 的全部日程、完成记录、后备活动、自定义模板和饮食记录都会被删除，无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("删除", color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}
