package love.panyi.forever.data

import android.content.Context

/** 成员列表与当前成员；ViewModel 只依赖这个接口。 */
interface ProfileRepository {
    fun profiles(): List<Profile>
    fun activeId(): String
    fun saveProfiles(list: List<Profile>)
    fun saveActive(id: String)
}

/** SharedPreferences（`profiles`）实现：键 `list` 为成员数组 JSON，键 `active` 为当前成员 id。 */
class ProfileStore(context: Context) : ProfileRepository {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private var list: List<Profile>
    private var active: String

    init {
        val storedList = prefs.getString("list", null)
        val storedActive = prefs.getString("active", null)
        val (l, a) = resolveProfiles(storedList, storedActive)
        list = l
        active = a
        // 首次读取（新装或老用户升级）、列表异常（如空数组）或 active 失效时，把修正后的结果写回
        if (storedList != profilesToJson(l) || storedActive != a) {
            prefs.edit().putString("list", profilesToJson(l)).putString("active", a).apply()
        }
    }

    override fun profiles() = list

    override fun activeId() = active

    override fun saveProfiles(list: List<Profile>) {
        this.list = list
        prefs.edit().putString("list", profilesToJson(list)).apply()
    }

    override fun saveActive(id: String) {
        active = id
        prefs.edit().putString("active", id).apply()
    }
}
