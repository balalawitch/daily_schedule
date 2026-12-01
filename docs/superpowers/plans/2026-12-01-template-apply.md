# 模板的查看与套用 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 模板列表 → 全屏预览 → 套用到当前日期，以及模板改名 / 删除。

**Architecture:** 纯逻辑（模板转日程、摘要、改名校验）放 `data/Schedule.kt`，JVM 可测；状态和操作加在现有 `ScheduleViewModel`；界面放新文件 `ui/schedule/TemplateSheets.kt`，由 `ScheduleScreen` 挂载。

**Tech Stack:** Kotlin、Jetpack Compose Material3、JUnit4。

**Spec:** `docs/superpowers/specs/2026-12-01-template-apply-design.md`

## Global Constraints

- 依赖方向 View → ViewModel → Model；ViewModel 只依赖 `ScheduleRepository` 接口；不引入新依赖、不新建 ViewModel。
- UI 文案中文硬编码在 Kotlin 里（不用 `strings.xml`）。
- 内容限宽 600dp 居中，和现有页面一致；颜色只用 `MaterialTheme.colorScheme`。
- 套用前必须校验不重叠（重叠会让 `LazyColumn` key 重复崩溃）。
- 内置模板名固定为「平常日作息」，不能改名 / 删除，排在列表第一。
- 测试命令（`gradlew test` 在本机必然失败，见 CLAUDE.md），在 PowerShell 里、项目根目录执行：

```powershell
.\gradlew.bat :app:compileDebugUnitTestKotlin -q
$c='E:\gradle-home\caches\modules-2\files-2.1'; $b='app\build\intermediates\built_in_kotlinc'
$cp=@("$b\debugUnitTest\compileDebugUnitTestKotlin\classes","$b\debug\compileDebugKotlin\classes","$c\junit\junit\4.13.2\8ac9e16d933b6fb43bc7f576336b8f4d7eb5ba12\junit-4.13.2.jar","$c\org.hamcrest\hamcrest-core\1.3\42a25dc3219429f0e5d060061f71acb49bf010a0\hamcrest-core-1.3.jar","$c\org.jetbrains.kotlin\kotlin-stdlib\2.3.21\a2ee2c4e220fee522f0451b723bab2a43f3481a7\kotlin-stdlib-2.3.21.jar","$c\org.json\json\20250517\d67181bbd819ccceb929b580a4e2fcb0c8b17cd8\json-20250517.jar") -join ';'
java -cp $cp org.junit.runner.JUnitCore <测试类全名…>
```

## Review Focus

1. **AI 导入存了一个叫「平常日作息」的模板** —— 列表里不应出现两个同名项：`ImportViewModel.saveTemplates` 把 `ROUTINE_NAME` 也算进已占用的名字（Task 2 Step 5）。
2. **改名时名字前后带空格**（如「 周末 」）—— 先 trim 再校验和保存；改成自己原来的名字不算重名（Task 1 测试 `renameError_*`）。
3. **旧数据里的模板条目重叠** —— 套用时拒绝并提示，不写入（Task 1 `anyOverlap` 测试 + Task 2 `applyTemplate`）。
4. **模板条目乱序存储** —— 转成日程时按开始时间排序，摘要取最早开始 / 最晚结束（Task 1 测试 `toSchedules_sortsAndRenumbers`、`summary_*`）。
5. **套用到有完成记录的日期** —— 记录必须一起清空，否则旧 id 的记录残留（Task 2 `applyTemplate`，Task 3 模拟器验证第 3 条）。

---

### Task 1: 模板纯逻辑

**Files:**
- Modify: `app/src/main/java/love/panyi/forever/data/Schedule.kt`（`ScheduleTemplate` 附近）
- Test: `app/src/test/java/love/panyi/forever/data/TemplateTest.kt`（新建）

**Interfaces:**
- Produces:
  - `const val ROUTINE_NAME = "平常日作息"`
  - `fun builtinTemplate(): ScheduleTemplate` = `ScheduleTemplate(ROUTINE_NAME, weekdayRoutine())`
  - `fun ScheduleTemplate.toSchedules(base: Long): List<Schedule>` —— 按 `start` 排序，第 i 条 id = `base + i`，其余字段原样
  - `fun ScheduleTemplate.summary(): String` —— `"21 项 · 07:10–21:30"`（用 `formatMinute`，连接符是 `–` U+2013，`·` 两侧各一个空格）；没有条目时 `"0 项"`
  - `fun anyOverlap(schedules: List<Schedule>): Boolean`
  - `fun renameError(name: String, current: String, taken: Set<String>): String?` —— 对 `name.trim()`：空 → `"名称不能为空"`；等于 `current` → `null`；在 `taken` 里或等于 `ROUTINE_NAME` → `"已有同名模板"`；否则 `null`

