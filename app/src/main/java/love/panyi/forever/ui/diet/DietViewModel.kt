package love.panyi.forever.ui.diet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import love.panyi.forever.data.Meal
import love.panyi.forever.data.MealRow
import love.panyi.forever.data.MealStatus
import love.panyi.forever.data.Profile
import love.panyi.forever.data.ProfileRepository
import love.panyi.forever.data.Schedule
import love.panyi.forever.data.ScheduleRepository
import love.panyi.forever.data.dishesError
import love.panyi.forever.data.effectiveStatus
import love.panyi.forever.data.mealPassed
import love.panyi.forever.data.mealRows
import love.panyi.forever.data.repeatedDishes
import love.panyi.forever.data.slotNameError
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** 记一顿面板：[status] 为打开时预选的状态；[start] 为匹配日程的开始分钟（显示用）。 */
data class MealEdit(val slot: String, val isNew: Boolean, val meal: Meal?, val status: MealStatus, val start: Int?)

data class DietUiState(
    val date: LocalDate,
    val nowMinute: Int,
    /** 选中日期所在周的餐食；null 表示还没加载完。 */
    val week: Map<LocalDate, List<Meal>>? = null,
    /** 选中日期的日程（用来给餐次配时间）。 */
    val schedules: List<Schedule> = emptyList(),
    /** 今天的日程（今天在本周时才读），让周视图、星期条在选中别的日子时也能按结束时间推导今天的餐。 */
    val todaySchedules: List<Schedule> = emptyList(),
    val editing: MealEdit? = null,
    val error: String? = null,
    /** 「同一顿饭也记给」的候选成员（打开面板时读取）。 */
    val others: List<Profile> = emptyList(),
    val message: String? = null,
) {
    val today: LocalDate = LocalDate.now()
    val weekDates: List<LocalDate> = weekOf(date)
    val meals get() = week?.get(date).orEmpty()
    val rows: List<MealRow> get() = mealRows(meals, schedules)
    val repeated: Set<String> get() = repeatedDishes(week.orEmpty())

    /** 选中日期某一行的推导状态；null = 待定。 */
    fun statusOf(row: MealRow): MealStatus? =
        row.meal?.let { effectiveStatus(it, mealPassed(date, today, nowMinute, row.end)) }

    /** 周视图里某天某一餐的推导状态：今天按匹配日程的结束时间，其他日期按整天判断。 */
    fun weekStatus(day: LocalDate, meal: Meal): MealStatus {
        val end = if (day == today) {
            mealRows(week?.get(today).orEmpty(), todaySchedules).firstOrNull { it.slot == meal.slot }?.end
        } else null
        return effectiveStatus(meal, mealPassed(day, today, nowMinute, end))
    }
}

fun weekOf(date: LocalDate): List<LocalDate> {
    val monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    return List(7) { monday.plusDays(it.toLong()) }
}

private fun currentMinute() = LocalTime.now().let { it.hour * 60 + it.minute }

