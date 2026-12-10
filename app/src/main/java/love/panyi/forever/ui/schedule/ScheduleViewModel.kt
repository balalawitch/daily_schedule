package love.panyi.forever.ui.schedule

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import love.panyi.forever.data.Completion
import love.panyi.forever.data.DEFAULT_SLOTS
import love.panyi.forever.data.Meal
import love.panyi.forever.data.MealStatus
import love.panyi.forever.data.effectiveStatus
import love.panyi.forever.data.matchSlot
import love.panyi.forever.data.mealPassed
import love.panyi.forever.data.DEFAULT_PROFILE_ID
import love.panyi.forever.data.Profile
import love.panyi.forever.data.ProfileRepository
import love.panyi.forever.data.defaultEmoji
import love.panyi.forever.data.profileNameError
import love.panyi.forever.data.DAY_MINUTES
import love.panyi.forever.data.DayData
import love.panyi.forever.data.DayProgress
import love.panyi.forever.data.Schedule
import love.panyi.forever.data.ScheduleRecord
import love.panyi.forever.data.ScheduleRepository
import love.panyi.forever.data.ScheduleTemplate
import love.panyi.forever.data.anyOverlap
import love.panyi.forever.data.builtinTemplate
import love.panyi.forever.data.renameError
import love.panyi.forever.data.toSchedules
import love.panyi.forever.data.TimeBlock
import love.panyi.forever.data.buildTimeline
import love.panyi.forever.data.dayProgress
import love.panyi.forever.data.isDone
import love.panyi.forever.data.isSkipped
import love.panyi.forever.data.validateSchedule
import java.time.LocalDate
import java.time.LocalTime

/** 日程对应的餐次：[meal] 为 null 表示这顿还没记；[status] 为推导状态（时间过了的已计划算已吃）。 */
data class MealLink(val slot: String, val meal: Meal?, val status: MealStatus?)

data class ScheduleUiState(
    val date: LocalDate,
    val nowMinute: Int,
    /** null 表示该日期的数据尚未加载完。 */
    val day: DayData? = null,
    /** 正在编辑的日程（id == 0 表示新建）。 */
    val editingSchedule: Schedule? = null,
    val scheduleError: String? = null,
    /** 正在编辑后备活动的空闲块。 */
    val editingBackup: TimeBlock.Free? = null,
    /** 正在补记完成情况的日程。 */
    val editingRecord: Schedule? = null,
    /** 模板列表，null 表示没打开；下标 0 恒为内置模板，下标 i≥1 对应已存模板第 i-1 个。 */
    val templates: List<ScheduleTemplate>? = null,
    /** 正在预览的模板下标。 */
    val previewIndex: Int? = null,
    val renaming: Boolean = false,
    val renameError: String? = null,
    /** 待显示的 Snackbar 文案。 */
    val message: String? = null,
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String = DEFAULT_PROFILE_ID,
    /** 成员切换面板是否打开。 */
    val profilesOpen: Boolean = false,
    /** 正在新增 / 编辑的成员（id == "" 表示新增）。 */
    val editingProfile: Profile? = null,
    val profileError: String? = null,
) {
    val activeProfile get() = profiles.firstOrNull { it.id == activeProfileId }
    val schedules get() = day?.schedules.orEmpty()
    val backups get() = day?.backups.orEmpty()
    val records get() = day?.records.orEmpty()
    val meals get() = day?.meals.orEmpty()
    val timeline = buildTimeline(schedules)
    val today: LocalDate = LocalDate.now()
    val isToday get() = date == today

    /** 只有今天才有「此刻」，其他日期为 null。 */
    val progress: DayProgress? = if (isToday) dayProgress(schedules, records, nowMinute) else null

    /** 比今天早的日期整天算已过去；今天按结束时间判断。 */
    fun isPassed(s: Schedule) = date < today || (date == today && s.end <= nowMinute)

    /** 已处理过（完成或跳过），或没有记录但时间已过。 */
    fun isDone(s: Schedule) = isDone(records[s.id], isPassed(s))

    fun isSkipped(s: Schedule) = isSkipped(records[s.id])

    /** 日程标题匹配到的餐次；同一餐次只链接到最早匹配的那条日程，其余返回 null。 */
    fun mealOf(s: Schedule): MealLink? {
        val slots = DEFAULT_SLOTS + meals.map { it.slot }.filter { it !in DEFAULT_SLOTS }.distinct()
        val slot = matchSlot(s.title, slots) ?: return null
        val first = schedules.sortedBy { it.start }.firstOrNull { matchSlot(it.title, slots) == slot }
        if (first?.id != s.id) return null
        val meal = meals.firstOrNull { it.slot == slot }
        return MealLink(slot, meal, meal?.let { effectiveStatus(it, mealPassed(date, today, nowMinute, s.end)) })
    }
}

