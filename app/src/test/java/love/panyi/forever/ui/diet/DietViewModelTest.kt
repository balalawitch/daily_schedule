package love.panyi.forever.ui.diet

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

/** 内存版 Store：按成员存餐食，用 version 驱动 observeMeals / observeDay。 */
private class FakeRepo(private val loads: Boolean = true) : ScheduleRepository {
    val meals = mutableMapOf<String, MutableMap<LocalDate, List<Meal>>>()
    /** 当前成员的日程（测试只用一个成员）。 */
    val schedules = mutableMapOf<LocalDate, List<Schedule>>()
    var saves = 0
    private var profile = DEFAULT_PROFILE.id
    private val version = MutableStateFlow(0)

    override fun observeDay(date: LocalDate): Flow<DayData> =
        version.map { DayData(schedules[date].orEmpty(), emptyMap(), meals = meals[profile]?.get(date).orEmpty()) }

    override fun observeMeals(dates: List<LocalDate>): Flow<Map<LocalDate, List<Meal>>> =
        if (loads) version.map { dates.associateWith { meals[profile]?.get(it).orEmpty() } }
        else flow { awaitCancellation() }

    override suspend fun saveMeals(date: LocalDate, meals: List<Meal>) {
        saves++
        this.meals.getOrPut(profile) { mutableMapOf() }[date] = meals
        version.update { it + 1 }
    }

    override suspend fun loadMealsOf(profileId: String, date: LocalDate) = meals[profileId]?.get(date).orEmpty()

    override suspend fun saveMealsOf(profileId: String, date: LocalDate, meals: List<Meal>) {
        saves++
        this.meals.getOrPut(profileId) { mutableMapOf() }[date] = meals
    }

    override suspend fun saveSchedules(date: LocalDate, schedules: List<Schedule>) {}
    override suspend fun saveBackups(date: LocalDate, backups: Map<Int, String>) {}
    override suspend fun saveRecords(date: LocalDate, records: Map<Long, ScheduleRecord>) {}
    override suspend fun loadTemplates(): List<ScheduleTemplate> = emptyList()
    override suspend fun saveTemplates(templates: List<ScheduleTemplate>) {}

    override fun switchTo(profileId: String) {
        profile = profileId
        version.update { it + 1 }
    }

    override fun deleteProfileData(profileId: String) {}
}

private class FakeProfiles(private val list: List<Profile>, private val active: String) : ProfileRepository {
    override fun profiles() = list
    override fun activeId() = active
    override fun saveProfiles(list: List<Profile>) {}
    override fun saveActive(id: String) {}
}

@OptIn(ExperimentalCoroutinesApi::class)
class DietViewModelTest {
    private val baby = Profile("17", "宝宝", "🐣")
    private val today = LocalDate.now()
    private lateinit var repo: FakeRepo
    private lateinit var vm: DietViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        repo = FakeRepo()
        vm = DietViewModel(repo, FakeProfiles(listOf(DEFAULT_PROFILE, baby), DEFAULT_PROFILE.id))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun mine(date: LocalDate = today) = repo.meals.getValue(DEFAULT_PROFILE.id).getValue(date)

    @Test
    fun saveMealWritesAndClearsSource() {
        repo.meals["default"] = mutableMapOf(today to listOf(Meal("午餐", "旧", MealStatus.PLANNED, source = "幼儿园食谱")))
        vm.show(today)
        vm.editMeal("午餐")
        vm.saveMeal("午餐", MealStatus.EATEN, " 新菜 ", listOf("爱吃"), " 剩一半 ", emptyList())
        assertEquals(listOf(Meal("午餐", "新菜", MealStatus.EATEN, listOf("爱吃"), "剩一半", "")), mine())
        assertNull(vm.uiState.value.editing)
    }

    @Test
    fun unchangedDishesKeepSource() {
        repo.meals["default"] = mutableMapOf(today to listOf(Meal("午餐", "番茄炒蛋", MealStatus.PLANNED, source = "幼儿园食谱")))
        vm.show(today)
        vm.editMeal("午餐")
        vm.saveMeal("午餐", MealStatus.EATEN, "番茄炒蛋", emptyList(), "", emptyList())
        assertEquals("幼儿园食谱", mine().single().source)
    }

    @Test
    fun invalidDishesShowsError() {
        vm.show(today)
        vm.editMeal("午餐")
        vm.saveMeal("午餐", MealStatus.EATEN, "", emptyList(), "", emptyList())
        assertEquals("写一下吃什么", vm.uiState.value.error)
        assertNotNull(vm.uiState.value.editing)
        assertEquals(0, repo.saves)
    }

    @Test
    fun pendingStatusDeletesMeal() {
        repo.meals["default"] = mutableMapOf(today to listOf(Meal("午餐", "饭", MealStatus.PLANNED), Meal("晚餐", "面", MealStatus.PLANNED)))
        vm.show(today)
        vm.editMeal("午餐")
        vm.saveMeal("午餐", null, "饭", emptyList(), "", emptyList())
        assertEquals(listOf("晚餐"), mine().map { it.slot })
        vm.editMeal("晚餐")
        vm.clearMeal("晚餐")
        assertEquals(emptyList<Meal>(), mine())
        assertNull(vm.uiState.value.editing)
    }