- [ ] **Step 1: 写失败的测试 `TemplateTest`**

```kotlin
private fun s(id: Long, start: Int, end: Int) = Schedule(id, start, end, "事$id", "说明$id")

@Test fun toSchedules_sortsAndRenumbers() {
    val t = ScheduleTemplate("周末", listOf(s(0, 600, 660), s(0, 480, 540)))
    val out = t.toSchedules(1000L)
    assertEquals(listOf(1000L, 1001L), out.map { it.id })
    assertEquals(listOf(480, 600), out.map { it.start })
    assertEquals("说明0", out[0].description)
}
@Test fun summary_countAndRange() =
    assertEquals("2 项 · 08:00–11:00", ScheduleTemplate("x", listOf(s(0, 600, 660), s(1, 480, 540))).summary())
@Test fun summary_endOfDay() =
    assertEquals("1 项 · 20:50–24:00", ScheduleTemplate("x", listOf(s(0, 1250, 1440))).summary())
@Test fun summary_empty() = assertEquals("0 项", ScheduleTemplate("x", emptyList()).summary())
@Test fun anyOverlap_detects() {
    assertTrue(anyOverlap(listOf(s(1, 480, 540), s(2, 530, 600))))
    assertFalse(anyOverlap(listOf(s(1, 480, 540), s(2, 540, 600))))
}
@Test fun builtinTemplate_isRoutine() {
    val t = builtinTemplate()
    assertEquals(ROUTINE_NAME, t.name)
    assertFalse(anyOverlap(t.items))
}
@Test fun renameError_blank() = assertEquals("名称不能为空", renameError("  ", "周末", setOf("周末")))
@Test fun renameError_sameAsCurrentIsOk() = assertNull(renameError(" 周末 ", "周末", setOf("周末", "周一")))
@Test fun renameError_taken() = assertEquals("已有同名模板", renameError("周一", "周末", setOf("周末", "周一")))
@Test fun renameError_builtinName() = assertEquals("已有同名模板", renameError("平常日作息", "周末", setOf("周末")))
@Test fun renameError_ok() = assertNull(renameError("周六", "周末", setOf("周末", "周一")))
```

- [ ] **Step 2: 跑测试确认失败**

Run: 测试命令，类名 `love.panyi.forever.data.TemplateTest`
Expected: 编译失败（`toSchedules` / `summary` 等未定义）

- [ ] **Step 3: 在 `Schedule.kt` 实现上面 Interfaces 里的 6 个声明**

`anyOverlap` 按 start 排序后比较相邻两条（`next.start < prev.end` 即重叠）。

- [ ] **Step 4: 跑测试确认通过**

