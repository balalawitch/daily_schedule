package love.panyi.forever.ui.schedule

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import love.panyi.forever.data.Completion
import love.panyi.forever.data.DEFAULT_PROFILE
import love.panyi.forever.data.DayData
import love.panyi.forever.data.Meal
import love.panyi.forever.data.MealStatus
import love.panyi.forever.data.Profile
import love.panyi.forever.data.ProfileRepository
import love.panyi.forever.data.Schedule
import love.panyi.forever.data.ScheduleRecord
import love.panyi.forever.data.ScheduleRepository
import love.panyi.forever.data.ScheduleTemplate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** 内存版 Store：和 ScheduleStore 一样用 version 驱动 observeDay，按成员分开存。 */
private class FakeScheduleRepository(private val loads: Boolean = true) : ScheduleRepository {
    val schedules = mutableMapOf<String, MutableMap<LocalDate, List<Schedule>>>()
    val records = mutableMapOf<LocalDate, Map<Long, ScheduleRecord>>()
    val calls = mutableListOf<String>()
    private var profile = DEFAULT_PROFILE.id
    private val version = MutableStateFlow(0)

    override fun observeDay(date: LocalDate): Flow<DayData> =
        if (loads) version.map { DayData(schedules[profile]?.get(date).orEmpty(), emptyMap(), records[date].orEmpty(), meals[profile]?.get(date).orEmpty()) }
        else flow { awaitCancellation() }

    override suspend fun saveSchedules(date: LocalDate, schedules: List<Schedule>) {
        calls += "saveSchedules"
        this.schedules.getOrPut(profile) { mutableMapOf() }[date] = schedules
        version.update { it + 1 }
    }

    override suspend fun saveBackups(date: LocalDate, backups: Map<Int, String>) {
        calls += "saveBackups"
    }

    override suspend fun saveRecords(date: LocalDate, records: Map<Long, ScheduleRecord>) {
        calls += "saveRecords"
        this.records[date] = records
        version.update { it + 1 }
    }

    val meals = mutableMapOf<String, MutableMap<LocalDate, List<Meal>>>()

    override fun observeMeals(dates: List<LocalDate>): Flow<Map<LocalDate, List<Meal>>> =
        version.map { dates.associateWith { meals[profile]?.get(it).orEmpty() } }

    override suspend fun saveMeals(date: LocalDate, meals: List<Meal>) {
        this.meals.getOrPut(profile) { mutableMapOf() }[date] = meals
        version.update { it + 1 }
    }

    override suspend fun loadMealsOf(profileId: String, date: LocalDate) = meals[profileId]?.get(date).orEmpty()

    override suspend fun saveMealsOf(profileId: String, date: LocalDate, meals: List<Meal>) {
        this.meals.getOrPut(profileId) { mutableMapOf() }[date] = meals
    }

    override suspend fun loadTemplates(): List<ScheduleTemplate> = emptyList()
    override suspend fun saveTemplates(templates: List<ScheduleTemplate>) {}

    override fun switchTo(profileId: String) {
        calls += "switchTo:$profileId"
        profile = profileId
        version.update { it + 1 }
    }

    override fun deleteProfileData(profileId: String) {
        calls += "delete:$profileId"
    }
}

