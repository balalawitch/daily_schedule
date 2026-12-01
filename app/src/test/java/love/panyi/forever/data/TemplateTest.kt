package love.panyi.forever.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateTest {

    private fun s(id: Long, start: Int, end: Int) = Schedule(id, start, end, "事$id", "说明$id")

    @Test
    fun toSchedules_sortsAndRenumbers() {
        val t = ScheduleTemplate("周末", listOf(s(0, 600, 660), s(1, 480, 540)))
        val out = t.toSchedules(1000L)
        assertEquals(listOf(1000L, 1001L), out.map { it.id })
        assertEquals(listOf(480, 600), out.map { it.start })
        assertEquals("说明1", out[0].description)
    }

    @Test
    fun summary_countAndRange() =
        assertEquals("2 项 · 08:00–11:00", ScheduleTemplate("x", listOf(s(0, 600, 660), s(1, 480, 540))).summary())

    @Test
    fun summary_endOfDay() =
        assertEquals("1 项 · 20:50–24:00", ScheduleTemplate("x", listOf(s(0, 1250, 1440))).summary())

    @Test
    fun summary_empty() = assertEquals("0 项", ScheduleTemplate("x", emptyList()).summary())

    @Test
    fun anyOverlap_detects() {
        assertTrue(anyOverlap(listOf(s(1, 480, 540), s(2, 530, 600))))
        assertFalse(anyOverlap(listOf(s(1, 480, 540), s(2, 540, 600))))
    }

    @Test
    fun builtinTemplate_isRoutine() {
        val t = builtinTemplate()
        assertEquals(ROUTINE_NAME, t.name)
        assertFalse(anyOverlap(t.items))
    }

    @Test
    fun renameError_blank() = assertEquals("名称不能为空", renameError("  ", "周末", setOf("周末")))

    @Test
    fun renameError_sameAsCurrentIsOk() = assertNull(renameError(" 周末 ", "周末", setOf("周末", "周一")))

    @Test
    fun renameError_taken() = assertEquals("已有同名模板", renameError("周一", "周末", setOf("周末", "周一")))

    @Test
    fun renameError_builtinName() = assertEquals("已有同名模板", renameError("平常日作息", "周末", setOf("周末")))

    @Test
    fun renameError_ok() = assertNull(renameError("周六", "周末", setOf("周末", "周一")))
}
