package love.panyi.forever.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.time.LocalDate

/** 按日期把日程、后备活动、完成记录和餐食以 JSON 存进 SharedPreferences；每个成员一个文件（见 [schedulePrefsName]）。 */
class ScheduleStore(context: Context, profileId: String) : ScheduleRepository {
    private val context = context.applicationContext
    private var prefs = open(profileId)

    private fun open(profileId: String) =
        context.getSharedPreferences(schedulePrefsName(profileId), Context.MODE_PRIVATE)

    /** 每次写入 +1，驱动 observeDay 重新读取。 */
    private val version = MutableStateFlow(0)

    override fun observeDay(date: LocalDate): Flow<DayData> =
        version.map { DayData(schedules(date), backups(date), records(date), meals(prefs, date)) }

    private fun schedules(date: LocalDate): List<Schedule> =
        schedulesFromJson(prefs.getString("s_$date", "[]")!!)

    override suspend fun saveSchedules(date: LocalDate, schedules: List<Schedule>) {
        prefs.edit().putString("s_$date", schedulesToJson(schedules)).apply()
        version.update { it + 1 }
    }

    private fun backups(date: LocalDate): Map<Int, String> {
        val o = JSONObject(prefs.getString("b_$date", "{}")!!)
        return o.keys().asSequence().associate { it.toInt() to o.getString(it) }
    }

    override suspend fun saveBackups(date: LocalDate, backups: Map<Int, String>) {
        val o = JSONObject()
        backups.forEach { (start, text) -> o.put(start.toString(), text) }
        prefs.edit().putString("b_$date", o.toString()).apply()
        version.update { it + 1 }
    }

    private fun records(date: LocalDate): Map<Long, ScheduleRecord> =
        recordsFromJson(prefs.getString("r_$date", "{}")!!)

    override suspend fun saveRecords(date: LocalDate, records: Map<Long, ScheduleRecord>) {
        prefs.edit().putString("r_$date", recordsToJson(records)).apply()
        version.update { it + 1 }
    }

    private fun meals(p: SharedPreferences, date: LocalDate): List<Meal> =
        mealsFromJson(p.getString("m_$date", "[]")!!)

    override fun observeMeals(dates: List<LocalDate>): Flow<Map<LocalDate, List<Meal>>> =
        version.map { dates.associateWith { meals(prefs, it) } }

    override suspend fun saveMeals(date: LocalDate, meals: List<Meal>) {
        prefs.edit().putString("m_$date", mealsToJson(meals)).apply()
        version.update { it + 1 }
    }

    override suspend fun loadMealsOf(profileId: String, date: LocalDate): List<Meal> = meals(open(profileId), date)

    override suspend fun saveMealsOf(profileId: String, date: LocalDate, meals: List<Meal>) {
        open(profileId).edit().putString("m_$date", mealsToJson(meals)).apply()
    }

    override suspend fun loadTemplates(): List<ScheduleTemplate> =
        templatesFromJson(prefs.getString("templates", "[]")!!)

    override suspend fun saveTemplates(templates: List<ScheduleTemplate>) {
        prefs.edit().putString("templates", templatesToJson(templates)).apply()
    }

    override fun switchTo(profileId: String) {
        prefs = open(profileId)
        version.update { it + 1 }
    }

    override fun deleteProfileData(profileId: String) {
        // 先同步清空，刷掉还没落盘的 apply()，免得文件被重新写出来
        open(profileId).edit().clear().commit()
        context.deleteSharedPreferences(schedulePrefsName(profileId))
    }
}
