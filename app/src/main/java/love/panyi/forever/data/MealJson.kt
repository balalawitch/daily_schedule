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
