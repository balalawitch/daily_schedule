package love.panyi.forever.data

/** 一顿饭的状态；「待定」就是没有记录，不是一个状态值。 */
enum class MealStatus(val label: String) { PLANNED("已计划"), EATEN("已吃"), MISSED("没吃") }

/**
 * 某天的一顿饭。[slot] 是餐次名（默认四餐之一，或「加一餐」时起的名字），一天内唯一；
 * [dishes] 是一句话菜品；[tags] 取自 [FEEDBACK_TAGS]；[source] 是来源（如「幼儿园食谱」），手动改过菜品后清空。
 */
data class Meal(
    val slot: String,
    val dishes: String,
    val status: MealStatus,
    val tags: List<String> = emptyList(),
    val note: String = "",
    val source: String = "",
)

val DEFAULT_SLOTS = listOf("早餐", "午餐", "下午茶", "晚餐")
val FEEDBACK_TAGS = listOf("爱吃", "一般", "吃得少", "偏油", "偏咸")

const val MAX_DISHES = 100
const val MAX_SLOT_NAME = 6

/** 默认四餐的同义词（含自身），用于归一 AI 输出的餐次名和匹配日程标题。 */
private val SLOT_SYNONYMS = mapOf(
    "早餐" to listOf("早餐", "早饭", "早点"),
    "午餐" to listOf("午餐", "午饭", "中饭", "中餐"),
    "下午茶" to listOf("下午茶", "点心", "午点"),
    "晚餐" to listOf("晚餐", "晚饭"),
)

/** 某餐次在日程标题里的关键词：默认四餐用同义词，其他用名字本身。 */
internal fun slotKeywords(slot: String): List<String> = SLOT_SYNONYMS[slot] ?: listOf(slot)

/** 同义词归一到默认餐次；其他名字 trim 后原样返回。 */
fun normalizeSlot(name: String): String {
    val n = name.trim()
    return SLOT_SYNONYMS.entries.firstOrNull { n in it.value }?.key ?: n
}

/** 菜品校验；[status] 为 null 表示「待定」（会删除这一餐），不校验。 */
fun dishesError(status: MealStatus?, dishes: String): String? {
    val d = dishes.trim()
    return when {
        status == null -> null
        d.length > MAX_DISHES -> "最多 $MAX_DISHES 个字"
        d.isEmpty() && status != MealStatus.MISSED -> "写一下吃什么"
        else -> null
    }
}

/** 「加一餐」的名字校验；[taken] 为当天已有的餐次，默认四餐总算已占用。 */
fun slotNameError(name: String, taken: Collection<String>): String? {
    val n = name.trim()
    return when {
        n.isEmpty() -> "名字不能为空"
        n.codePointCount(0, n.length) > MAX_SLOT_NAME -> "最多 $MAX_SLOT_NAME 个字"
        n in DEFAULT_SLOTS || n in taken -> "这天已有「$n」"
        else -> null
    }
}
