package love.panyi.forever.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MealLogicTest {
    private fun s(start: Int, end: Int, title: String) = Schedule(start.toLong(), start, end, title)

    @Test
    fun matchSlotOnlyLooksAtName() {
        val slots = DEFAULT_SLOTS + "夜宵"
        assertEquals("早餐", matchSlot("⏰ 早餐 · 主食＋鸡蛋", slots))
        assertEquals("晚餐", matchSlot("吃晚饭", slots))
        assertEquals("下午茶", matchSlot("下午茶（小份） · 坐小桌", slots))
        assertEquals("夜宵", matchSlot("夜宵", slots))
        assertNull(matchSlot("刷牙 · 吃完奶和早餐再刷", slots))
        assertNull(matchSlot("在校 · 9:30 加餐、11:00 午餐", slots))
    }

    @Test
    fun builtinRoutineMatches() {
        val matched = weekdayRoutine().mapNotNull { matchSlot(it.title, DEFAULT_SLOTS) }
        assertEquals(listOf("早餐", "下午茶", "晚餐"), matched)
    }

    @Test
    fun mealRowsOrderAndTimes() {
        val meals = listOf(Meal("夜宵", "面", MealStatus.EATEN), Meal("午餐", "饭", MealStatus.PLANNED))
        val rows = mealRows(meals, listOf(s(1060, 1090, "晚餐"), s(1300, 1320, "夜宵 · 少吃"), s(1080, 1100, "晚饭")))
        assertEquals(listOf("早餐", "午餐", "下午茶", "晚餐", "夜宵"), rows.map { it.slot })
        assertEquals(MealRow("晚餐", null, 1060, 1090), rows[3])
        assertEquals(MealRow("夜宵", meals[0], 1300, 1320), rows[4])
        assertNull(rows[0].start)
    }

    @Test
    fun mealRowsTimedSlotsSortByTime() {
        val rows = mealRows(listOf(Meal("加餐", "奶", MealStatus.EATEN)), listOf(s(390, 420, "早饭"), s(700, 740, "午餐")))
        assertEquals(listOf("早餐", "午餐", "下午茶", "晚餐", "加餐"), rows.map { it.slot })
        assertEquals(390, rows[0].start)
    }

    @Test
    fun effectiveStatusRules() {
        val today = LocalDate.of(2026, 12, 10)
        val p = Meal("午餐", "饭", MealStatus.PLANNED)
        assertTrue(mealPassed(today.minusDays(1), today, 0, null))
        assertTrue(mealPassed(today, today, 700, 700))
        assertFalse(mealPassed(today, today, 699, 700))
        assertFalse(mealPassed(today, today, 1439, null))
        assertFalse(mealPassed(today.plusDays(1), today, 0, null))
        assertEquals(MealStatus.EATEN, effectiveStatus(p, true))
        assertEquals(MealStatus.PLANNED, effectiveStatus(p, false))
        assertEquals(MealStatus.MISSED, effectiveStatus(p.copy(status = MealStatus.MISSED), true))
    }

    @Test
    fun settledSlotsIncludeAutoEatenToday() {
        val today = LocalDate.of(2026, 12, 10)
        val meals = listOf(
            Meal("早餐", "粥", MealStatus.PLANNED), Meal("午餐", "饭", MealStatus.PLANNED),
            Meal("晚餐", "面", MealStatus.MISSED), Meal("下午茶", "果", MealStatus.PLANNED),
        )
        val schedules = listOf(s(450, 480, "早餐"), s(900, 930, "下午茶"))
        assertEquals(
            mapOf("早餐" to MealStatus.EATEN, "晚餐" to MealStatus.MISSED),
            settledSlots(meals, schedules, today, today, 600),
        )
        assertEquals(
            mapOf("早餐" to MealStatus.EATEN, "午餐" to MealStatus.EATEN, "晚餐" to MealStatus.MISSED, "下午茶" to MealStatus.EATEN),
            settledSlots(meals, emptyList(), today.minusDays(1), today, 0),
        )
    }

    @Test
    fun repeatedDishesIgnoresStaplesAndMissed() {
        val d = LocalDate.of(2026, 12, 7)
        val week = mapOf(
            d to listOf(Meal("午餐", "番茄炒蛋、米饭", MealStatus.EATEN), Meal("晚餐", "红烧鱼", MealStatus.MISSED)),
            d.plusDays(3) to listOf(Meal("午餐", "番茄炒蛋，蒜蓉西兰花 米饭", MealStatus.PLANNED), Meal("晚餐", "红烧鱼", MealStatus.EATEN)),
        )
        assertEquals(setOf("番茄炒蛋"), repeatedDishes(week))
        assertEquals(listOf("番茄炒蛋", "蒜蓉西兰花", "米饭"), splitDishes("番茄炒蛋，蒜蓉西兰花 米饭"))
        assertTrue(hasRepeat(week.getValue(d)[0], setOf("番茄炒蛋")))
        assertFalse(hasRepeat(week.getValue(d)[1], setOf("番茄炒蛋")))
    }

    @Test
    fun mergeImportedKeepsSettledAndUntouched() {
        val existing = listOf(
            Meal("早餐", "粥", MealStatus.EATEN, listOf("爱吃")), Meal("午餐", "旧", MealStatus.PLANNED), Meal("夜宵", "面", MealStatus.PLANNED),
        )
        val imported = listOf(
            Meal("早餐", "奶", MealStatus.PLANNED, source = "幼儿园食谱"),
            Meal("午餐", "新", MealStatus.PLANNED, source = "幼儿园食谱"),
            Meal("下午茶", "果", MealStatus.PLANNED, source = "幼儿园食谱"),
        )
        val r = mergeImported(existing, imported, settled = setOf("早餐"))
        assertEquals(listOf("早餐"), r.kept.map { it.slot })
        assertEquals(listOf("午餐", "下午茶"), r.written.map { it.slot })
        assertEquals(existing[0], r.meals.first { it.slot == "早餐" })
        assertEquals(Meal("午餐", "新", MealStatus.PLANNED, source = "幼儿园食谱"), r.meals.first { it.slot == "午餐" })
        assertEquals(existing[2], r.meals.first { it.slot == "夜宵" })
        assertEquals(4, r.meals.size)
    }
}