private const val KEY_DATE = "date"

private fun currentMinute() = LocalTime.now().let { it.hour * 60 + it.minute }

class ScheduleViewModel(
    private val savedState: SavedStateHandle,
    private val repository: ScheduleRepository,
    private val profileRepository: ProfileRepository,
) : ViewModel() {

    private val dateFlow = savedState.getStateFlow(KEY_DATE, LocalDate.now().toString())

    private val _uiState = MutableStateFlow(
        ScheduleUiState(
            LocalDate.parse(dateFlow.value),
            currentMinute(),
            profiles = profileRepository.profiles(),
            activeProfileId = profileRepository.activeId(),
        )
    )
    val uiState: StateFlow<ScheduleUiState> = _uiState.asStateFlow()

    private val state get() = _uiState.value

    init {
        viewModelScope.launch {
            dateFlow.collectLatest { value ->
                val date = LocalDate.parse(value)
                _uiState.update { it.copy(date = date, day = null) }
                repository.observeDay(date).collect { day -> _uiState.update { it.copy(day = day) } }
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(30_000)
                _uiState.update { it.copy(nowMinute = currentMinute()) }
            }
        }
    }

    fun selectDate(date: LocalDate) {
        savedState[KEY_DATE] = date.toString()
    }

    fun goToToday() = selectDate(LocalDate.now())

    fun newSchedule() {
        val start = if (state.isToday) state.nowMinute / 60 * 60 else 9 * 60
        editSchedule(Schedule(0, start, minOf(start + 60, DAY_MINUTES), ""))
    }

    fun editSchedule(schedule: Schedule) =
        _uiState.update { it.copy(editingSchedule = schedule, scheduleError = null, editingRecord = null) }

    fun editBackup(block: TimeBlock.Free) = _uiState.update { it.copy(editingBackup = block) }

    fun editRecord(schedule: Schedule) = _uiState.update { it.copy(editingRecord = schedule) }

    fun dismissDialog() = _uiState.update {
        it.copy(editingSchedule = null, scheduleError = null, editingBackup = null, editingRecord = null)
    }

    fun saveSchedule(s: Schedule) {
        if (state.day == null) return // 还没加载完：按空数据写会整天覆盖真实数据
        val error = validateSchedule(s, state.schedules)
        if (error != null) {
            _uiState.update { it.copy(scheduleError = error) }
            return
        }
        val saved = if (s.id == 0L) s.copy(id = System.currentTimeMillis()) else s
        writeSchedules(state.schedules.filter { it.id != saved.id } + saved)
    }

    fun deleteSchedule() {
        if (state.day == null) return // 还没加载完：按空数据写会整天覆盖真实数据
        val id = state.editingSchedule?.id ?: return
        val date = state.date
        val records = state.records - id
        writeSchedules(state.schedules.filter { it.id != id })
        viewModelScope.launch { repository.saveRecords(date, records) }
    }

    private fun writeSchedules(schedules: List<Schedule>) {
        val date = state.date
        dismissDialog()
        viewModelScope.launch { repository.saveSchedules(date, schedules) }
    }

    fun saveBackup(text: String) {
        if (state.day == null) return // 还没加载完：按空数据写会整天覆盖真实数据
        val block = state.editingBackup ?: return
        val date = state.date
        val backups = if (text.isBlank()) state.backups - block.start else state.backups + (block.start to text.trim())
        dismissDialog()
        viewModelScope.launch { repository.saveBackups(date, backups) }
    }

    /** 此刻卡上的「提前完成」：结束时间记为现在。 */
    fun completeEarly(schedule: Schedule) =
        writeRecord(schedule.id, ScheduleRecord(Completion.EARLY, schedule.start, state.nowMinute))

    fun saveRecord(record: ScheduleRecord) {
        val id = state.editingRecord?.id ?: return
        dismissDialog()
        writeRecord(id, record.copy(note = record.note.trim()))
    }

    /** 跳过：记为 SKIPPED，时间按计划。 */
    fun skip(schedule: Schedule) {
        dismissDialog()
        writeRecord(schedule.id, ScheduleRecord(Completion.SKIPPED, schedule.start, schedule.end))
    }

    /** 撤销跳过：删掉记录，状态按时间自然回落。 */
    fun unskip(schedule: Schedule) {
        if (state.day == null) return // 还没加载完：按空数据写会整天覆盖真实数据
        val date = state.date
        val records = state.records - schedule.id
        dismissDialog()
        viewModelScope.launch { repository.saveRecords(date, records) }
    }

    private fun writeRecord(id: Long, record: ScheduleRecord) {
        if (state.day == null) return // 还没加载完：按空数据写会整天覆盖真实数据
        val date = state.date
        val records = state.records + (id to record)
        viewModelScope.launch { repository.saveRecords(date, records) }
    }

    fun openTemplates() {
        viewModelScope.launch {
            val list = listOf(builtinTemplate()) + repository.loadTemplates()
            _uiState.update { it.copy(templates = list) }
        }
    }

    fun closeTemplates() = _uiState.update {
        it.copy(templates = null, previewIndex = null, renaming = false, renameError = null)
    }

    fun previewTemplate(index: Int) = _uiState.update { it.copy(previewIndex = index) }

    fun closePreview() = _uiState.update { it.copy(previewIndex = null, renaming = false, renameError = null) }

    /** 把预览中的模板整天替换到当前日期，完成记录一起清空（旧 id 已失效），后备活动不动。 */
    fun applyTemplate() {
        if (state.day == null) return // 还没加载完：按空数据写会整天覆盖真实数据
        val template = previewing() ?: return
        val schedules = template.toSchedules(System.currentTimeMillis())
        if (anyOverlap(schedules)) {
            // 先关掉模板界面，Snackbar 才不会被全屏预览挡住
            closeTemplates()
            _uiState.update { it.copy(message = "「${template.name}」里有时间重叠，无法套用") }
            return
        }
        val date = state.date
        closeTemplates()
        _uiState.update { it.copy(message = "已套用「${template.name}」到 ${date.monthValue}月${date.dayOfMonth}日") }
        viewModelScope.launch {
            repository.saveSchedules(date, schedules)
            repository.saveRecords(date, emptyMap())
        }
    }

    fun startRename() = _uiState.update { it.copy(renaming = true, renameError = null) }

    fun cancelRename() = _uiState.update { it.copy(renaming = false, renameError = null) }

    fun renameTemplate(name: String) {
        val index = state.previewIndex?.takeIf { it > 0 } ?: return
        val saved = savedTemplates()
        val current = saved[index - 1]
        val error = renameError(name, current.name, saved.mapTo(mutableSetOf()) { it.name })
        if (error != null) {
            _uiState.update { it.copy(renameError = error) }
            return
        }
        val updated = saved.toMutableList().also { it[index - 1] = current.copy(name = name.trim()) }
        writeTemplates(updated)
        _uiState.update { it.copy(renaming = false, renameError = null) }
    }

    fun deleteTemplate() {
        val index = state.previewIndex?.takeIf { it > 0 } ?: return
        val saved = savedTemplates()
        writeTemplates(saved.filterIndexed { i, _ -> i != index - 1 })
        // 回到列表，模板从列表里消失就是反馈（Snackbar 会被列表面板挡住）
        _uiState.update { it.copy(previewIndex = null) }
    }

    fun messageShown() = _uiState.update { it.copy(message = null) }

    fun openProfiles() = _uiState.update { it.copy(profilesOpen = true) }

    fun closeProfiles() = _uiState.update { it.copy(profilesOpen = false, editingProfile = null, profileError = null) }

    /**
     * 切换成员的唯一入口：先把 day 置空（加载态，不残留上一个成员的数据），再换 Store 的文件，最后存 active。日期不变。
     */
    fun switchProfile(id: String) {
        if (id == state.activeProfileId) return closeProfiles()
        // 必须先置空再 switchTo：Main.immediate 下 switchTo 会同步触发 observeDay 重新发射，
        // 新成员的数据要落在 null 之后，否则会被 null 盖掉、一直停在加载态
        _uiState.update {
            it.copy(activeProfileId = id, day = null, profilesOpen = false, editingProfile = null, profileError = null)
        }
        repository.switchTo(id)
        profileRepository.saveActive(id)
    }

    fun newProfile() = _uiState.update {
        it.copy(editingProfile = Profile("", "", defaultEmoji(it.profiles.map { p -> p.emoji })), profileError = null)
    }

    fun editProfile(p: Profile) = _uiState.update { it.copy(editingProfile = p, profileError = null) }

    /** 回到切换面板。 */
    fun cancelEditProfile() = _uiState.update { it.copy(editingProfile = null, profileError = null) }

    /** 新增的成员保存后自动切过去；编辑的回到切换面板。 */
    fun saveProfile(name: String, emoji: String) {
        val editing = state.editingProfile ?: return
        val others = state.profiles.filter { it.id != editing.id }
        val error = profileNameError(name, others.map { it.name })
        if (error != null) {
            _uiState.update { it.copy(profileError = error) }
            return
        }
        if (editing.id.isEmpty()) {
            val p = Profile(System.currentTimeMillis().toString(), name.trim(), emoji)
            writeProfiles(state.profiles + p)
            switchProfile(p.id)
        } else {
            writeProfiles(state.profiles.map { if (it.id == editing.id) it.copy(name = name.trim(), emoji = emoji) else it })
            cancelEditProfile()
        }
    }

    /** 删除正在编辑的成员：先从列表移除并（若是当前成员）切走，最后才删文件，保证没有写入落到已删文件上。 */
    fun deleteProfile() {
        val target = state.editingProfile?.takeIf { it.id.isNotEmpty() } ?: return
        if (state.profiles.size <= 1) return
        val rest = state.profiles.filter { it.id != target.id }
        writeProfiles(rest)
        cancelEditProfile()
        if (target.id == state.activeProfileId) switchProfile(rest.first().id)
        repository.deleteProfileData(target.id)
    }

    private fun writeProfiles(list: List<Profile>) {
        profileRepository.saveProfiles(list)
        _uiState.update { it.copy(profiles = list) }
    }

    private fun previewing() = state.previewIndex?.let { state.templates?.getOrNull(it) }

    /** 已存模板（去掉下标 0 的内置模板）。 */
    private fun savedTemplates() = state.templates.orEmpty().drop(1)

    private fun writeTemplates(saved: List<ScheduleTemplate>) {
        _uiState.update { it.copy(templates = listOf(builtinTemplate()) + saved) }
        viewModelScope.launch { repository.saveTemplates(saved) }
    }
}
