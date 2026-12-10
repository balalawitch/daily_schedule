# 第 1 期：多成员档案 + 日程状态升级 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 一台手机管理多个家庭成员（数据按成员分文件隔离），并新增「已跳过」状态（跳过 / 撤销跳过）。

**Architecture:** 先做状态（纯逻辑 → ViewModel 与弹窗 → 时间轴与此刻卡），再做成员（纯逻辑 → 存储 → ViewModel → 界面）。成员切换由 `ScheduleStore.switchTo` 替换内部 prefs 并 `version + 1`，两个 ViewModel 共用同一个 Store 自动跟随；`ScheduleViewModel.switchProfile` 是唯一切换入口。

**Tech Stack:** Kotlin、Jetpack Compose Material3、SharedPreferences + org.json、JUnit 4（纯 JVM）。

**Spec:** `docs/superpowers/specs/2026-12-09-phase1-profiles-status-design.md`（执行者须同时阅读）

## Global Constraints

- 单 Activity；`View → ViewModel → Model` 单向依赖；ViewModel 只依赖接口（`ScheduleRepository`、`ProfileRepository`），不依赖 `*Store`。
- 不引入 DI、导航库、数据库、外部序列化库、图标库；存储只用 `SharedPreferences` + `org.json`。
- UI 文案中文硬编码在 Kotlin 中，以 spec 原文为准。
- minSdk 26；单元测试纯 JVM（无 Robolectric），含 `Context` 的类不写 JVM 测试。
- 日程不得重叠（LazyColumn key 依赖此约束）；现有日期行、星期条不改动；窄屏 360dp 顶部按钮不得被挤掉。
- prefs 文件名：默认成员 `schedule`，其他成员 `schedule_<id>`，成员列表 `profiles`。

### 运行 JVM 测试（本机 `gradlew test` 必然失败，见 CLAUDE.md）

在 PowerShell 中，于仓库根目录执行（把末尾类名换成要跑的测试类，可多个）：

```powershell
.\gradlew.bat :app:compileDebugUnitTestKotlin -q; $c='E:\gradle-home\caches\modules-2\files-2.1'; $b='app\build\intermediates\built_in_kotlinc'; $cp=@("$b\debugUnitTest\compileDebugUnitTestKotlin\classes","$b\debug\compileDebugKotlin\classes") + (@('junit-4.13.2.jar','hamcrest-core-1.3.jar','kotlin-stdlib-2.3.21.jar','json-20250517.jar') | % { (Get-ChildItem -Recurse $c -Filter $_).FullName }) -join ';'; java -cp $cp org.junit.runner.JUnitCore love.panyi.forever.data.ProgressTest
```

下文写作「运行 JVM 测试：`ProgressTest`」即指上面这条，类名全称为 `love.panyi.forever.data.<类名>`。期望输出末行 `OK (N tests)`；失败为 `FAILURES!!!`。
UI 任务的编译验证：`.\gradlew.bat assembleDebug` 成功（`BUILD SUCCESSFUL`）。

## Review Focus

1. **切换成员瞬间的错乱**：切换后界面不得出现上一个成员的数据，任何写入不得落到错误成员的文件。期望：`switchProfile` 先置 `day = null`、再 `switchTo`、最后存 `active`（最终审查修正：`Main.immediate` 下 `switchTo` 会同步触发重新发射，置空放在后面会把新数据盖成 null）（Task 6 的代码检查项 + Task 8 手动验收）。
2. **删除当前成员**：删除后不得读写已删文件、不得把文件重新建出来。期望：先改列表并切走，最后才 `deleteProfileData`（Task 6 顺序检查 + Task 8 验收）。
3. **提前跳过的项**：还没到结束时间就跳过的项，补记面板不显示完成情况与实际时间；时间过后再打开则显示（Task 2 手动检查）。
4. **长名字与窄屏**：10 个字的成员名在 360dp 下胶囊单行省略、不挤掉任何按钮；统计栏四格不换行（Task 3、Task 7 手动检查）。
5. **旧数据升级**：含 `UNDONE` 或未知 status 的旧记录打开不崩溃，`UNDONE` 显示为已跳过（Task 1 单测 + Task 8 覆盖安装验收）。

---