/** 饮食页。日期由 View 调 [show] 传入（日期本身存在 ScheduleViewModel）。 */
class DietViewModel(
    private val repository: ScheduleRepository,
    private val profiles: ProfileRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DietUiState(LocalDate.now(), currentMinute()))
    val uiState: StateFlow<DietUiState> = _uiState.asStateFlow()

    private val state get() = _uiState.value

    private var weekJob: Job? = null
    private var dayJob: Job? = null
    private var todayJob: Job? = null

    init {
        viewModelScope.launch {
            while (true) {
                delay(30_000)
                _uiState.update { it.copy(nowMinute = currentMinute()) }
            }
        }
    }

    fun show(date: LocalDate) {
        if (date == state.date && weekJob != null) return
        val newWeek = weekJob == null || weekOf(date) != state.weekDates
        _uiState.update { it.copy(date = date, week = if (newWeek) null else it.week, schedules = emptyList()) }
        if (newWeek) {
            weekJob?.cancel()
            weekJob = viewModelScope.launch {
                repository.observeMeals(weekOf(date)).collect { w -> _uiState.update { it.copy(week = w) } }
            }
            todayJob?.cancel()
            _uiState.update { it.copy(todaySchedules = emptyList()) }
            val today = LocalDate.now()
            if (today in weekOf(date)) {
                todayJob = viewModelScope.launch {
                    repository.observeDay(today).collect { d -> _uiState.update { it.copy(todaySchedules = d.schedules) } }
                }
            }
        }
        dayJob?.cancel()
        dayJob = viewModelScope.launch {
            repository.observeDay(date).collect { d -> _uiState.update { it.copy(schedules = d.schedules) } }
        }
    }

    /** 打开记一顿面板；[confirm] 为 true（「改一改再确认」）时预选「已吃」。 */
    fun editMeal(slot: String, confirm: Boolean = false) {
        val row = state.rows.firstOrNull { it.slot == slot } ?: return
        val status = when {
            confirm -> MealStatus.EATEN
            row.meal != null -> state.statusOf(row)!!
            mealPassed(state.date, state.today, state.nowMinute, row.end) -> MealStatus.EATEN
            else -> MealStatus.PLANNED
        }
        open(MealEdit(slot, false, row.meal, status, row.start))
    }

    fun addMeal() {
        val status = if (state.date < state.today) MealStatus.EATEN else MealStatus.PLANNED
        open(MealEdit("", true, null, status, null))
    }

    private fun open(edit: MealEdit) {
        val active = profiles.activeId()
        _uiState.update { it.copy(editing = edit, error = null, others = profiles.profiles().filter { p -> p.id != active }) }
    }

    fun cancelEdit() = _uiState.update { it.copy(editing = null, error = null) }

    /** [status] 为 null 表示「待定」：删除这一餐。[syncTo] 为同步的成员 id。 */
    fun saveMeal(slot: String, status: MealStatus?, dishes: String, tags: List<String>, note: String, syncTo: List<String>) {
        val edit = state.editing ?: return
        if (state.week == null) return // 还没加载完：按空数据写会整天覆盖真实数据
        val name = slot.trim()
        val current = state.meals
        if (edit.isNew) {
            slotNameError(name, current.map { it.slot })?.let { e -> return _uiState.update { it.copy(error = e) } }
        }
        if (status == null) return clearMeal(name)
        dishesError(status, dishes)?.let { e -> return _uiState.update { it.copy(error = e) } }
        val text = dishes.trim()
        val old = current.firstOrNull { it.slot == name }
        val source = if (old != null && old.dishes == text) old.source else ""
        // 反馈和记一笔只在「已吃」时出现
        val eaten = status == MealStatus.EATEN
        val meal = Meal(name, text, status, if (eaten) tags else emptyList(), if (eaten) note.trim() else "", source)
        val date = state.date
        cancelEdit()
        viewModelScope.launch {
            repository.saveMeals(date, replace(current, meal))
            for (id in syncTo) {
                val theirs = repository.loadMealsOf(id, date)
                val synced = theirs.firstOrNull { it.slot == name }?.copy(dishes = text, status = status, source = source)
                    ?: Meal(name, text, status, source = source)
                repository.saveMealsOf(id, date, replace(theirs, synced))
            }
        }
    }

    fun clearMeal(slot: String) {
        if (state.week == null) return
        val date = state.date
        val meals = state.meals.filter { it.slot != slot }
        cancelEdit()
        viewModelScope.launch { repository.saveMeals(date, meals) }
    }

    /** 已计划卡片上的「吃了」。 */
    fun markEaten(slot: String) {
        if (state.week == null) return
        val meal = state.meals.firstOrNull { it.slot == slot } ?: return
        val date = state.date
        val meals = replace(state.meals, meal.copy(status = MealStatus.EATEN))
        viewModelScope.launch { repository.saveMeals(date, meals) }
    }

    fun messageShown() = _uiState.update { it.copy(message = null) }

    private fun replace(list: List<Meal>, meal: Meal): List<Meal> =
        if (list.any { it.slot == meal.slot }) list.map { if (it.slot == meal.slot) meal else it } else list + meal
}
