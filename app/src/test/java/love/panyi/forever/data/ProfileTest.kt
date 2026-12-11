package love.panyi.forever.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileTest {

    @Test
    fun nameError_cases() {
        assertEquals("名字不能为空", profileNameError("  ", emptyList()))
        assertEquals("名字最多 10 个字", profileNameError("一二三四五六七八九十一", emptyList()))
        assertNull(profileNameError("一二三四五六七八九十", emptyList()))
        // 10 个 code point
        assertNull(profileNameError("🐻🐻🐻🐻🐻🐻🐻🐻🐻🐻", emptyList()))
        assertEquals("已有同名成员", profileNameError(" 宝宝 ", listOf("我", "宝宝")))
        // 编辑自己：调用方已把自己排除
        assertNull(profileNameError("宝宝", listOf("我")))
    }

    @Test
    fun defaultEmoji_firstUnused() {
        assertEquals("🐣", defaultEmoji(listOf("🙂")))
        assertEquals("🙂", defaultEmoji(PROFILE_EMOJIS))
    }

    @Test
    fun prefsName() {
        assertEquals("schedule", schedulePrefsName("default"))
        assertEquals("schedule_123", schedulePrefsName("123"))
    }

    @Test
    fun json_roundTrip() {
        val list = listOf(DEFAULT_PROFILE, Profile("17", "宝宝", "🐣"))
        assertEquals(list, profilesFromJson(profilesToJson(list)))
    }

    @Test
    fun resolve_missingListGivesDefault() {
        assertEquals(listOf(DEFAULT_PROFILE) to "default", resolveProfiles(null, null))
        assertEquals(listOf(DEFAULT_PROFILE) to "default", resolveProfiles("[]", "x"))
    }

    @Test
    fun resolve_invalidActiveFallsBackToFirst() {
        val json = profilesToJson(listOf(Profile("17", "宝宝", "🐣"), DEFAULT_PROFILE))
        assertEquals("17", resolveProfiles(json, "gone").second)
        assertEquals("default", resolveProfiles(json, "default").second)
    }
}