### Task 1: 状态纯逻辑（Completion / isDone / isSkipped / DayProgress / 记录 JSON）

**Files:**
- Modify: `app/src/main/java/love/panyi/forever/data/Schedule.kt:94-113`
- Modify: `app/src/main/java/love/panyi/forever/data/ScheduleJson.kt`（新增两个函数）
- Modify: `app/src/main/java/love/panyi/forever/data/ScheduleStore.kt:42-61`（改用新函数）
- Test: `app/src/test/java/love/panyi/forever/data/ProgressTest.kt`、`app/src/test/java/love/panyi/forever/data/ScheduleJsonTest.kt`

**Interfaces:**
- Produces:
  - `Completion.SKIPPED.label == "已跳过"`；`UNDONE` 保留（注释改为「仅用于识别旧数据，读取时转成 SKIPPED，新代码不再写入」）
  - `fun isDone(record: ScheduleRecord?, passed: Boolean): Boolean` = 有记录即 true，否则 `passed`
  - `fun isSkipped(record: ScheduleRecord?): Boolean`
  - `data class DayProgress(val done: List<Schedule>, val skipped: List<Schedule>, val current: Schedule?, val upcoming: List<Schedule>)`
  - `fun recordsToJson(records: Map<Long, ScheduleRecord>): String`、`fun recordsFromJson(json: String): Map<Long, ScheduleRecord>`（JSON 格式与现有 `r_<date>` 完全相同：`{"<id>":{"status","start","end","note"}}`）

- [ ] **Step 1: 改写 / 新增 `ProgressTest` 用例**

删除 `undone_keepsPassedScheduleOutOfDone`；`isDone_recordWinsOverTime` 的最后一行改为 `assertTrue(isDone(ScheduleRecord(Completion.ON_TIME, 0, 10), passed = false))`。新增（`h(16, 40)` 时 tea 已过、outdoor 进行中、chores/dinner 未来）：

```kotlin
@Test fun skippedPast_goesToSkippedOnly() {
    val p = dayProgress(day, mapOf(tea.id to ScheduleRecord(Completion.SKIPPED, tea.start, tea.end)), h(16, 40))
    assertEquals(listOf(tea), p.skipped); assertTrue(p.done.isEmpty())
    assertEquals(outdoor, p.current); assertEquals(listOf(chores, dinner), p.upcoming)
}
@Test fun skippedCurrent_leavesCurrent() {
    val p = dayProgress(day, mapOf(outdoor.id to ScheduleRecord(Completion.SKIPPED, outdoor.start, outdoor.end)), h(16, 40))
    assertEquals(listOf(outdoor), p.skipped); assertEquals(listOf(tea), p.done)
    assertNull(p.current); assertEquals(listOf(chores, dinner), p.upcoming)
}
@Test fun skippedFuture_leavesUpcoming() {
    val p = dayProgress(day, mapOf(dinner.id to ScheduleRecord(Completion.SKIPPED, dinner.start, dinner.end)), h(16, 40))
    assertEquals(listOf(dinner), p.skipped); assertEquals(listOf(chores), p.upcoming)
}
@Test fun unskip_fallsBackToTime() {
    val p = dayProgress(day, emptyMap(), h(16, 40))   // 撤销 = 删记录
    assertTrue(p.skipped.isEmpty()); assertEquals(listOf(tea), p.done); assertEquals(outdoor, p.current)
}
@Test fun isSkipped_onlyForSkipped() {
    assertTrue(isSkipped(ScheduleRecord(Completion.SKIPPED, 0, 10)))
    assertFalse(isSkipped(ScheduleRecord(Completion.ON_TIME, 0, 10))); assertFalse(isSkipped(null))
}
```

- [ ] **Step 2: 在 `ScheduleJsonTest` 新增记录 JSON 用例**