private class FakeProfileRepository(var list: List<Profile>, private var active: String) : ProfileRepository {
    override fun profiles() = list
    override fun activeId() = active
    override fun saveProfiles(list: List<Profile>) { this.list = list }
    override fun saveActive(id: String) { active = id }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ScheduleViewModelTest {
    private val baby = Profile("17", "宝宝", "🐣")
    private val today = LocalDate.now()

    // UnconfinedTestDispatcher 和真机的 Dispatchers.Main.immediate 一样：在主线程上同步恢复收集者
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(
        repo: ScheduleRepository,
        profiles: FakeProfileRepository = FakeProfileRepository(listOf(DEFAULT_PROFILE, baby), DEFAULT_PROFILE.id),
    ) = ScheduleViewModel(SavedStateHandle(), repo, profiles)

    @Test
    fun switchProfile_showsNewProfileData() {
        val nap = Schedule(1, 780, 840, "午睡")
        val repo = FakeScheduleRepository().apply { schedules[baby.id] = mutableMapOf(today to listOf(nap)) }
        val vm = viewModel(repo)

        vm.switchProfile(baby.id)

        assertEquals(baby.id, vm.uiState.value.activeProfileId)
        assertEquals(listOf(nap), vm.uiState.value.day?.schedules)
    }

    @Test
    fun deleteCurrentProfile_switchesAwayBeforeDeletingData() {
        val repo = FakeScheduleRepository()
        val vm = viewModel(repo)
        vm.switchProfile(baby.id)
        vm.editProfile(baby)

        vm.deleteProfile()

        assertEquals(listOf("switchTo:${baby.id}", "switchTo:default", "delete:${baby.id}"), repo.calls)
        assertEquals(DEFAULT_PROFILE.id, vm.uiState.value.activeProfileId)
    }

    @Test
    fun whileLoading_saveScheduleDoesNotOverwriteDay() {
        val repo = FakeScheduleRepository(loads = false)
        val vm = viewModel(repo)

        vm.saveSchedule(Schedule(0, 600, 660, "钢琴"))

        assertTrue(repo.calls.isEmpty())
    }

    @Test
    fun whileLoading_applyTemplateDoesNotOverwriteDay() {
        val repo = FakeScheduleRepository(loads = false)
        val vm = viewModel(repo)
        vm.openTemplates()
        vm.previewTemplate(0)

        vm.applyTemplate()

        assertTrue(repo.calls.isEmpty())
    }

    @Test
    fun mealOfLinksEarliestMatchingSchedule() {
        val breakfast = Schedule(1, 1, 2, "⏰ 早餐 · 坐餐桌")
        val second = Schedule(2, 3, 4, "吃早饭")
        val brush = Schedule(3, 5, 6, "刷牙 · 吃完早餐再刷")
        val dinner = Schedule(4, 7, 8, "晚餐")
        val meal = Meal("早餐", "粥", MealStatus.PLANNED, source = "食谱")
        val repo = FakeScheduleRepository().apply {
            schedules[DEFAULT_PROFILE.id] = mutableMapOf(today to listOf(breakfast, second, brush, dinner))
            meals[DEFAULT_PROFILE.id] = mutableMapOf(today to listOf(meal))
        }
        // 固定此刻为 00:03，不依赖运行测试的时间（00:00–00:01 跑会失败）
        val state = viewModel(repo).uiState.value.copy(nowMinute = 3)

        // 00:02 已结束：今天按匹配日程的结束时间推导为已吃
        assertEquals(MealLink("早餐", meal, MealStatus.EATEN), state.mealOf(breakfast))
        assertNull(state.mealOf(second))
        assertNull(state.mealOf(brush))
        assertEquals(MealLink("晚餐", null, null), state.mealOf(dinner))
    }

    @Test
    fun saveNewProfile_appendsAndSwitchesToIt() {
        val profiles = FakeProfileRepository(listOf(DEFAULT_PROFILE, baby), DEFAULT_PROFILE.id)
        val vm = viewModel(FakeScheduleRepository(), profiles)
        vm.newProfile()

        vm.saveProfile(" 爸爸 ", "🐻")

        val added = profiles.list.last()
        assertEquals("爸爸", added.name)
        assertEquals(added.id, vm.uiState.value.activeProfileId)
        assertNull(vm.uiState.value.editingProfile)
    }

    @Test
    fun saveProfile_duplicateNameIsRejected() {
        val profiles = FakeProfileRepository(listOf(DEFAULT_PROFILE, baby), DEFAULT_PROFILE.id)
        val vm = viewModel(FakeScheduleRepository(), profiles)
        vm.newProfile()

        vm.saveProfile("宝宝", "🐻")

        assertNotNull(vm.uiState.value.profileError)
        assertEquals(2, profiles.list.size)
        assertEquals(DEFAULT_PROFILE.id, vm.uiState.value.activeProfileId)
    }

    @Test
    fun deleteProfile_lastOneIsKept() {
        val repo = FakeScheduleRepository()
        val vm = viewModel(repo, FakeProfileRepository(listOf(DEFAULT_PROFILE), DEFAULT_PROFILE.id))
        vm.editProfile(DEFAULT_PROFILE)

        vm.deleteProfile()

        assertEquals(listOf(DEFAULT_PROFILE), vm.uiState.value.profiles)
        assertTrue(repo.calls.isEmpty())
    }

    @Test
    fun deleteOtherProfile_staysOnCurrent() {
        val repo = FakeScheduleRepository()
        val vm = viewModel(repo)
        vm.editProfile(baby)

        vm.deleteProfile()

        assertEquals(listOf(DEFAULT_PROFILE), vm.uiState.value.profiles)
        assertEquals(DEFAULT_PROFILE.id, vm.uiState.value.activeProfileId)
        assertEquals(listOf("delete:${baby.id}"), repo.calls)
    }

    @Test
    fun skipThenUnskip_writesAndRemovesSkippedRecord() {
        val piano = Schedule(1, 1380, 1439, "钢琴")
        val repo = FakeScheduleRepository().apply { schedules[DEFAULT_PROFILE.id] = mutableMapOf(today to listOf(piano)) }
        val vm = viewModel(repo)

        vm.skip(piano)
        assertEquals(Completion.SKIPPED, vm.uiState.value.records[piano.id]?.status)
        assertTrue(vm.uiState.value.isSkipped(piano))

        vm.unskip(piano)
        assertNull(vm.uiState.value.records[piano.id])
        assertTrue(!vm.uiState.value.isSkipped(piano))
    }
}
