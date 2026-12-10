package love.panyi.forever.data

import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** 某一天的全部数据：日程 + 后备活动（空闲块起始分钟 -> 内容）+ 完成记录（日程 id -> 记录）。 */
data class DayData(
    val schedules: List<Schedule>,
    val backups: Map<Int, String>,
    val records: Map<Long, ScheduleRecord> = emptyMap(),
)

/** ViewModel 唯一依赖的数据接口；读取以 Flow 形式提供，数据变化时自动重新发射。 */
interface ScheduleRepository {
    fun observeDay(date: LocalDate): Flow<DayData>
    suspend fun saveSchedules(date: LocalDate, schedules: List<Schedule>)
    suspend fun saveBackups(date: LocalDate, backups: Map<Int, String>)
    suspend fun saveRecords(date: LocalDate, records: Map<Long, ScheduleRecord>)

    /** 已保存的日程模板；没有 Flow 观察它们，每次用到时重新读取。 */
    suspend fun loadTemplates(): List<ScheduleTemplate>
    suspend fun saveTemplates(templates: List<ScheduleTemplate>)

    /** 换成该成员的数据并让 observeDay 重新发射。只能由 ScheduleViewModel.switchProfile 调用。 */
    fun switchTo(profileId: String)

    /** 删除该成员的全部数据。只能由 ScheduleViewModel.deleteProfile 在切走之后调用。 */
    fun deleteProfileData(profileId: String)
}