```kotlin
@Test fun records_roundTrip() {
    val r = mapOf(1L to ScheduleRecord(Completion.OVERTIME, 60, 130, "多玩了"), 2L to ScheduleRecord(Completion.SKIPPED, 200, 230))
    assertEquals(r, recordsFromJson(recordsToJson(r)))
}
@Test fun records_undoneBecomesSkipped() {
    val json = """{"5":{"status":"UNDONE","start":10,"end":20,"note":"没做"}}"""
    assertEquals(mapOf(5L to ScheduleRecord(Completion.SKIPPED, 10, 20, "没做")), recordsFromJson(json))
}
@Test fun records_unknownStatusSkipped() {
    val json = """{"1":{"status":"WHATEVER","start":0,"end":5},"2":{"status":"EARLY","start":0,"end":3}}"""
    assertEquals(mapOf(2L to ScheduleRecord(Completion.EARLY, 0, 3)), recordsFromJson(json))
}
@Test fun records_missingNoteIsEmpty() {
    assertEquals("", recordsFromJson("""{"1":{"status":"ON_TIME","start":0,"end":5}}""")[1L]!!.note)
}
```

- [ ] **Step 3: 运行 JVM 测试：`ProgressTest ScheduleJsonTest`** —— 期望编译失败（`skipped`、`isSkipped`、`recordsFromJson` 未定义）。

- [ ] **Step 4: 实现**
  - `Schedule.kt`：按 Interfaces 改 `Completion` 标签与注释、`isDone`、新增 `isSkipped`；`dayProgress` 先按 `isSkipped` 分出 `skipped`，其余按 `isDone(record, end <= now)` 分 `done` / rest，`current`、`upcoming` 规则不变。
  - `ScheduleJson.kt`：`recordsFromJson` 中 `"UNDONE"` → `SKIPPED`；status 名不在 `Completion.entries` 中的条目跳过；`note` 用 `optString("note")`。
  - `ScheduleStore.kt`：`records()` / `saveRecords()` 改用这两个函数，删掉内联的解析代码。

- [ ] **Step 5: 运行 JVM 测试：`ProgressTest ScheduleJsonTest TimelineTest TemplateTest PlanParseTest CloudJsonTest`** —— 期望全部 OK。再跑 `.\gradlew.bat assembleDebug` 期望成功（UI 仍引用 `reopenRecord`/`UNDONE`，此时应仍能编译）。

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/love/panyi/forever/data app/src/test
git commit -m "feat: skipped status in progress logic, records JSON with UNDONE migration"
```

---

### Task 2: 跳过 / 撤销跳过（ViewModel + 编辑弹窗 + 补记面板）

**Files:**
- Modify: `app/src/main/java/love/panyi/forever/ui/schedule/ScheduleViewModel.kt`
- Modify: `app/src/main/java/love/panyi/forever/ui/schedule/ScheduleDialogs.kt`（`ScheduleDialog`、`RecordSheet`）
- Modify: `app/src/main/java/love/panyi/forever/ui/schedule/ScheduleScreen.kt:303-331`（弹窗接线）

**Interfaces:**
- Consumes: Task 1 的 `isSkipped`、`isDone`。
- Produces:
  - `ScheduleUiState.isPassed(s: Schedule): Boolean`（比今天早整天算过；今天看 `s.end <= nowMinute`），`isDone(s)` 改为用它；`ScheduleUiState.isSkipped(s: Schedule): Boolean`
  - `ScheduleViewModel.skip(schedule: Schedule)`：`dismissDialog()` 后写 `ScheduleRecord(Completion.SKIPPED, s.start, s.end)`
  - `ScheduleViewModel.unskip(schedule: Schedule)`：`dismissDialog()` 后保存 `records - schedule.id`
  - 删除 `reopenRecord()`
  - `ScheduleDialog(..., onSkip: (() -> Unit)?, ...)`：非 null 时在「删除」与「取消」之间显示「跳过」
  - `RecordSheet(schedule, record, passed: Boolean, onSave, onUnskip: (() -> Unit)?, onEditPlan, onDismiss)`（`onReopen` 删除）

- [ ] **Step 1: ViewModel** —— 按 Interfaces 加 `isPassed` / `isSkipped` / `skip` / `unskip`，删 `reopenRecord` 及其注释。

- [ ] **Step 2: `ScheduleDialog` 加 `onSkip`** —— 按钮文案「跳过」，普通 `TextButton`（不用红色）。

- [ ] **Step 3: `RecordSheet` 改造**
  - `initial = record ?: ScheduleRecord(ON_TIME, schedule.start, schedule.end)`（去掉 UNDONE 过滤）。
  - 标题旁标签：`record` 为 SKIPPED 时「已跳过」，否则「已完成」。
  - `val early = isSkipped(record) && !passed`：为 true 时不显示「实际时间」与「完成情况」两节（保存时沿用 record 的 status 与时间）。
  - 底部按钮行：去掉「改回未完成」；`onUnskip` 非 null 时在「修改计划」左侧显示「撤销跳过」。
  - chips 保持 `Completion.entries - Completion.UNDONE`。

- [ ] **Step 4: `ScheduleScreen` 接线**
  - `ScheduleDialog(onSkip = …)`：仅当 `initial.id != 0L && state.records[initial.id] == null && !state.isPassed(initial)` 时传 `{ viewModel.skip(initial) }`，否则 `null`（从「修改计划」进入的项必有记录或已过，自然不显示）。
  - `RecordSheet(passed = state.isPassed(s), onUnskip = if (state.isSkipped(s)) { { viewModel.unskip(s) } } else null, …)`。

- [ ] **Step 5: 编译** —— `.\gradlew.bat assembleDebug` 期望成功；`Grep "reopenRecord|onReopen"` 在 `app/src/main` 下无结果。

- [ ] **Step 6: 手动检查（模拟器）**
  - 未来的日程 → 编辑弹窗有「跳过」；新建日程、已完成项点「修改计划」进入时没有。
  - 跳过一项稍后的日程 → 点它 → 补记面板只有「记一笔」「撤销跳过」「修改计划」「保存」，标签「已跳过」；点「撤销跳过」后恢复为蓝卡。
  - 已过的项在补记面板选「已跳过」chip 保存 → 再打开，有完成情况 chips、标签「已跳过」、有「撤销跳过」。

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/love/panyi/forever/ui/schedule
git commit -m "feat: skip and unskip from schedule dialog and record sheet"
```

