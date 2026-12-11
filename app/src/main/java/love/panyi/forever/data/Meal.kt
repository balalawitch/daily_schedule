package love.panyi.forever.data

import java.time.LocalDate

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

/**
 * 日程标题对应哪个餐次：只看 `splitTitle` 的事项名（「·」之前、去掉 ⏰），包含某餐次的关键词即算，
 * 按 [slots] 的顺序取第一个命中的；都不中返回 null。
 */
fun matchSlot(title: String, slots: List<String>): String? {
    val name = splitTitle(title).name
    return slots.firstOrNull { slot -> slotKeywords(slot).any { it in name } }
}

/** 日视图的一行：餐次、这一餐（null = 待定）、匹配到的日程起止分钟（没有为 null）。 */
data class MealRow(val slot: String, val meal: Meal?, val start: Int?, val end: Int?)

/** 没匹配到日程时默认四餐的排序锚点（只用于排序，不显示）；自定义餐次排最后。 */
private val SLOT_ANCHORS = mapOf("早餐" to 7 * 60, "午餐" to 12 * 60, "下午茶" to 15 * 60, "晚餐" to 18 * 60)

/** 默认四餐 + 当天的自定义餐次，带上各自匹配到的（最早的）日程时间，按时间排序。 */
fun mealRows(meals: List<Meal>, schedules: List<Schedule>): List<MealRow> {
    val slots = DEFAULT_SLOTS + meals.map { it.slot }.filter { it !in DEFAULT_SLOTS }.distinct()
    val sorted = schedules.sortedBy { it.start }
    return slots.map { slot ->
        val s = sorted.firstOrNull { matchSlot(it.title, slots) == slot }
        MealRow(slot, meals.firstOrNull { it.slot == slot }, s?.start, s?.end)
    }.sortedBy { it.start ?: SLOT_ANCHORS[it.slot] ?: DAY_MINUTES }
}

/** 这一餐的时间是否已过：比今天早的整天算过；今天看匹配日程的结束时间，没匹配到的今天不算过。 */
fun mealPassed(date: LocalDate, today: LocalDate, nowMinute: Int, end: Int?): Boolean =
    date < today || (date == today && end != null && end <= nowMinute)

/** 时间过了的「已计划」自动算已吃（只推导，不改存储）。 */
fun effectiveStatus(meal: Meal, passed: Boolean): MealStatus =
    if (meal.status == MealStatus.PLANNED && passed) MealStatus.EATEN else meal.status

/** 推导状态为已吃 / 没吃的餐次及其推导状态（AI 导入不覆盖它们）。 */
fun settledSlots(meals: List<Meal>, schedules: List<Schedule>, date: LocalDate, today: LocalDate, nowMinute: Int): Map<String, MealStatus> =
    mealRows(meals, schedules).mapNotNull { row ->
        val meal = row.meal ?: return@mapNotNull null
        val status = effectiveStatus(meal, mealPassed(date, today, nowMinute, row.end))
        if (status == MealStatus.PLANNED) null else row.slot to status
    }.toMap()

private val DISH_SEPARATORS = Regex("[、，,；;\\s和]+")

fun splitDishes(dishes: String): List<String> = dishes.split(DISH_SEPARATORS).map { it.trim() }.filter { it.isNotEmpty() }

/** 天天吃很正常的主食 / 饮品 / 常见水果，不算重样。 */
val STAPLES: Set<String> = setOf(
    "米饭", "白米饭", "杂粮饭", "二米饭", "馒头", "花卷", "面包", "粥", "白粥", "小米粥",
    "牛奶", "豆浆", "酸奶", "鸡蛋", "水煮蛋", "蒸蛋", "苹果", "香蕉", "梨", "橙子",
)

/** 本周里出现在两顿及以上（已计划 / 已吃）的菜，忽略 [STAPLES]。 */
fun repeatedDishes(week: Map<LocalDate, List<Meal>>): Set<String> =
    week.values.flatten()
        .filter { it.status != MealStatus.MISSED }
        .flatMap { splitDishes(it.dishes).distinct() }
        .filter { it !in STAPLES }
        .groupingBy { it }.eachCount()
        .filterValues { it >= 2 }.keys

fun hasRepeat(meal: Meal, repeated: Set<String>): Boolean =
    meal.status != MealStatus.MISSED && splitDishes(meal.dishes).any { it in repeated }

/** 导入合并的结果：当天完整的餐食、写入的、保留未覆盖的。 */
data class MergeResult(val meals: List<Meal>, val written: List<Meal>, val kept: List<Meal>)

/** 导入的每一餐：当天已有且在 [settled] 里的保留原记录；其余替换或新增为导入的这条。没提到的餐次不动。 */
fun mergeImported(existing: List<Meal>, imported: List<Meal>, settled: Set<String>): MergeResult {
    val meals = existing.toMutableList()
    val written = mutableListOf<Meal>()
    val kept = mutableListOf<Meal>()
    for (m in imported) {
        val i = meals.indexOfFirst { it.slot == m.slot }
        when {
            i >= 0 && m.slot in settled -> kept += meals[i]
            i >= 0 -> meals[i] = m.copy(status = MealStatus.PLANNED).also { written += it }
            else -> meals += m.copy(status = MealStatus.PLANNED).also { written += it }
        }
    }
    return MergeResult(meals, written, kept)
}
