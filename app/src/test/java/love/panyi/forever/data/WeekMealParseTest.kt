package love.panyi.forever.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WeekMealParseTest {
    @Test
    fun parsesWithExplanationAndNormalizes() {
        val raw = """好的：{"title":"幼儿园食谱","days":[{"weekday":2,"meals":[{"slot":"午饭","dishes":"红烧鸡腿、小青菜"},{"slot":"上午加餐吃水果","dishes":"苹果"}]},
            {"weekday":1,"meals":[{"slot":"早餐","dishes":"牛奶"},{"slot":"早餐","dishes":"饼干"},{"slot":"","dishes":"x"},{"slot":"午餐","dishes":" "}]}]}以上"""
        val p = parseWeekMeals(raw)
        assertEquals("幼儿园食谱", p.title)
        assertEquals(listOf(1, 2), p.days.keys.toList())
        assertEquals(listOf(Meal("早餐", "牛奶、饼干", MealStatus.PLANNED, source = "幼儿园食谱")), p.days[1])
        assertEquals(listOf("午餐", "上午加餐吃水"), p.days.getValue(2).map { it.slot })
    }

    @Test
    fun emptyTitleBecomesAiImport() {
        val p = parseWeekMeals("""{"days":[{"weekday":7,"meals":[{"slot":"晚餐","dishes":"面"}]}]}""")
        assertEquals("AI 导入", p.days.getValue(7)[0].source)
    }

    @Test
    fun weekdayOutOfRangeThrows() {
        val e = assertThrows(PlanParseException::class.java) {
            parseWeekMeals("""{"days":[{"weekday":8,"meals":[{"slot":"晚餐","dishes":"面"}]}]}""")
        }
        assertFalse(e.empty)
    }

    @Test
    fun nothingFoundIsEmpty() {
        assertTrue(assertThrows(PlanParseException::class.java) { parseWeekMeals("""{"days":[{"weekday":1,"meals":[]}]}""") }.empty)
        assertFalse(assertThrows(PlanParseException::class.java) { parseWeekMeals("没有 JSON") }.empty)
    }
}