---

### Task 3: 已跳过的时间轴样式 + 此刻卡跳过 + 统计栏 + 上划提示

**Files:**
- Modify: `app/src/main/java/love/panyi/forever/ui/schedule/ScheduleScreen.kt`（`row`、`DoneHint`、`NowCard`、`StatCell` 调用处、`TimeRow`、`DoneBlock`）

**Interfaces:**
- Consumes: Task 1 `DayProgress.skipped`；Task 2 `state.isSkipped`、`viewModel.skip`。
- Produces:
  - `TimeRow(..., done: Boolean, skipped: Boolean = false, record, ...)`：`skipped` 为 true 时走已跳过样式（优先于 `done`）。预览调用处（`TemplateSheets.kt`、`ImportSheets.kt`）不用改。
  - `DoneBlock(s, record, minutes, skipped: Boolean, onClick, modifier)`

- [ ] **Step 1: `DoneBlock` 加 `skipped`** —— `skipped` 时：底色 `surfaceContainer`（比已完成的 `surfaceContainerHigh` 更淡，深色模式自动适配）、不画 ✓ 图标、事项名 `onSurfaceVariant` 色加 `TextDecoration.LineThrough`；「已跳过」标签沿用现有 OVERTIME/SKIPPED 角标逻辑（label 已是「已跳过」）。`row` 里传 `skipped = s != null && state.isSkipped(s)`。

- [ ] **Step 2: `NowCard` 加 `onSkip: (Schedule) -> Unit`** —— 进行中时在「提前完成」左侧加 `OutlinedButton`「跳过」，边框与文字用 `colors.onPrimary`，两按钮间距 8dp；`ScheduleScreen` 传 `viewModel::skip`。

- [ ] **Step 3: 统计栏四格** —— 已完成（`done.size`，`onShowDone`）/ 进行中 / 已跳过（`skipped.size`，`onClick = null`）/ 还剩。

- [ ] **Step 4: 上划提示** —— `DoneHint(before.size, …)`，文案「上划查看之前的 $count 项」。

- [ ] **Step 5: 编译** —— `.\gradlew.bat assembleDebug` 期望成功。

