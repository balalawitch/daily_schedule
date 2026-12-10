package love.panyi.forever.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MealTest {
    @Test
    fun dishesRequiredForPlannedAndEaten() {
        assertEquals("写一下吃什么", dishesError(MealStatus.PLANNED, "  "))
        assertEquals("写一下吃什么", dishesError(MealStatus.EATEN, ""))
        assertNull(dishesError(MealStatus.MISSED, ""))
        assertNull(dishesError(null, ""))
        assertEquals("最多 100 个字", dishesError(MealStatus.EATEN, "饭".repeat(101)))
        assertNull(dishesError(MealStatus.EATEN, "饭".repeat(100)))
    }

    @Test
    fun slotNameRules() {
        assertEquals("名字不能为空", slotNameError(" ", emptyList()))
        assertEquals("最多 6 个字", slotNameError("上午加餐点心水", emptyList()))
        assertEquals("这天已有「午餐」", slotNameError("午餐", emptyList()))
        assertEquals("这天已有「夜宵」", slotNameError(" 夜宵 ", listOf("夜宵")))
        assertNull(slotNameError("夜宵", listOf("早餐")))
    }

    @Test
    fun normalizeSlotSynonyms() {
        assertEquals("早餐", normalizeSlot("早饭"))
        assertEquals("早餐", normalizeSlot("早点"))
        assertEquals("午餐", normalizeSlot("午饭"))
        assertEquals("午餐", normalizeSlot("中饭"))
        assertEquals("午餐", normalizeSlot("中餐"))
        assertEquals("下午茶", normalizeSlot("点心"))
        assertEquals("下午茶", normalizeSlot("午点"))
        assertEquals("晚餐", normalizeSlot("晚饭"))
        assertEquals("上午加餐", normalizeSlot(" 上午加餐 "))
    }

    @Test
    fun mealsJsonRoundTrip() {
        val meals = listOf(
            Meal("午餐", "番茄炒蛋、米饭", MealStatus.EATEN, listOf("爱吃", "偏油"), "剩一半", "幼儿园食谱"),
            Meal("夜宵", "", MealStatus.MISSED),
        )
        assertEquals(meals, mealsFromJson(mealsToJson(meals)))
    }

    @Test
    fun mealsJsonSkipsBadEntriesAndDefaultsMissingFields() {
        val json = """[{"slot":"早餐","dishes":"粥","status":"EATEN"},{"slot":"午餐","dishes":"面","status":"WHAT"},
            {"slot":"","dishes":"x","status":"PLANNED"},{"slot":"早餐","dishes":"包子","status":"PLANNED"}]"""
        assertEquals(listOf(Meal("早餐", "粥", MealStatus.EATEN)), mealsFromJson(json))
    }
}
