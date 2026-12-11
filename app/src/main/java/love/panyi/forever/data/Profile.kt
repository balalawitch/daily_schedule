package love.panyi.forever.data

import org.json.JSONArray
import org.json.JSONObject

/** 家庭成员；每个成员的日程、记录、后备活动、模板存在各自的 prefs 文件里。 */
data class Profile(val id: String, val name: String, val emoji: String)

const val DEFAULT_PROFILE_ID = "default"
val DEFAULT_PROFILE = Profile(DEFAULT_PROFILE_ID, "我", "🙂")
val PROFILE_EMOJIS = listOf("🙂", "🐣", "👧", "👦", "👩", "👨", "👵", "👴", "🐻", "🐰", "🌟", "🌈")

private const val MAX_NAME = 10

/** 名字校验；[otherNames] 由调用方传入除自己以外的成员名。长度按 code point 计。 */
fun profileNameError(name: String, otherNames: Collection<String>): String? {
    val n = name.trim()
    return when {
        n.isEmpty() -> "名字不能为空"
        n.codePointCount(0, n.length) > MAX_NAME -> "名字最多 $MAX_NAME 个字"
        n in otherNames -> "已有同名成员"
        else -> null
    }
}

/** 新增成员默认用第一个没人用的标识，全用过就用 🙂。 */
fun defaultEmoji(used: Collection<String>) = PROFILE_EMOJIS.firstOrNull { it !in used } ?: DEFAULT_PROFILE.emoji

/** 默认成员沿用原来的 `schedule` 文件（老数据零迁移），其他成员 `schedule_<id>`。 */
fun schedulePrefsName(profileId: String) =
    if (profileId == DEFAULT_PROFILE_ID) "schedule" else "schedule_$profileId"

fun profilesToJson(list: List<Profile>): String =
    JSONArray(list.map { JSONObject().put("id", it.id).put("name", it.name).put("emoji", it.emoji) }).toString()

fun profilesFromJson(json: String): List<Profile> {
    val a = JSONArray(json)
    return (0 until a.length()).map {
        val o = a.getJSONObject(it)
        Profile(o.getString("id"), o.getString("name"), o.getString("emoji"))
    }
}

/** 读出成员列表与当前成员：没有列表（新装或老用户首次升级）给默认成员；当前 id 无效回落到第一个。 */
fun resolveProfiles(listJson: String?, active: String?): Pair<List<Profile>, String> {
    val list = listJson?.let(::profilesFromJson).orEmpty().ifEmpty { listOf(DEFAULT_PROFILE) }
    val id = active?.takeIf { a -> list.any { it.id == a } } ?: list.first().id
    return list to id
}
