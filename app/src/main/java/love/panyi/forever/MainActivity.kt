package love.panyi.forever

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import love.panyi.forever.data.AiEngine
import love.panyi.forever.data.AiSettingsStore
import love.panyi.forever.data.CloudGenerator
import love.panyi.forever.data.ProfileStore
import love.panyi.forever.data.ScheduleStore
import love.panyi.forever.ui.MainScreen
import love.panyi.forever.ui.diet.DietViewModel
import love.panyi.forever.ui.schedule.ImportViewModel
import love.panyi.forever.ui.schedule.ScheduleViewModel
import love.panyi.forever.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    private val profileStore by lazy { ProfileStore(applicationContext) }

    // 两个 ViewModel 共用同一个 ScheduleStore，保证它们看到同一份内存状态（也一起跟随成员切换）
    private val store by lazy { ScheduleStore(applicationContext, profileStore.activeId()) }

    private val viewModel: ScheduleViewModel by viewModels {
        viewModelFactory {
            initializer { ScheduleViewModel(createSavedStateHandle(), store, profileStore) }
        }
    }

    private val dietViewModel: DietViewModel by viewModels {
        viewModelFactory { initializer { DietViewModel(store, profileStore) } }
    }

    private val importViewModel: ImportViewModel by viewModels {
        viewModelFactory {
            initializer {
                ImportViewModel(store, AiSettingsStore(applicationContext)) { engine, cloud ->
                    if (engine == AiEngine.CLOUD && cloud.isComplete) CloudGenerator(cloud) else null
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                MainScreen(viewModel, dietViewModel, importViewModel)
            }
        }
    }
}