    @Test
    fun markEatenFlipsStatus() {
        repo.meals["default"] = mutableMapOf(today to listOf(Meal("午餐", "饭", MealStatus.PLANNED, source = "食谱")))
        vm.show(today)
        vm.markEaten("午餐")
        assertEquals(Meal("午餐", "饭", MealStatus.EATEN, source = "食谱"), mine().single())
    }

    @Test
    fun addMealValidatesSlotName() {
        vm.show(today)
        vm.addMeal()
        vm.saveMeal("午餐", MealStatus.EATEN, "奶", emptyList(), "", emptyList())
        assertEquals("这天已有「午餐」", vm.uiState.value.error)
        vm.saveMeal(" 夜宵 ", MealStatus.EATEN, "奶", emptyList(), "", emptyList())
        assertEquals(listOf(Meal("夜宵", "奶", MealStatus.EATEN)), mine())
    }

    @Test
    fun defaultStatusForNewMeal() {
        vm.show(today.minusDays(1))
        vm.editMeal("晚餐")
        assertEquals(MealStatus.EATEN, vm.uiState.value.editing!!.status)
        vm.cancelEdit()
        vm.show(today.plusDays(1))
        vm.editMeal("晚餐")
        assertEquals(MealStatus.PLANNED, vm.uiState.value.editing!!.status)
    }

    @Test
    fun confirmPreselectsEaten() {
        repo.meals["default"] = mutableMapOf(today.plusDays(1) to listOf(Meal("午餐", "饭", MealStatus.PLANNED)))
        vm.show(today.plusDays(1))
        vm.editMeal("午餐", confirm = true)
        assertEquals(MealStatus.EATEN, vm.uiState.value.editing!!.status)
    }

    @Test
    fun writesIgnoredWhileLoading() {
        val loading = FakeRepo(loads = false)
        val v = DietViewModel(loading, FakeProfiles(listOf(DEFAULT_PROFILE), DEFAULT_PROFILE.id))
        v.show(today)
        v.markEaten("午餐")
        v.editMeal("午餐")
        v.saveMeal("午餐", MealStatus.EATEN, "饭", emptyList(), "", emptyList())
        assertEquals(0, loading.saves)
    }

    @Test
    fun switchingProfileShowsOtherMeals() {
        repo.meals["17"] = mutableMapOf(today to listOf(Meal("午餐", "幼儿园午餐", MealStatus.PLANNED)))
        vm.show(today)
        assertEquals(emptyList<Meal>(), vm.uiState.value.meals)
        repo.switchTo("17")
        assertEquals(listOf("幼儿园午餐"), vm.uiState.value.meals.map { it.dishes })
    }

    @Test
    fun syncKeepsOtherProfilesFeedback() {
        repo.meals["17"] = mutableMapOf(today to listOf(Meal("晚餐", "旧", MealStatus.PLANNED, listOf("一般"), "宝宝挑食")))
        vm.show(today)
        vm.editMeal("晚餐")
        vm.saveMeal("晚餐", MealStatus.EATEN, "面条", listOf("爱吃"), "", listOf("17"))
        assertEquals(Meal("晚餐", "面条", MealStatus.EATEN, listOf("一般"), "宝宝挑食"), repo.meals.getValue("17").getValue(today).single())
    }

    @Test
    fun syncCreatesMealWithoutFeedback() {
        vm.show(today)
        vm.editMeal("晚餐")
        vm.saveMeal("晚餐", MealStatus.EATEN, "面条", listOf("爱吃"), "好吃", listOf("17"))
        assertEquals(Meal("晚餐", "面条", MealStatus.EATEN), repo.meals.getValue("17").getValue(today).single())
    }

    @Test
    fun todayKeepsPassedStatusWhenOtherDaySelected() {
        val breakfast = Meal("早餐", "粥", MealStatus.PLANNED)
        repo.meals["default"] = mutableMapOf(today to listOf(breakfast))
        repo.schedules[today] = listOf(Schedule(1, 7 * 60, 7 * 60 + 30, "早餐"))
        // 同一周里的另一天
        val other = if (today.dayOfWeek == java.time.DayOfWeek.MONDAY) today.plusDays(1) else today.minusDays(1)
        vm.show(other)
        // 固定此刻为 10:00：今天早餐 07:30 已结束
        val state = vm.uiState.value.copy(nowMinute = 10 * 60)
        assertEquals(MealStatus.EATEN, state.weekStatus(today, breakfast))
    }

    @Test
    fun editMealListsOtherProfiles() {
        vm.show(today)
        vm.editMeal("早餐")
        assertEquals(listOf(baby), vm.uiState.value.others)
        assertTrue(vm.uiState.value.rows.any { it.slot == "早餐" })
    }
}