- [ ] **Step 6: 手动检查（模拟器，360dp 宽）**
  - 进行中项在此刻卡点「跳过」→ 此刻卡变为空档或下一项，该项进入上方、划线无 ✓，「已跳过」格 +1。
  - 统计栏四格单行显示、不换行；「已跳过」格点击无反应。
  - 上划提示数字 = 此刻之上的行数（今天稍后被跳过的项不计入）。
  - 深色模式下已跳过行与已完成行可区分。

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/love/panyi/forever/ui/schedule/ScheduleScreen.kt
git commit -m "feat: skipped timeline style, skip on now card, four-cell stats"
```

---

### Task 4: 成员纯逻辑

**Files:**
- Create: `app/src/main/java/love/panyi/forever/data/Profile.kt`
- Test: `app/src/test/java/love/panyi/forever/data/ProfileTest.kt`

**Interfaces:**
- Produces（全部在 `Profile.kt`，无 Android 依赖）：
  - `data class Profile(val id: String, val name: String, val emoji: String)`
  - `const val DEFAULT_PROFILE_ID = "default"`；`val DEFAULT_PROFILE = Profile(DEFAULT_PROFILE_ID, "我", "🙂")`
  - `val PROFILE_EMOJIS = listOf("🙂","🐣","👧","👦","👩","👨","👵","👴","🐻","🐰","🌟","🌈")`
  - `fun profileNameError(name: String, otherNames: Collection<String>): String?` —— `otherNames` 由调用方传入「除自己以外」的名字；按 trim 后判断；长度用 `codePointCount`，上限 10；文案「名字不能为空」「名字最多 10 个字」「已有同名成员」
  - `fun defaultEmoji(used: Collection<String>): String` —— 第一个未用的，全用过返回 `"🙂"`
  - `fun schedulePrefsName(profileId: String): String` —— `default` → `"schedule"`，其他 → `"schedule_<id>"`
  - `fun profilesToJson(list: List<Profile>): String`、`fun profilesFromJson(json: String): List<Profile>`（`[{id,name,emoji}]`）
  - `fun resolveProfiles(listJson: String?, active: String?): Pair<List<Profile>, String>` —— `listJson` 为 null 或解析出空列表 → `listOf(DEFAULT_PROFILE)`；`active` 不在列表中 → 列表第一个的 id

- [ ] **Step 1: 写 `ProfileTest`**

```kotlin
@Test fun nameError_cases() {
    assertEquals("名字不能为空", profileNameError("  ", emptyList()))
    assertEquals("名字最多 10 个字", profileNameError("一二三四五六七八九十一", emptyList()))
    assertNull(profileNameError("一二三四五六七八九十", emptyList()))
    assertNull(profileNameError("🐻🐻🐻🐻🐻🐻🐻🐻🐻🐻", emptyList()))   // 10 个 code point
    assertEquals("已有同名成员", profileNameError(" 宝宝 ", listOf("我", "宝宝")))
    assertNull(profileNameError("宝宝", listOf("我")))                      // 编辑自己：调用方已排除自己
}
@Test fun defaultEmoji_firstUnused() {
    assertEquals("🐣", defaultEmoji(listOf("🙂")))
    assertEquals("🙂", defaultEmoji(PROFILE_EMOJIS))
}
@Test fun prefsName() {
    assertEquals("schedule", schedulePrefsName("default"))
    assertEquals("schedule_123", schedulePrefsName("123"))
}
@Test fun json_roundTrip() {
    val list = listOf(DEFAULT_PROFILE, Profile("17", "宝宝", "🐣"))
    assertEquals(list, profilesFromJson(profilesToJson(list)))
}
@Test fun resolve_missingListGivesDefault() {
    assertEquals(listOf(DEFAULT_PROFILE) to "default", resolveProfiles(null, null))
    assertEquals(listOf(DEFAULT_PROFILE) to "default", resolveProfiles("[]", "x"))
}
@Test fun resolve_invalidActiveFallsBackToFirst() {
    val json = profilesToJson(listOf(Profile("17", "宝宝", "🐣"), DEFAULT_PROFILE))
    assertEquals("17", resolveProfiles(json, "gone").second)
    assertEquals("default", resolveProfiles(json, "default").second)
}
```

- [ ] **Step 2: 运行 JVM 测试：`ProfileTest`** —— 期望编译失败。
- [ ] **Step 3: 按 Interfaces 实现 `Profile.kt`。**
- [ ] **Step 4: 运行 JVM 测试：`ProfileTest`** —— 期望 `OK (6 tests)`。
- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/love/panyi/forever/data/Profile.kt app/src/test/java/love/panyi/forever/data/ProfileTest.kt
git commit -m "feat: profile model, name validation and JSON"
```