Run: 测试命令，类名 `love.panyi.forever.data.TemplateTest love.panyi.forever.data.TimelineTest`
Expected: `OK`

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/love/panyi/forever/data/Schedule.kt app/src/test/java/love/panyi/forever/data/TemplateTest.kt
git commit -m "feat: add template summary, rename check and apply conversion"
```

### Task 2: ViewModel 状态与操作

**Files:**
- Modify: `app/src/main/java/love/panyi/forever/ui/schedule/ScheduleViewModel.kt`
- Modify: `app/src/main/java/love/panyi/forever/ui/schedule/ImportViewModel.kt:197`（`taken` 加上 `ROUTINE_NAME`）

**Interfaces:**
- Consumes: Task 1 全部声明。
- Produces（`ScheduleUiState` 新字段，均有默认值）：
  - `templates: List<ScheduleTemplate>? = null` —— `null` = 列表没打开；下标 0 恒为内置模板，下标 i≥1 对应已存模板第 i-1 个
  - `previewIndex: Int? = null` —— 正在预览的下标
  - `renaming: Boolean = false`、`renameError: String? = null`
  - `message: String? = null` —— Snackbar 文案
- Produces（`ScheduleViewModel` 公开方法）：
  - `openTemplates()` —— 读 `listOf(builtinTemplate()) + repository.loadTemplates()` 写入 `templates`
  - `closeTemplates()` —— 清 `templates / previewIndex / renaming / renameError`
  - `previewTemplate(index: Int)`、`closePreview()`（只清 `previewIndex / renaming / renameError`）
  - `applyTemplate()` —— 见 Step 2
  - `startRename()`、`cancelRename()`、`renameTemplate(name: String)` —— 见 Step 3
  - `deleteTemplate()` —— 见 Step 4
  - `messageShown()`
  - 删除 `applyRoutine()`（由模板列表取代）

- [ ] **Step 1: 加字段与 `openTemplates / closeTemplates / previewTemplate / closePreview / messageShown`**

- [ ] **Step 2: `applyTemplate()`**

取 `templates[previewIndex]` → `toSchedules(System.currentTimeMillis())`；`anyOverlap` 为真时只设 `message = "模板里有时间重叠，无法套用"` 并返回；否则 `saveSchedules(date, list)` 和 `saveRecords(date, emptyMap())`（后备活动不动），`closeTemplates()`，`message = "已套用「${name}」到 ${date.monthValue}月${date.dayOfMonth}日"`。是否已有日程的确认在界面层做（Task 3）。

- [ ] **Step 3: 改名**

`renameTemplate(name)`：下标 0 直接返回；`renameError(name, 当前名, 其他已存模板名)` 不为 null 时写入 `renameError` 返回；否则替换该模板名为 `name.trim()`，`saveTemplates(已存列表)`，更新 `templates`，`renaming = false`、`renameError = null`。`startRename / cancelRename` 只切 `renaming` 并清 `renameError`。

- [ ] **Step 4: 删除**

`deleteTemplate()`：下标 0 直接返回；从已存列表去掉，`saveTemplates`，更新 `templates`，`previewIndex = null`，`message = "已删除「${name}」"`。

- [ ] **Step 5: `ImportViewModel.saveTemplates` 的 `taken` 初始集合加上 `ROUTINE_NAME`**

- [ ] **Step 6: 编译通过（`ScheduleScreen` 里 `EmptyDay(onApply = viewModel::applyRoutine)` 临时改成 `viewModel::openTemplates`）**

Run: `.\gradlew.bat assembleDebug -q`
Expected: 无输出、退出码 0

- [ ] **Step 7: 跑全部 JVM 测试**

Run: 测试命令，类名 `love.panyi.forever.data.TemplateTest love.panyi.forever.data.TimelineTest love.panyi.forever.data.ProgressTest love.panyi.forever.data.PlanParseTest love.panyi.forever.data.ScheduleJsonTest love.panyi.forever.data.CloudJsonTest`
Expected: `OK`

- [ ] **Step 8: Commit**

```bash
git add app/src/main/java/love/panyi/forever/ui/schedule/ScheduleViewModel.kt app/src/main/java/love/panyi/forever/ui/schedule/ImportViewModel.kt app/src/main/java/love/panyi/forever/ui/schedule/ScheduleScreen.kt
git commit -m "feat: template list, apply, rename and delete in ScheduleViewModel"
```

### Task 3: 模板界面 + 文档

**Files:**
- Create: `app/src/main/java/love/panyi/forever/ui/schedule/TemplateSheets.kt`
- Modify: `app/src/main/java/love/panyi/forever/ui/schedule/LineIcons.kt`（加 `Template` 图标，如 `"M7 4h10a2 2 0 0 1 2 2v14H5V6a2 2 0 0 1 2-2ZM9 9h6M9 13h6M9 17h3"`）
- Modify: `app/src/main/java/love/panyi/forever/ui/schedule/ScheduleScreen.kt`（`WeekHeader`、`EmptyDay`、Snackbar、挂载）
- Modify: `CLAUDE.md`（gitignore，不提交；项目概况、目录树、Model / ViewModel / View 各节）

**Interfaces:**
- Consumes: Task 2 的 `ScheduleUiState` 字段与方法；现有 `TimeRow(block, backup, done, record, onClick, readOnly, showDescription)`、`buildTimeline`。
- Produces: `@Composable internal fun TemplateScreen(state: ScheduleUiState, viewModel: ScheduleViewModel)`（由 `ScheduleScreen` 末尾调用；在它内部只把事件转给 viewModel）。

- [ ] **Step 1: `WeekHeader` 加参数 `onTemplates: () -> Unit`，在 `ImportEntryButton` 与 📅 之间放 `IconButton`（`LineIcons.Template`，`contentDescription = "模板"`，tint `onSurfaceVariant`），点击 `viewModel::openTemplates`**

- [ ] **Step 2: `EmptyDay` 文案改为「先套用一个模板，再按需要改。」，按钮「套用模板」，回调 `viewModel::openTemplates`**

- [ ] **Step 3: `ScheduleScreen` 加 `LaunchedEffect(state.message)`：显示 Snackbar 后调用 `viewModel.messageShown()`（照 `ImportSheets.kt:76` 的写法）；在 `ImportScreen(...)` 前调用 `TemplateScreen(state, viewModel)`**

- [ ] **Step 4: `TemplateSheets.kt` —— 列表**

`state.templates != null && state.previewIndex == null` 时显示 `ModalBottomSheet`（`onDismissRequest = closeTemplates`）：标题「模板」；每行名称 + `summary()`，下标 0 名称旁加「内置」小标签；整行可点 → `previewTemplate(i)`。只有内置一个时，下面加一行 `onSurfaceVariant` 说明「用 ✨ AI 导入可以生成更多模板」。

- [ ] **Step 5: `TemplateSheets.kt` —— 预览**

`previewIndex != null` 时显示全屏 `Dialog`，布局照 `ImportSheets.kt` 的 `ImportPreview`：
- 顶栏：模板名（titleLarge）；下标 ≥1 时显示「改名」「删除」两个 `TextButton`；「返回」→ `closePreview()`（回到列表）。
- 时间轴：只展示首条开始到末条结束之间的块，`TimeRow(readOnly = true, showDescription = true, onClick = {})`；日程行不可点——给 `TimeRow` 加参数 `clickable: Boolean = true`，为 false 时 Busy 行不加 `clickable` 修饰（读屏不当按钮）。
- 底部：`Button` 「套用到 ${M}月${d}日」。`state.schedules` 非空时先弹 `AlertDialog`：标题「替换这天的日程？」，正文「${M}月${d}日已有 ${n} 项日程，套用后会整天替换，完成记录也会清空。」，确定「替换」→ `applyTemplate()`，取消「取消」；为空时直接 `applyTemplate()`。确认弹窗开关是 composable 内的 `remember` 状态。
- 删除：`AlertDialog` 「删除模板「${name}」？」，确定「删除」→ `deleteTemplate()`。
- 改名：`state.renaming` 时 `AlertDialog`，`OutlinedTextField` 初值为当前名，`isError`/`supportingText` 显示 `state.renameError`，确定「保存」→ `renameTemplate(text)`，取消 → `cancelRename()`。

- [ ] **Step 6: 构建**

Run: `.\gradlew.bat assembleDebug -q`
Expected: 无输出、退出码 0

- [ ] **Step 7: 模拟器验证（`emulator-5554`；启动需 `ANDROID_SDK_ROOT=C:\Users\Public\Documents\Android`），每条截图确认**

1. 空白日 → 「套用模板」→ 列表只有「平常日作息 · 内置 · 21 项 · 07:10–21:30」和 AI 导入提示 → 预览无改名/删除 → 「套用到…」直接套上，Snackbar「已套用「平常日作息」到 …」。
2. 用 ✨ AI 导入存一个模板（或 `adb` 无法时跳过并说明），📋 → 列表出现它。
3. 在已套用、且有一条完成记录的日子再套另一模板 → 出现替换确认 → 替换后旧记录消失。
4. 改名为「平常日作息」→ 「已有同名模板」；改名为空 → 「名称不能为空」；改成新名 → 列表更新。
5. 删除 → 确认 → 回到列表，模板消失，Snackbar「已删除「…」」。

- [ ] **Step 8: 更新 `CLAUDE.md`**

项目概况去掉「模板只存不用」；目录树加 `TemplateSheets.kt`；Model 节写 `ROUTINE_NAME / builtinTemplate / toSchedules / summary / anyOverlap / renameError`；ViewModel 节写模板相关字段和方法（`applyRoutine` 已删）；View 节写 📋 入口、列表、预览、整天替换确认、`TimeRow` 的 `clickable` 参数。

- [ ] **Step 9: Commit**

```bash
git add app/src/main/java/love/panyi/forever/ui/schedule/   # CLAUDE.md 已被 gitignore，只改不提交
git commit -m "feat: template list, preview and apply UI"
```
