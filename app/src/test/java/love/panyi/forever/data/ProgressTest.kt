package love.panyi.forever.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressTest {

    private fun h(hour: Int, minute: Int = 0) = hour * 60 + minute

    private val tea = Schedule(1, h(16, 20), h(16, 35), "下午茶")
    private val outdoor = Schedule(2, h(16, 35), h(17, 10), "户外活动")
    private val chores = Schedule(3, h(17, 15), h(17, 35), "摆碗筷")
    private val dinner = Schedule(4, h(17, 40), h(18, 10), "⏰ 晚餐 · 坐餐桌")
    private val day = listOf(dinner, outdoor, chores, tea)

    @Test
    fun withoutRecords_passedIsDoneAndCurrentContainsNow() {
        val p = dayProgress(day, emptyMap(), h(16, 40))
        assertEquals(listOf(tea), p.done)
        assertEquals(outdoor, p.current)
        assertEquals(listOf(chores, dinner), p.upcoming)
    }

    @Test
    fun completeEarly_movesCurrentToDone() {
        val records = mapOf(outdoor.id to ScheduleRecord(Completion.EARLY, outdoor.start, h(16, 40)))
        val p = dayProgress(day, records, h(16, 40))
        assertEquals(listOf(tea, outdoor), p.done)
        assertNull(p.current)
        assertEquals(listOf(chores, dinner), p.upcoming)
    }

    @Test
    fun skippedPast_goesToSkippedOnly() {
        val p = dayProgress(day, mapOf(tea.id to ScheduleRecord(Completion.SKIPPED, tea.start, tea.end)), h(16, 40))
        assertEquals(listOf(tea), p.skipped)
        assertTrue(p.done.isEmpty())
        assertEquals(outdoor, p.current)
        assertEquals(listOf(chores, dinner), p.upcoming)
    }

    @Test
    fun skippedCurrent_leavesCurrent() {
        val p = dayProgress(day, mapOf(outdoor.id to ScheduleRecord(Completion.SKIPPED, outdoor.start, outdoor.end)), h(16, 40))
        assertEquals(listOf(outdoor), p.skipped)
        assertEquals(listOf(tea), p.done)
        assertNull(p.current)
        assertEquals(listOf(chores, dinner), p.upcoming)
    }

    @Test
    fun skippedFuture_leavesUpcoming() {
        val p = dayProgress(day, mapOf(dinner.id to ScheduleRecord(Completion.SKIPPED, dinner.start, dinner.end)), h(16, 40))
        assertEquals(listOf(dinner), p.skipped)
        assertEquals(listOf(chores), p.upcoming)
    }

    @Test
    fun unskip_fallsBackToTime() {
        // 撤销跳过 = 删掉记录
        val p = dayProgress(day, emptyMap(), h(16, 40))
        assertTrue(p.skipped.isEmpty())
        assertEquals(listOf(tea), p.done)
        assertEquals(outdoor, p.current)
    }

    @Test
    fun isSkipped_onlyForSkipped() {
        assertTrue(isSkipped(ScheduleRecord(Completion.SKIPPED, 0, 10)))
        assertFalse(isSkipped(ScheduleRecord(Completion.ON_TIME, 0, 10)))
        assertFalse(isSkipped(null))
    }

    @Test
    fun nowInGap_hasNoCurrent() {
        val p = dayProgress(day, emptyMap(), h(17, 12))
        assertNull(p.current)
        assertEquals(listOf(tea, outdoor), p.done)
    }

    @Test
    fun isDone_recordWinsOverTime() {
        assertTrue(isDone(null, passed = true))
        assertFalse(isDone(null, passed = false))
        assertTrue(isDone(ScheduleRecord(Completion.SKIPPED, 0, 10), passed = false))
        assertTrue(isDone(ScheduleRecord(Completion.ON_TIME, 0, 10), passed = false))
    }

    @Test
    fun splitTitle_namesHintAndTimed() {
        assertEquals(TitleParts("晚餐", "坐餐桌，30 分钟到点收", true), splitTitle("⏰ 晚餐 · 坐餐桌，30 分钟到点收"))
        assertEquals(TitleParts("下午茶（小份）", "坐小桌", false), splitTitle("下午茶（小份） · 坐小桌"))
        assertEquals(TitleParts("开会", null, false), splitTitle("开会"))
    }

    @Test
    fun weekdayRoutine_titlesSplitCleanly() {
        weekdayRoutine().forEach {
            val parts = splitTitle(it.title)
            assertTrue(it.title, parts.name.isNotEmpty() && !parts.name.contains('⏰'))
        }
        assertEquals(4, weekdayRoutine().count { splitTitle(it.title).timed })
    }
}
