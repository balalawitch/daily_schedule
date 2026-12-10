package love.panyi.forever.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleJsonTest {

    @Test
    fun schedules_roundTripKeepsDescription() {
        val list = listOf(Schedule(1, 420, 450, "起床", "先喝水"), Schedule(2, 480, 540, "上学"))
        assertEquals(list, schedulesFromJson(schedulesToJson(list)))
    }

    @Test
    fun schedulesFromJson_oldDataWithoutDescription() {
        val old = """[{"id":5,"start":60,"end":120,"title":"午睡"}]"""
        assertEquals(listOf(Schedule(5, 60, 120, "午睡", "")), schedulesFromJson(old))
    }

    @Test
    fun templates_roundTrip() {
        val t = listOf(ScheduleTemplate("周末", listOf(Schedule(0, 600, 660, "钢琴", "带琴谱"))))
        assertEquals(t, templatesFromJson(templatesToJson(t)))
        assertEquals(emptyList<ScheduleTemplate>(), templatesFromJson("[]"))
    }

    @Test
    fun records_roundTrip() {
        val r = mapOf(
            1L to ScheduleRecord(Completion.OVERTIME, 60, 130, "多玩了"),
            2L to ScheduleRecord(Completion.SKIPPED, 200, 230),
        )
        assertEquals(r, recordsFromJson(recordsToJson(r)))
    }

    @Test
    fun records_undoneBecomesSkipped() {
        val json = """{"5":{"status":"UNDONE","start":10,"end":20,"note":"没做"}}"""
        assertEquals(mapOf(5L to ScheduleRecord(Completion.SKIPPED, 10, 20, "没做")), recordsFromJson(json))
    }

    @Test
    fun records_unknownStatusSkipped() {
        val json = """{"1":{"status":"WHATEVER","start":0,"end":5},"2":{"status":"EARLY","start":0,"end":3}}"""
        assertEquals(mapOf(2L to ScheduleRecord(Completion.EARLY, 0, 3)), recordsFromJson(json))
    }

    @Test
    fun records_missingNoteIsEmpty() {
        assertEquals("", recordsFromJson("""{"1":{"status":"ON_TIME","start":0,"end":5}}""")[1L]!!.note)
    }
}
