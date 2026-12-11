package love.panyi.forever.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import love.panyi.forever.data.AiEngine
import love.panyi.forever.data.AiException
import love.panyi.forever.data.AiSettings
import love.panyi.forever.data.CloudConfig
import love.panyi.forever.data.Meal
import love.panyi.forever.data.MealStatus
import love.panyi.forever.data.WeekMealPlan
import love.panyi.forever.data.dishesError
import love.panyi.forever.data.mergeImported
import love.panyi.forever.data.settledSlots
import love.panyi.forever.data.PlanParseException
import love.panyi.forever.data.Schedule
import love.panyi.forever.data.ScheduleGenerator
import love.panyi.forever.data.ScheduleRepository
import love.panyi.forever.data.ScheduleTemplate
import love.panyi.forever.data.ROUTINE_NAME
import love.panyi.forever.data.uniqueName
import love.panyi.forever.data.validateSchedule
import java.time.LocalDate
import java.time.LocalTime

/** 导入什么：日程（存成模板）或一周食谱（写进当前周的饮食）。 */
enum class ImportMode { SCHEDULE, MEALS }

data class ImportUiState(
    /** 输入面板是否打开。 */
    val open: Boolean = false,
    val generating: Boolean = false,
    /** 输入面板里显示的错误。 */
    val error: String? = null,
    val engine: AiEngine = AiEngine.CLOUD,
    val cloud: CloudConfig = CloudConfig(),
    val showSettings: Boolean = false,
    val testing: Boolean = false,
    /** "连接成功" 或错误原因。 */
    val testResult: String? = null,
    /** 非 null 时显示预览。 */
    val preview: List<ScheduleTemplate>? = null,
    val tab: Int = 0,
    /** 预览里正在编辑的条目。 */
    val editing: Schedule? = null,
    val editError: String? = null,
    /** Snackbar 文案，显示后调用 messageShown()。 */
    val message: String? = null,
    val mode: ImportMode = ImportMode.SCHEDULE,
    /** 周食谱写入的那一周的周一。 */
    val weekStart: LocalDate? = null,
    /** 非 null 时显示周食谱预览。 */
    val mealPreview: WeekMealPlan? = null,
    /** 当前看的是 mealPreview.days 的第几天（下标）。 */
    val mealTab: Int = 0,
    /** 每天（weekday）会被保留、不覆盖的餐次 → 它的推导状态（已吃 / 没吃）。 */
    val kept: Map<Int, Map<String, MealStatus>> = emptyMap(),
    /** 预览里正在改菜品的一顿。 */
    val editingMeal: Meal? = null,
    val mealError: String? = null,
) {
    val ready get() = engine == AiEngine.CLOUD && cloud.isComplete
}

private const val MAX_INPUT = 2000