---

### Task 5: 成员存储（ProfileRepository / ProfileStore / ScheduleStore 切换与删除）

**Files:**
- Create: `app/src/main/java/love/panyi/forever/data/ProfileStore.kt`（接口 + 实现，同 `AiSettings.kt` 的组织方式）
- Modify: `app/src/main/java/love/panyi/forever/data/ScheduleRepository.kt`
- Modify: `app/src/main/java/love/panyi/forever/data/ScheduleStore.kt`
- Modify: `app/src/main/java/love/panyi/forever/MainActivity.kt`

**Interfaces:**
- Consumes: Task 4 全部。
- Produces:
  ```kotlin
  interface ProfileRepository {
      fun profiles(): List<Profile>
      fun activeId(): String
      fun saveProfiles(list: List<Profile>)
      fun saveActive(id: String)
  }
  class ProfileStore(context: Context) : ProfileRepository   // prefs 文件 "profiles"，键 "list"、"active"
  // ScheduleRepository 新增（非 suspend，切换必须同步完成）：
  fun switchTo(profileId: String)
  fun deleteProfileData(profileId: String)
  class ScheduleStore(context: Context, profileId: String) : ScheduleRepository
  ```

- [ ] **Step 1: `ProfileStore`** —— 构造时 `resolveProfiles(prefs.getString("list", null), prefs.getString("active", null))` 得到内存中的列表与当前 id；若 `list` 键不存在或 `active` 与解析结果不同，立即写回两键（`apply()`）。`saveProfiles` / `saveActive` 同时更新内存与 prefs。

- [ ] **Step 2: `ScheduleStore`** —— 保存 `context`（`applicationContext`）；`prefs` 改为 `var`，初值 `getSharedPreferences(schedulePrefsName(profileId), MODE_PRIVATE)`。`switchTo`：换 `prefs` 后 `version.update { it + 1 }`。`deleteProfileData`：取该成员的 prefs `edit().clear().commit()`，再 `context.deleteSharedPreferences(schedulePrefsName(id))`。两者在接口上加 KDoc 说明「只能由 `ScheduleViewModel.switchProfile` / `deleteProfile` 调用」。

- [ ] **Step 3: `MainActivity`** —— 新增 `private val profileStore by lazy { ProfileStore(applicationContext) }`；`store` 改为 `ScheduleStore(applicationContext, profileStore.activeId())`。

- [ ] **Step 4: 编译 + 回归** —— `.\gradlew.bat assembleDebug` 成功；运行 JVM 测试：`ProfileTest ProgressTest ScheduleJsonTest` 全 OK。

