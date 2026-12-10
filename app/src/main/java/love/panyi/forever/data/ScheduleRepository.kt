package love.panyi.forever.data

import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** 某一天的全部数据：日程 + 后备活动（空闲块起始分钟 -> 内容）+ 完成记录（日程 id -> 记录）+ 餐食。 */
data class DayData(
    val schedules: List<Schedule>,
    val backups: Map<Int, String>,
    val records: Map<Long, ScheduleRecord> = emptyMap(),
    val meals: List<Meal> = emptyList(),
)

/** ViewModel 唯一依赖的数据接口；读取以 Flow 形式提供，数据变化时自动重新发射。 */
interface ScheduleRepository {
    fun observeDay(date: LocalDate): Flow<DayData>
    suspend fun saveSchedules(date: LocalDate, schedules: List<Schedule>)
    suspend fun saveBackups(date: LocalDate, backups: Map<Int, String>)
    suspend fun saveRecords(date: LocalDate, records: Map<Long, ScheduleRecord>)

    /** 当前成员若干天的餐食（日期 -> 当天餐食），数据变化时重新发射。 */
    fun observeMeals(dates: List<LocalDate>): Flow<Map<LocalDate, List<Meal>>>

    /** 整天覆盖写入当前成员的餐食。 */
    suspend fun saveMeals(date: LocalDate, meals: List<Meal>)

    /** 只给「同一顿饭也记给」用：读写指定成员的餐食，不改变当前成员。 */
    suspend fun loadMealsOf(profileId: String, date: LocalDate): List<Meal>
    suspend fun saveMealsOf(profileId: String, date: LocalDate, meals: List<Meal>)

    /** 已保存的日程模板；没有 Flow 观察它们，每次用到时重新读取。 */
    suspend fun loadTemplates(): List<ScheduleTemplate>
    suspend fun saveTemplates(templates: List<ScheduleTemplate>)

    /** 换成该成员的数据并让 observeDay 重新发射。只能由 ScheduleViewModel.switchProfile 调用。 */
    fun switchTo(profileId: String)

    /** 删除该成员的全部数据。只能由 ScheduleViewModel.deleteProfile 在切走之后调用。 */
    fun deleteProfileData(profileId: String)
}
