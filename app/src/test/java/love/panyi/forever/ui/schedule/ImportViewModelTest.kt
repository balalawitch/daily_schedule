package love.panyi.forever.ui.schedule

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import love.panyi.forever.data.AiEngine
import love.panyi.forever.data.AiSettings
import love.panyi.forever.data.CloudConfig
import love.panyi.forever.data.DayData
import love.panyi.forever.data.Meal
import love.panyi.forever.data.MealStatus
import love.panyi.forever.data.PlanParseException
import love.panyi.forever.data.Schedule
import love.panyi.forever.data.ScheduleGenerator
import love.panyi.forever.data.ScheduleRecord
import love.panyi.forever.data.ScheduleRepository
import love.panyi.forever.data.ScheduleTemplate
import love.panyi.forever.data.WeekMealPlan
import love.panyi.forever.ui.diet.weekOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

private class MealRepo : ScheduleRepository {
    val meals = mutableMapOf<LocalDate, List<Meal>>()
    private val version = MutableStateFlow(0)

    override fun observeDay(date: LocalDate): Flow<DayData> = version.map { DayData(emptyList(), emptyMap(), meals = meals[date].orEmpty()) }
    override fun observeMeals(dates: List<LocalDate>) = version.map { dates.associateWith { meals[it].orEmpty() } }
    override suspend fun saveMeals(date: LocalDate, meals: List<Meal>) {
        this.meals[date] = meals
        version.update { it + 1 }
    }

    override suspend fun loadMealsOf(profileId: String, date: LocalDate) = emptyList<Meal>()
    override suspend fun saveMealsOf(profileId: String, date: LocalDate, meals: List<Meal>) {}
    override suspend fun saveSchedules(date: LocalDate, schedules: List<Schedule>) {}
    override suspend fun saveBackups(date: LocalDate, backups: Map<Int, String>) {}
    override suspend fun saveRecords(date: LocalDate, records: Map<Long, ScheduleRecord>) {}
    override suspend fun loadTemplates(): List<ScheduleTemplate> = emptyList()
    override suspend fun saveTemplates(templates: List<ScheduleTemplate>) {}
    override fun switchTo(profileId: String) {}
    override fun deleteProfileData(profileId: String) {}
}

private class FakeSettings : AiSettings {
    override val engine = AiEngine.CLOUD
    override fun selectEngine(e: AiEngine) {}
    override fun cloudConfig() = CloudConfig("https://x", "k", "m")
    override fun saveCloudConfig(c: CloudConfig) {}
}

private class FakeGenerator(private val plan: WeekMealPlan, private val failFirst: Boolean = false) : ScheduleGenerator {
    val mealHints = mutableListOf<String?>()
    var scheduleCalls = 0

    override suspend fun generate(text: String, retryHint: String?): List<ScheduleTemplate> {
        scheduleCalls++
        return listOf(ScheduleTemplate("每天", listOf(Schedule(1, 600, 660, "钢琴"))))
    }

    override suspend fun generateWeekMeals(text: String, retryHint: String?): WeekMealPlan {
        mealHints += retryHint
        if (failFirst && mealHints.size == 1) throw PlanParseException("x")
        return plan
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ImportViewModelTest {
    private val monday = weekOf(LocalDate.now()).first()
    private val plan = WeekMealPlan(
        "幼儿园食谱",
        linkedMapOf(
            1 to listOf(Meal("早餐", "奶", MealStatus.PLANNED, source = "幼儿园食谱"), Meal("午餐", "番茄炒蛋", MealStatus.PLANNED, source = "幼儿园食谱")),
            3 to listOf(Meal("午餐", "咖喱饭", MealStatus.PLANNED, source = "幼儿园食谱")),
        ),
    )
    private lateinit var repo: MealRepo

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        repo = MealRepo().apply { meals[monday] = listOf(Meal("早餐", "粥", MealStatus.EATEN, listOf("爱吃"))) }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm(generator: ScheduleGenerator) = ImportViewModel(repo, FakeSettings()) { _, _ -> generator }

    @Test
    fun mealModeGeneratesPreviewWithKept() {
        val vm = vm(FakeGenerator(plan))
        vm.openMeals(monday)
        vm.generate("本周食谱")
        val s = vm.uiState.value
        assertEquals(ImportMode.MEALS, s.mode)
        assertEquals(plan, s.mealPreview)
        assertEquals(mapOf("早餐" to MealStatus.EATEN), s.kept[1])
        assertEquals(emptyMap<String, MealStatus>(), s.kept[3].orEmpty())
        assertFalse(s.open)
    }

    @Test
    fun keptCarriesMissedStatus() {
        repo.meals[monday.plusDays(2)] = listOf(Meal("午餐", "", MealStatus.MISSED))
        val vm = vm(FakeGenerator(plan))
        vm.openMeals(monday)
        vm.generate("本周食谱")
        assertEquals(mapOf("午餐" to MealStatus.MISSED), vm.uiState.value.kept[3])
    }

    @Test
    fun saveWeekMealsKeepsEatenMeals() {
        val vm = vm(FakeGenerator(plan))
        vm.openMeals(monday)
        vm.generate("本周食谱")
        vm.saveWeekMeals()
        assertEquals(
            listOf(Meal("早餐", "粥", MealStatus.EATEN, listOf("爱吃")), Meal("午餐", "番茄炒蛋", MealStatus.PLANNED, source = "幼儿园食谱")),
            repo.meals[monday],
        )
        assertEquals(listOf(Meal("午餐", "咖喱饭", MealStatus.PLANNED, source = "幼儿园食谱")), repo.meals[monday.plusDays(2)])
        assertEquals("已写入 2 顿", vm.uiState.value.message)
        assertNull(vm.uiState.value.mealPreview)
    }

    @Test
    fun previewEditAndDeleteMeal() {
        val vm = vm(FakeGenerator(plan))
        vm.openMeals(monday)
        vm.generate("本周食谱")
        vm.editPreviewMeal("午餐")
        vm.savePreviewMeal("鸡肉饭")
        assertEquals("鸡肉饭", vm.uiState.value.mealPreview!!.days.getValue(1)[1].dishes)
        vm.selectMealTab(1)
        vm.editPreviewMeal("午餐")
        vm.savePreviewMeal(" ")
        assertEquals("写一下吃什么", vm.uiState.value.mealError)
        vm.deletePreviewMeal()
        assertEquals(listOf(1), vm.uiState.value.mealPreview!!.days.keys.toList())
        assertEquals(0, vm.uiState.value.mealTab)
        assertNull(vm.uiState.value.editingMeal)
    }

    @Test
    fun scheduleModeUnchanged() {
        val generator = FakeGenerator(plan)
        val vm = vm(generator)
        vm.open()
        vm.generate("每天弹钢琴")
        assertEquals(ImportMode.SCHEDULE, vm.uiState.value.mode)
        assertEquals(1, generator.scheduleCalls)
        assertEquals("每天", vm.uiState.value.preview!!.single().name)
        assertNull(vm.uiState.value.mealPreview)
    }

    @Test
    fun mealParseErrorRetriesOnce() {
        val generator = FakeGenerator(plan, failFirst = true)
        val vm = vm(generator)
        vm.openMeals(monday)
        vm.generate("本周食谱")
        assertEquals(listOf(null, "x"), generator.mealHints)
        assertEquals(plan, vm.uiState.value.mealPreview)
    }
}