- [ ] **Step 5: 手动检查** —— 在已有数据的模拟器上覆盖安装：日程、记录、模板照常显示（仍读 `schedule` 文件）。

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/love/panyi/forever/data app/src/main/java/love/panyi/forever/MainActivity.kt
git commit -m "feat: profile store and per-profile schedule prefs"
```

---

### Task 6: 成员状态与操作（ScheduleViewModel）

**Files:**
- Modify: `app/src/main/java/love/panyi/forever/ui/schedule/ScheduleViewModel.kt`
- Modify: `app/src/main/java/love/panyi/forever/MainActivity.kt`（构造参数）

**Interfaces:**
- Consumes: Task 4 `Profile`、`profileNameError`、`defaultEmoji`；Task 5 `ProfileRepository`、`switchTo`、`deleteProfileData`。
- Produces:
  - 构造：`ScheduleViewModel(savedState: SavedStateHandle, repository: ScheduleRepository, profileRepository: ProfileRepository)`
  - `ScheduleUiState` 新增字段：`profiles: List<Profile> = emptyList()`、`activeProfileId: String = DEFAULT_PROFILE_ID`、`profilesOpen: Boolean = false`（切换面板）、`editingProfile: Profile? = null`（`id == ""` 表示新增）、`profileError: String? = null`；getter `activeProfile: Profile?`
  - 方法：`openProfiles()`、`closeProfiles()`（同时清 `editingProfile`、`profileError`）、`switchProfile(id: String)`、`newProfile()`、`editProfile(p: Profile)`、`cancelEditProfile()`（回到切换面板）、`saveProfile(name: String, emoji: String)`、`deleteProfile()`（删 `editingProfile`）

- [ ] **Step 1: 初始化** —— 初始 state 带上 `profileRepository.profiles()`、`activeId()`。

- [ ] **Step 2: `switchProfile(id)`**（顺序是 spec 的硬性要求）

```kotlin
if (id == state.activeProfileId) return closeProfiles()
_uiState.update { it.copy(activeProfileId = id, day = null, profilesOpen = false, editingProfile = null, profileError = null) }
repository.switchTo(id)          // 最终审查修正：必须在置空之后
profileRepository.saveActive(id)
```

日期（`SavedStateHandle`）不变。

- [ ] **Step 3: 新增 / 编辑**
  - `newProfile()`：`editingProfile = Profile("", "", defaultEmoji(profiles.map { it.emoji }))`。
  - `saveProfile`：`profileNameError(name, 除 editingProfile.id 以外的名字)`，有错写 `profileError` 并返回；新增时 `id = System.currentTimeMillis().toString()`，`saveProfiles(list + p)`、更新 state，再 `switchProfile(id)`；编辑时替换同 id 项、`saveProfiles`，`editingProfile = null`（回到切换面板）。名字存 trim 后的值。

- [ ] **Step 4: `deleteProfile()`**（顺序是 spec 的硬性要求）—— 成员数 ≤ 1 直接返回；`saveProfiles(list - target)` 并更新 state（`editingProfile = null`）；若删的是当前成员，`switchProfile(剩余列表第一个.id)`；**最后** `repository.deleteProfileData(target.id)`。

- [ ] **Step 5: `MainActivity`** —— `ScheduleViewModel(createSavedStateHandle(), store, profileStore)`。

- [ ] **Step 6: 编译** —— `.\gradlew.bat assembleDebug` 成功；对照 Review Focus 1、2 检查 `switchProfile` 与 `deleteProfile` 的调用顺序，且 `switchTo` / `deleteProfileData` 在整个 `app/src/main` 中只在这两个方法里出现（`Grep "switchTo\(|deleteProfileData\("`）。

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/love/panyi/forever/ui/schedule/ScheduleViewModel.kt app/src/main/java/love/panyi/forever/MainActivity.kt
git commit -m "feat: profile switching, editing and deletion in ScheduleViewModel"
```

---

### Task 7: 成员界面（成员行、切换面板、新增 / 编辑面板、删除确认）

**Files:**
- Create: `app/src/main/java/love/panyi/forever/ui/schedule/ProfileSheets.kt`
- Modify: `app/src/main/java/love/panyi/forever/ui/schedule/ScheduleScreen.kt`（`header` lambda、末尾挂载）

**Interfaces:**
- Consumes: Task 6 的 state 字段与方法。
- Produces:
  - `internal fun ProfileChip(profile: Profile?, onClick: () -> Unit)`
  - `internal fun ProfileScreen(state: ScheduleUiState, viewModel: ScheduleViewModel)`（与 `TemplateScreen` 同样的挂法；`editingProfile != null` 时只显示编辑面板，否则 `profilesOpen` 时显示切换面板——两个底部面板不叠放）

- [ ] **Step 1: 成员行** —— `header` lambda 改为 `Column { ProfileChip(...); WeekHeader(...) }`，`ProfileChip` 左对齐、左边距与 `WeekHeader` 一致（16dp）、高约 30dp 的胶囊：「emoji 名字 ▾」，名字 `maxLines = 1` + `Ellipsis`，点按 `viewModel::openProfiles`。因在 `header` 内，矮屏时自然随列表滚走。`WeekHeader` 本身不改。

- [ ] **Step 2: 切换面板**（`ModalBottomSheet`）—— 标题「切换成员」；每行：emoji 圆标 + 名字，当前成员高亮（`primaryContainer`）并带 ✓（`LineIcons.Check`），行尾 `TextButton`「编辑」→ `editProfile(p)`；点整行 → `switchProfile(p.id)`；底部虚线边框按钮「＋ 新增成员」→ `newProfile()`（虚线画法参照 `ScheduleScreen.kt` 已有的 `PathEffect` 用法）。

