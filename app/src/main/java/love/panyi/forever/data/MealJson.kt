package love.panyi.forever.data

import org.json.JSONArray
import org.json.JSONObject

/** 取字符串字段并 trim；缺失或 JSON null 都视为空串。 */
private fun JSONObject.str(key: String) = if (isNull(key)) "" else optString(key).trim()

/** 一天的餐食：`[{slot,dishes,status,tags,note,source}]`。 */
fun mealsToJson(meals: List<Meal>): String {
    val array = JSONArray()
    meals.forEach {
        array.put(
            JSONObject().put("slot", it.slot).put("dishes", it.dishes).put("status", it.status.name)
                .put("tags", JSONArray(it.tags)).put("note", it.note).put("source", it.source),
        )
    }
    return array.toString()
}

/** 不认识的 status、空 slot 的条目跳过；同一 slot 重复时保留第一条。 */
fun mealsFromJson(json: String): List<Meal> {
    val array = JSONArray(json)
    val result = mutableListOf<Meal>()
    for (i in 0 until array.length()) {
        val o = array.optJSONObject(i) ?: continue
        val slot = o.str("slot")
        val status = MealStatus.entries.firstOrNull { it.name == o.str("status") }
        if (slot.isEmpty() || status == null || result.any { it.slot == slot }) continue
        val tags = o.optJSONArray("tags")?.let { t -> List(t.length()) { t.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
        result += Meal(slot, o.str("dishes"), status, tags, o.str("note"), o.str("source"))
    }
    return result
}

/** AI 识别出的一周食谱：key 1–7 = 周一–周日（升序）；每顿状态为已计划、来源为 [title]。 */
data class WeekMealPlan(val title: String, val days: Map<Int, List<Meal>>)

private fun String.takeCodePoints(n: Int): String =
    if (codePointCount(0, length) <= n) this else substring(0, offsetByCodePoints(0, n))

/**
 * 解析 `{"title","days":[{"weekday":1,"meals":[{"slot","dishes"}]}]}`：取第一个 `{` 到最后一个 `}`；
 * 餐次先同义词归一再截到 [MAX_SLOT_NAME] 个字，菜品截到 [MAX_DISHES]；同天同餐次的菜品用「、」合并；
 * 空餐次 / 空菜品丢掉；weekday 不在 1–7 抛 [PlanParseException]；一顿都没有时 `empty = true`。
 */
fun parseWeekMeals(raw: String): WeekMealPlan {
    val from = raw.indexOf('{')
    val to = raw.lastIndexOf('}')
    if (from < 0 || to <= from) throw PlanParseException("不是合法的 JSON")
    val root = try {
        JSONObject(raw.substring(from, to + 1))
    } catch (_: org.json.JSONException) {
        throw PlanParseException("不是合法的 JSON")
    }
    val days = root.optJSONArray("days") ?: throw PlanParseException("缺少 days")
    val title = root.str("title").ifEmpty { "AI 导入" }
    val result = sortedMapOf<Int, MutableList<Meal>>()
    for (i in 0 until days.length()) {
        val day = days.optJSONObject(i) ?: throw PlanParseException("days 第 ${i + 1} 项不是对象")
        val weekday = day.optInt("weekday", 0)
        if (weekday !in 1..7) throw PlanParseException("weekday 必须是 1–7")
        val meals = day.optJSONArray("meals") ?: continue
        for (j in 0 until meals.length()) {
            val o = meals.optJSONObject(j) ?: continue
            val slot = normalizeSlot(o.str("slot")).takeCodePoints(MAX_SLOT_NAME)
            val dishes = o.str("dishes")
            if (slot.isEmpty() || dishes.isEmpty()) continue
            val list = result.getOrPut(weekday) { mutableListOf() }
            val k = list.indexOfFirst { it.slot == slot }
            if (k >= 0) list[k] = list[k].copy(dishes = (list[k].dishes + "、" + dishes).takeCodePoints(MAX_DISHES))
            else list += Meal(slot, dishes.takeCodePoints(MAX_DISHES), MealStatus.PLANNED, source = title)
        }
    }
    if (result.isEmpty()) throw PlanParseException("这段文字里没有找到食谱", empty = true)
    return WeekMealPlan(title, LinkedHashMap(result))
}