class ImportViewModel(
    private val repository: ScheduleRepository,
    private val settings: AiSettings,
    private val createGenerator: (AiEngine, CloudConfig) -> ScheduleGenerator?,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ImportUiState())
    val uiState: StateFlow<ImportUiState> = _uiState.asStateFlow()

    private val state get() = _uiState.value

    private var lastText = ""
    private var generateJob: Job? = null
    private var testJob: Job? = null
    private var saveJob: Job? = null

    /** 每次启动 / 取消生成都自增，避免被取代的旧任务在 finally 里把新任务的 generating 清掉。 */
    private var generation = 0

    fun open() = start(ImportMode.SCHEDULE, null)

    /** 饮食页的 ✨：导入一周食谱，写进 [weekStart] 那一周。 */
    fun openMeals(weekStart: LocalDate) = start(ImportMode.MEALS, weekStart)

    private fun start(mode: ImportMode, weekStart: LocalDate?) {
        _uiState.update { it.copy(open = true, error = null, mode = mode, weekStart = weekStart) }
        viewModelScope.launch {
            // Keystore 解密可能较慢，放到 IO 线程
            val (engine, cloud) = withContext(Dispatchers.IO) { settings.engine to settings.cloudConfig() }
            _uiState.update {
                val next = it.copy(engine = engine, cloud = cloud)
                next.copy(showSettings = !next.ready)
            }
        }
    }

    fun close() {
        cancelGenerate()
        _uiState.update { it.copy(open = false, error = null, showSettings = false) }
    }

    fun generate(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_INPUT) return
        lastText = trimmed
        generateJob?.cancel()
        val token = ++generation
        _uiState.update { it.copy(generating = true, error = null) }
        generateJob = viewModelScope.launch {
            try {
                val generator = createGenerator(state.engine, state.cloud)
                if (generator == null) {
                    fail("请先在设置里配置 AI 引擎")
                    return@launch
                }
                if (state.mode == ImportMode.MEALS) {
                    val plan = try {
                        generator.generateWeekMeals(trimmed, null)
                    } catch (e: PlanParseException) {
                        if (e.empty) throw e
                        generator.generateWeekMeals(trimmed, e.message)
                    }
                    val kept = keptFor(plan)
                    _uiState.update { it.copy(mealPreview = plan, mealTab = 0, kept = kept, open = false, error = null) }
                    return@launch
                }
                val result = try {
                    generator.generate(trimmed, null)
                } catch (e: PlanParseException) {
                    if (e.empty) throw e
                    generator.generate(trimmed, e.message)
                }
                _uiState.update { it.copy(preview = result, tab = 0, open = false, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: PlanParseException) {
                fail(if (e.empty) e.message.orEmpty() else "没能理解这段文字，换个说法试试：${e.message}")
            } catch (e: AiException) {
                fail(e.message.orEmpty())
            } catch (_: Exception) {
                fail("生成失败，请稍后重试")
            } finally {
                if (token == generation) _uiState.update { it.copy(generating = false) }
            }
        }
    }

    /** 失败时一律回到输入面板显示错误（重新生成失败时输入面板此前是关着的）。 */
    private fun fail(message: String) {
        _uiState.update { it.copy(error = message, open = true) }
    }

    fun cancelGenerate() {
        generation++
        generateJob?.cancel()
        generateJob = null
        _uiState.update { it.copy(generating = false) }
    }

    /**
     * 关闭预览，回到输入面板并用上次的文字重新生成：生成中在输入面板里显示进度、可取消，
     * 成功后输入面板关闭、显示新预览；失败则停在输入面板显示错误。
     */
    fun regenerate() {
        if (lastText.isEmpty()) return
        _uiState.update {
            it.copy(
                preview = null, editing = null, editError = null, tab = 0, open = true,
                mealPreview = null, mealTab = 0, kept = emptyMap(), editingMeal = null, mealError = null,
            )
        }
        generate(lastText)
    }

    fun selectTab(index: Int) {
        val size = state.preview?.size ?: return
        _uiState.update { it.copy(tab = index.coerceIn(0, size - 1), editing = null, editError = null) }
    }

    fun editItem(s: Schedule) {
        _uiState.update { it.copy(editing = s, editError = null) }
    }

    fun dismissEdit() {
        _uiState.update { it.copy(editing = null, editError = null) }
    }

    /** 按 id 替换当前组里的条目；id 不在组里则当作新增（分配组内唯一的新 id）。 */
    fun saveItem(s: Schedule) {
        val preview = state.preview ?: return
        val group = preview.getOrNull(state.tab) ?: return
        val error = validateSchedule(s, group.items)
        if (error != null) {
            _uiState.update { it.copy(editError = error) }
            return
        }
        val items = if (group.items.any { it.id == s.id }) {
            group.items.map { if (it.id == s.id) s else it }
        } else {
            group.items + s.copy(id = (group.items.maxOfOrNull { it.id } ?: -1L) + 1)
        }.sortedBy { it.start }
        val updated = preview.mapIndexed { i, t -> if (i == state.tab) t.copy(items = items) else t }
        _uiState.update { it.copy(preview = updated, editing = null, editError = null) }
    }

    fun deleteItem() {
        val editing = state.editing ?: return
        val preview = state.preview ?: return
        val updated = preview
            .mapIndexed { i, t -> if (i == state.tab) t.copy(items = t.items.filter { it.id != editing.id }) else t }
            .filter { it.items.isNotEmpty() }
        _uiState.update {
            it.copy(
                preview = updated.ifEmpty { null },
                tab = it.tab.coerceIn(0, (updated.size - 1).coerceAtLeast(0)),
                editing = null,
                editError = null,
            )
        }
    }

    fun saveTemplates() {
        val preview = state.preview ?: return
        if (saveJob?.isActive == true) return
        saveJob = viewModelScope.launch {
            val existing = repository.loadTemplates()
            val taken = existing.mapTo(mutableSetOf(ROUTINE_NAME)) { it.name }
            val added = preview.map { t ->
                val name = uniqueName(t.name, taken)
                taken += name
                t.copy(name = name)
            }
            repository.saveTemplates(existing + added)
            _uiState.update {
                it.copy(
                    preview = null,
                    tab = 0,
                    editing = null,
                    editError = null,
                    message = "已存为 ${added.size} 个模板：${added.joinToString("、") { t -> t.name }}",
                )
            }
        }
    }

    fun closePreview() {
        _uiState.update { it.copy(preview = null, tab = 0, editing = null, editError = null) }
    }

    fun openSettings() {
        _uiState.update { it.copy(showSettings = true, testResult = null) }
    }

    fun closeSettings() {
        testJob?.cancel()
        testJob = null
        _uiState.update { it.copy(showSettings = false, testing = false, testResult = null) }
    }

    /** 第①期只支持云端，其他引擎忽略。 */
    fun selectEngine(e: AiEngine) {
        if (e != AiEngine.CLOUD) return
        settings.selectEngine(e)
        _uiState.update { it.copy(engine = e) }
    }

    fun saveCloud(c: CloudConfig) {
        val trimmed = CloudConfig(c.url.trim(), c.apiKey.trim(), c.model.trim())
        viewModelScope.launch {
            withContext(Dispatchers.IO) { settings.saveCloudConfig(trimmed) }
            _uiState.update { it.copy(cloud = trimmed, error = null) }
        }
    }

    fun testCloud(c: CloudConfig) {
        val trimmed = CloudConfig(c.url.trim(), c.apiKey.trim(), c.model.trim())
        testJob?.cancel()
        _uiState.update { it.copy(testing = true, testResult = null) }
        testJob = viewModelScope.launch {
            val result = try {
                val generator = createGenerator(AiEngine.CLOUD, trimmed)
                if (generator == null) {
                    "请填写完整，地址需以 https:// 开头"
                } else {
                    generator.ping()
                    "连接成功"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                e.message.orEmpty()
            } catch (e: PlanParseException) {
                e.message.orEmpty()
            } catch (_: Exception) {
                "连接失败，请稍后重试"
            }
            _uiState.update { it.copy(testing = false, testResult = result) }
        }
    }

    fun messageShown() {
        _uiState.update { it.copy(message = null) }
    }

    // ---- 周食谱预览 ----

    /** 按当前数据算出每天会被保留的餐次（推导为已吃 / 没吃的）。 */
    private suspend fun keptFor(plan: WeekMealPlan): Map<Int, Map<String, MealStatus>> {
        val start = state.weekStart ?: return emptyMap()
        val dates = plan.days.keys.map { start.plusDays(it - 1L) }
        val meals = repository.observeMeals(dates).first()
        val today = LocalDate.now()
        val now = LocalTime.now().let { it.hour * 60 + it.minute }
        val todaySchedules = if (today in dates) repository.observeDay(today).first().schedules else emptyList()
        return plan.days.mapValues { (weekday, list) ->
            val date = start.plusDays(weekday - 1L)
            val settled = settledSlots(meals[date].orEmpty(), if (date == today) todaySchedules else emptyList(), date, today, now)
            val slots = list.map { it.slot }.toSet()
            settled.filterKeys { it in slots }
        }
    }

    fun selectMealTab(index: Int) {
        val size = state.mealPreview?.days?.size ?: return
        _uiState.update { it.copy(mealTab = index.coerceIn(0, size - 1), editingMeal = null, mealError = null) }
    }

    private fun currentWeekday() = state.mealPreview?.days?.keys?.elementAtOrNull(state.mealTab)

    fun editPreviewMeal(slot: String) {
        val weekday = currentWeekday() ?: return
        val meal = state.mealPreview?.days?.get(weekday)?.firstOrNull { it.slot == slot } ?: return
        _uiState.update { it.copy(editingMeal = meal, mealError = null) }
    }

    fun dismissPreviewMeal() = _uiState.update { it.copy(editingMeal = null, mealError = null) }

    fun savePreviewMeal(dishes: String) {
        val editing = state.editingMeal ?: return
        val weekday = currentWeekday() ?: return
        val plan = state.mealPreview ?: return
        dishesError(MealStatus.PLANNED, dishes)?.let { e -> return _uiState.update { it.copy(mealError = e) } }
        val days = plan.days.mapValues { (wd, list) ->
            if (wd == weekday) list.map { if (it.slot == editing.slot) it.copy(dishes = dishes.trim()) else it } else list
        }
        _uiState.update { it.copy(mealPreview = plan.copy(days = days), editingMeal = null, mealError = null) }
    }

    /** 删掉正在改的这一顿；一天删空就去掉这天，全删空就关掉预览。 */
    fun deletePreviewMeal() {
        val editing = state.editingMeal ?: return
        val weekday = currentWeekday() ?: return
        val plan = state.mealPreview ?: return
        val days = LinkedHashMap<Int, List<Meal>>()
        plan.days.forEach { (wd, list) ->
            val rest = if (wd == weekday) list.filter { it.slot != editing.slot } else list
            if (rest.isNotEmpty()) days[wd] = rest
        }
        _uiState.update {
            it.copy(
                mealPreview = if (days.isEmpty()) null else plan.copy(days = days),
                mealTab = it.mealTab.coerceIn(0, (days.size - 1).coerceAtLeast(0)),
                editingMeal = null,
                mealError = null,
            )
        }
    }

    fun closeMealPreview() = _uiState.update {
        it.copy(mealPreview = null, mealTab = 0, kept = emptyMap(), editingMeal = null, mealError = null)
    }

    /** 写入本周：每天重新读取当前数据再合并，已吃 / 没吃的不覆盖。 */
    fun saveWeekMeals() {
        val plan = state.mealPreview ?: return
        val start = state.weekStart ?: return
        if (saveJob?.isActive == true) return
        saveJob = viewModelScope.launch {
            val kept = keptFor(plan)
            val meals = repository.observeMeals(plan.days.keys.map { start.plusDays(it - 1L) }).first()
            var written = 0
            for ((weekday, list) in plan.days) {
                val date = start.plusDays(weekday - 1L)
                val result = mergeImported(meals[date].orEmpty(), list, kept[weekday].orEmpty().keys)
                if (result.written.isNotEmpty()) repository.saveMeals(date, result.meals)
                written += result.written.size
            }
            closeMealPreview()
            _uiState.update { it.copy(message = "已写入 $written 顿") }
        }
    }
}