- [ ] **Step 3: 新增 / 编辑面板**（`ModalBottomSheet`）—— 标题「新增成员」/「编辑成员」；`OutlinedTextField`「名字」（单行，`profileError` 显示在其下方，红色）；「标识」12 个 emoji 网格（单选，选中态用 `primaryContainer` 圆底）；按钮行：「删除成员」（红色，仅编辑且 `profiles.size > 1` 时显示）/ 弹性空白 / 「取消」→ `cancelEditProfile()` /「保存」→ `saveProfile(name, emoji)`。名字与所选 emoji 是 composable 内的 `rememberSaveable` 状态。

- [ ] **Step 4: 删除确认** —— composable 内状态控制的 `AlertDialog`：标题「删除「X」？」，正文「X 的全部日程、完成记录、后备活动和自定义模板都会被删除，无法恢复。」，按钮「取消」/「删除」（`colorScheme.error`）→ `deleteProfile()`。

- [ ] **Step 5: 挂载** —— `ScheduleScreen` 末尾（`TemplateScreen` 旁）加 `ProfileScreen(state, viewModel)`。

- [ ] **Step 6: 编译** —— `.\gradlew.bat assembleDebug` 成功。

- [ ] **Step 7: 手动检查（360dp）** —— 顶部按钮（✨📋📅 等）全部可见；10 字名字在胶囊里单行省略；横屏矮屏时成员行随列表滚走；空名字 / 11 字 / 重名分别出现对应错误文案。

- [ ] **Step 8: Commit**

```bash
git add app/src/main/java/love/panyi/forever/ui/schedule
git commit -m "feat: profile chip, switch sheet, edit sheet and delete confirmation"
```

---

### Task 8: 文档同步 + 全量验收

**Files:**
- Modify: `CLAUDE.md`

- [ ] **Step 1: 更新 `CLAUDE.md`**（spec §8 必做项）
  - 项目概况：多成员、已跳过状态。
  - 架构树：新增 `data/Profile.kt`、`data/ProfileStore.kt`、`ui/schedule/ProfileSheets.kt`。
  - Model：`isDone`（有记录即处理过）/ `isSkipped`、`UNDONE` 读成 `SKIPPED`、`DayProgress.skipped`、`recordsToJson/FromJson`；prefs 文件名规则 `schedule` / `schedule_<id>` / `profiles`；`ProfileRepository`；`switchTo` / `deleteProfileData` 只由 `switchProfile` / `deleteProfile` 调用。
  - ViewModel：方法列表删掉「改回未完成」，加跳过 / 撤销跳过与成员相关方法；第三个构造参数。
  - View：成员行、四格统计栏、已跳过行样式、编辑弹窗「跳过」的显示条件、提前跳过项的补记面板。

- [ ] **Step 2: 全量 JVM 测试** —— 运行 JVM 测试：`ProfileTest ProgressTest ScheduleJsonTest TimelineTest TemplateTest PlanParseTest CloudJsonTest`，期望全部 OK；`.\gradlew.bat assembleDebug lint` 成功。

- [ ] **Step 3: 手动验收（spec §7，逐条打勾）**
  - [ ] 用 `main` 分支构建的旧版装好并造数据（含一条「改回未完成」记录）→ 覆盖安装本分支：日程、记录、模板都在「🙂 我」下；那条记录显示为「已跳过」。
  - [ ] 新增「宝宝」→ 自动切过去且为空白 → 套用内置模板 → 切回「我」数据不变 → 杀进程重启仍停在上次的成员；切换时没有闪现另一个成员的数据。
  - [ ] 删除非当前成员；删除当前成员（自动切到列表第一个）；只剩 1 个成员时没有「删除成员」。
  - [ ] 三处跳过（编辑弹窗、此刻卡、补记面板 chip）与撤销跳过均可用。
  - [ ] 360dp 宽屏顶部按钮不被挤掉。

- [ ] **Step 4: Commit**

```bash
git add CLAUDE.md
git commit -m "docs: update CLAUDE.md for profiles and skipped status"
```
