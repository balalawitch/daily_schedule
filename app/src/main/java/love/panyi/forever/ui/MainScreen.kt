package love.panyi.forever.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import love.panyi.forever.ui.diet.DietScreen
import love.panyi.forever.ui.diet.DietViewModel
import love.panyi.forever.ui.diet.weekOf
import love.panyi.forever.ui.schedule.ImportScreen
import love.panyi.forever.ui.schedule.ImportViewModel
import love.panyi.forever.ui.schedule.LineIcons
import love.panyi.forever.ui.schedule.ProfileScreen
import love.panyi.forever.ui.schedule.ScheduleScreen
import love.panyi.forever.ui.schedule.ScheduleViewModel

private const val TAB_SCHEDULE = 0
private const val TAB_DIET = 1

/** 外壳：底部「日程 | 饮食」两个 Tab；成员面板、AI 导入挂在这一层，两个 Tab 都能打开。冷启动总是「日程」。 */
@Composable
fun MainScreen(scheduleViewModel: ScheduleViewModel, dietViewModel: DietViewModel, importViewModel: ImportViewModel) {
    val state by scheduleViewModel.uiState.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(TAB_SCHEDULE) }
    val snackbar = remember { SnackbarHostState() }

    Scaffold(
        // 日程 Tab 的 Snackbar 由 ScheduleScreen 自己的 Scaffold 挂（要让开新建按钮），这里只给饮食 Tab
        snackbarHost = { if (tab == TAB_DIET) SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == TAB_SCHEDULE,
                    onClick = { tab = TAB_SCHEDULE },
                    icon = { Icon(LineIcons.Calendar, contentDescription = null) },
                    label = { Text("日程") },
                )
                NavigationBarItem(
                    selected = tab == TAB_DIET,
                    onClick = { tab = TAB_DIET },
                    icon = { Icon(LineIcons.Bowl, contentDescription = null) },
                    label = { Text("饮食") },
                )
            }
        },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .fillMaxSize()
        ) {
            if (tab == TAB_SCHEDULE) {
                ScheduleScreen(scheduleViewModel, importViewModel, snackbar, onOpenDiet = { tab = TAB_DIET })
            } else {
                DietScreen(state, scheduleViewModel, dietViewModel, onImport = { importViewModel.openMeals(weekOf(state.date).first()) })
            }
        }
    }

    ProfileScreen(state, scheduleViewModel)
    ImportScreen(importViewModel, snackbar, state.activeProfile)
}
