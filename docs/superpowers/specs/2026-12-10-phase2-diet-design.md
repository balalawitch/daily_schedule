# 第 2 期详细设计：每日 / 每周饮食 + 日程轻联动

日期：2026-12-10 状态：待主人确认
上位文档：[总体路线图](2026-12-09-product-roadmap-design.md) §4 第 2 期
前置：[第 1 期设计](2026-12-09-phase1-profiles-status-design.md)（多成员已完成，饮食数据直接按成员隔离）
样式图（主人已确认「都挺好」）：https://claude.ai/artifact/Mw2VfJFVu87HntjhDJ2JW5 —— ① 日视图 ② 周视图 ③ 记一顿面板 ④ 日程页联动 ⑤ AI 导入周食谱预览

---

## 1. 目的

- **饮食记录**：每个成员按天记录早餐 / 午餐 / 下午茶 / 晚餐吃什么，一句大白话就行；计划好的一顿吃完点一下「吃了」。
- **周总览**：一屏看一周四餐，一眼看出有没有重样。
- **AI 导入周食谱**：粘贴幼儿园 / 食堂 / 家庭一周菜单，预览确认后批量写成「已计划」。
- **日程轻联动**：日程页里的餐点行和「此刻」卡直接显示这顿吃什么，做饭 / 带娃时不用来回切页面。
- 为第 3 期「下一顿吃什么」积累按成员隔离的饮食历史。

## 2. 目标 / 非目标 / 反目标

**目标**
- 底部双 Tab：`日程` | `饮食`；两页共用成员胶囊与选中日期。
- 饮食页日视图、周视图；记一顿面板（状态 / 菜品 / 反馈 / 记一笔 / 同步给其他成员）；「吃了」一键确认。
- AI 导入一周食谱 → 预览 → 写入当前周。
- 日程页餐点行、此刻卡显示当天这顿的菜单。

**非目标**
- 第 3 期的 AI 推荐、成员饮食偏好 / 忌口（`dietNote`）。
- 卡路里与营养素、菜谱库、拍照识别。
- 按成员自定义默认餐次（见 §9 决定 3）。
- 日程编辑时手动关联餐次（路线图决策 4 的「B 兜底」，见 §9 决定 4）。

**反目标（做到了也算失败）**
- 已有日程、记录、模板、成员数据受任何影响；没有饮食数据的老用户打开饮食页崩溃。
- 切换成员后饮食页残留上一个成员的数据，或写入落到别人的文件里（「同步给其他成员」除外）。
- AI 导入覆盖了已经确认「已吃 / 没吃」的那几顿。
- 日程页为了显示菜单破坏了时间轴不重叠、一行一个点击焦点的现有约束。

## 3. 约束

沿用 `CLAUDE.md`：单 Activity、Compose（Material3）、`View → ViewModel → Model`；不引入 DI / 导航库 / 数据库 / 序列化库；存储为 `SharedPreferences` + `org.json`；中文文案硬编码；单元测试纯 JVM，无 Robolectric。
配色只用 `Color.kt` 现有角色：蓝色系管日程与餐食，杏橙（tertiary）只用于提醒类角标（「重样」与现有「超时」同一用法）。

## 4. 方案选择

| 方案 | 做法 | 取舍 |
|---|---|---|
| **A. 餐食存进成员现有的日程文件，新建 `DietViewModel`（✅ 我的选择）** | `ScheduleRepository` 增加餐食读写，键 `m_<date>` 存在当前成员的 `schedule` / `schedule_<id>` 文件里；饮食页由新的 `DietViewModel` 驱动；AI 导入沿用 `ImportViewModel`，增加「周食谱」模式 | 切换成员、删除成员**零额外代码**（第 1 期的 `switchTo` / `deleteProfileData` 自动覆盖）；日程页联动只需把当天餐食放进 `DayData`。代价：`ScheduleRepository` 接口变宽 |
| B. 独立 `MealStore` + 独立文件 | 餐食单独一套 Repository 与 prefs 文件 | ❌ 切换 / 删除成员要在两个 Store 同步做，正是第 1 期刻意避免的「两处当前成员」 |
| C. 饮食状态塞进 `ScheduleViewModel` | 不新建 ViewModel，日期天然共享 | ❌ `ScheduleViewModel` 已约 350 行，再加饮食会失控 |

**选中日期怎么共享**：日期仍只存在 `ScheduleViewModel`（`SavedStateHandle`，旋转 / 回收后不丢）。饮食页的 View 把 `state.date` 传给 `DietViewModel.show(date)`（`LaunchedEffect(date)`），饮食页上的选日期、切周也调用 `ScheduleViewModel.selectDate`。两个 ViewModel 互不依赖，仍是 View → ViewModel 单向。

**AI 导入为什么扩展 `ImportViewModel` 而不新建**：输入面板、引擎设置、测试连接、取消、格式不合格自动重试 1 次都可原样复用；只有「调哪个生成方法」和「预览 / 保存」不同，用独立的状态字段承载。

## 5. 数据

### 5.1 模型（新文件 `data/Meal.kt`，纯逻辑）

```kotlin
enum class MealStatus(val label: String) { PLANNED("已计划"), EATEN("已吃"), MISSED("没吃") }
// 「待定」= 这一餐没有记录，不是一个状态值

data class Meal(
    val slot: String,          // 餐次名：默认四餐之一，或「加一餐」时起的名字
    val dishes: String,        // 一句话菜品，如「番茄炒蛋、蒜蓉西兰花、米饭」
    val status: MealStatus,
    val tags: List<String> = emptyList(),  // 反馈，取自 FEEDBACK_TAGS，可多选
    val note: String = "",     // 记一笔
    val source: String = "",   // 来源，如「幼儿园食谱」；手动改过菜品后清空
)

val DEFAULT_SLOTS = listOf("早餐", "午餐", "下午茶", "晚餐")
val FEEDBACK_TAGS = listOf("爱吃", "一般", "吃得少", "偏油", "偏咸")
```

- 一天内 `slot` 唯一。默认四餐即使没有记录也总在日视图出现（显示为「待定」）；自定义餐次只在有记录时存在，清空就消失。
- **时间过了自动算已吃（主人选定 A）**：与第一期「时间过了自动打勾」同一规矩。存储的仍是 `PLANNED`，显示与统计用推导出的状态 `effectiveStatus(meal, date, today, nowMinute, slotEnd)`：
  - 比今天早的日期：`PLANNED` → 已吃；
  - 今天：匹配到的日程结束时间 ≤ 此刻 → 已吃；没匹配到日程的，今天一直是已计划，到第二天才算已吃；
  - 其余情况与 `EATEN` / `MISSED` 原样返回。
  - 自动算已吃的一顿与手动确认的看起来一样（灰卡 + ✓），没吃的点开改成「没吃」即可。日视图、周视图、星期条小点、小结、导入合并、第 3 期的饮食历史都用推导后的状态。
- 校验（纯函数）：
  - `dishesError(status, dishes)`：已计划 / 已吃时菜品不能为空（「写一下吃什么」）；最长 100 字（「最多 100 个字」）。没吃时可空。
  - `slotNameError(name, taken)`：「加一餐」的名字不能为空、最多 6 个字、不能与当天已有餐次（含默认四餐）重名。

### 5.2 存储（`ScheduleStore`）

- 当前成员文件里新增键 `m_<yyyy-MM-dd>`：餐食数组 JSON `[{slot,dishes,status,tags,note,source}]`，整天覆盖写入，同日程。
- `mealsToJson / mealsFromJson` 为纯函数（放 `ScheduleJson.kt` 或新 `MealJson.kt`）：缺字段读成默认值；`status` 不认识或 `slot` 为空的条目跳过，不崩溃；同一 `slot` 重复时保留第一条。
- 老用户没有 `m_` 键 → 读成空列表，饮食页全部「待定」。**零迁移**。
- 切换 / 删除成员：`m_` 键与日程在同一文件，第 1 期的 `switchTo` / `deleteProfileData` 直接覆盖。删除成员确认文案补上「饮食记录」。

### 5.3 `ScheduleRepository` 接口变化

```kotlin
data class DayData(schedules, backups, records, val meals: List<Meal> = emptyList())   // observeDay 一并读 m_<date>

fun observeMeals(dates: List<LocalDate>): Flow<Map<LocalDate, List<Meal>>>   // 周视图 / 星期条小点 / 导入预览
suspend fun saveMeals(date: LocalDate, meals: List<Meal>)                    // 当前成员

// 只给「同步给其他成员」用：读写指定成员的文件，不改变当前成员
suspend fun loadMealsOf(profileId: String, date: LocalDate): List<Meal>
suspend fun saveMealsOf(profileId: String, date: LocalDate, meals: List<Meal>)
```

`saveMeals` 后 `version + 1`，`observeDay` 与 `observeMeals` 都重新发射。`saveMealsOf` 写的是别的文件，不需要通知。测试里的假 Repository 要补上这几个方法。

### 5.4 纯逻辑（`data/Meal.kt`，全部可 JVM 测试）

**餐次与日程的匹配** `matchSlot(scheduleTitle, slots): String?`
- 只看 `splitTitle(title).name`（「·」之前、去掉 ⏰），避免「刷牙 · 吃完奶和早餐再刷」误匹配。
- 默认四餐带同义词：早餐 ← 早餐 / 早饭 / 早点；午餐 ← 午餐 / 午饭 / 中饭 / 中餐；下午茶 ← 下午茶 / 点心 / 午点；晚餐 ← 晚餐 / 晚饭。自定义餐次按名字本身匹配。名字包含关键词即算。
- 同一天多条日程匹配同一餐次时取最早的一条。内置作息里「⏰ 早餐」「⏰ 晚餐」能匹配，「在校 · …午餐…」不匹配（午餐在学校，日视图里不带时间）。

**日视图的行** `mealRows(meals, schedules): List<MealRow>`，`MealRow(slot, meal: Meal?, time: Int?, end: Int?)`
- 默认四餐 + 当天的自定义餐次；`time` / `end` = 匹配到的日程开始 / 结束分钟，没有则为 null（`end` 供 `effectiveStatus` 判断今天是否已过）。
- 排序键：有 `time` 用 `time`；否则默认四餐用锚点时间（早餐 07:00、午餐 12:00、下午茶 15:00、晚餐 18:00，只用于排序、不显示），自定义餐次排在最后。

**重样** `repeatedDishes(week: Map<LocalDate, List<Meal>>): Set<String>`
- 只看本周（周一到周日）已计划 / 已吃的餐；菜品按「、，,；; 空格 和」拆分、去首尾空格。
- 忽略主食 / 饮品 / 单一水果等天天吃很正常的条目：内置常量 `STAPLES`（如 米饭、白米饭、杂粮饭、馒头、花卷、面包、粥、白粥、小米粥、牛奶、豆浆、酸奶、鸡蛋、水煮蛋、苹果、香蕉……，实现时补全）。
- 出现在两顿及以上的菜返回；包含其中任一菜的格子显示「重样」角标。

**导入合并** `mergeImported(existing: List<Meal>, imported: List<Meal>): MergeResult`
- 对导入的每一餐：当天同名餐次的推导状态是「已吃（含自动算的）/ 没吃」→ **保留原记录**，列入 `kept`；否则（没有记录或已计划）→ 写成「已计划」并带上 `source`。
- 当天导入里没提到的餐次原样保留。
- 预览「将写入 N 顿」与划掉的「已吃 · 不覆盖」都来自这个结果。

**周食谱解析** `parseWeekMeals(raw): WeekMealPlan`，与 `parsePlan` 同一套路：
- 截取第一个 `{` 到最后一个 `}`，解析 `{"title":"幼儿园食谱","days":[{"weekday":1,"meals":[{"slot":"午餐","dishes":"…"}]}]}`。
- `weekday` 1–7（周一 = 1）；同一天同一餐次重复时合并菜品；`slot` 为空、`dishes` 为空的条目丢掉；`weekday` 越界抛 `PlanParseException`；一顿都没有 → `PlanParseException(empty = true)`（不重试）。
- `slot` 不在默认四餐时先用同义词归一（如「午饭」→ 午餐），归不了的当自定义餐次（如「上午加餐」），超过 6 个字截断。
- `title` 为空时用「AI 导入」，作为每顿的 `source`。

## 6. 界面（以样式图为准）

### 6.1 外壳与底部 Tab

- 新增外壳 composable（如 `ui/MainScreen.kt`）：外层 `Scaffold` 的 `bottomBar` 为 Material3 `NavigationBar`，两项「日程」「饮食」（线条图标：日历 / 碗，补进 `LineIcons`）。当前 Tab 用 `rememberSaveable`，冷启动总是「日程」。
- `ScheduleScreen` 原样作为日程 Tab 内容（内部 Scaffold、新建按钮、Snackbar 不变，新建按钮在底栏之上）。
- `ProfileScreen`（成员面板）与 `ImportScreen` 从 `ScheduleScreen` 末尾**挪到外壳**，两个 Tab 都能打开。成员管理仍归 `ScheduleViewModel`。
- 两个 Tab 顶部都有成员胶囊；切换成员流程不变（`switchProfile` 是唯一入口）。
- 矮屏（高度 < 480dp）：底栏保留；饮食页 header 与日程页一样随列表滚走。

### 6.2 饮食 · 日视图（样式图 ①）

- 顶部：成员胶囊 → 日期行（日期、星期、「今天」标签；非今天时显示「今天」按钮；右侧「日 | 周」切换 + ✨ 导入周食谱）→ 星期条。
  - 星期条每天数字下画小点：● = 已吃、○ = 已计划，最多 5 个。
  - 饮食页不放 📋 模板和 📅 日期选择器（日期与日程页共享，需要跳远日期去日程页选）。
- 小结一行：「已吃 N · 已计划 N · 待定 N」，有没吃时追加「没吃 N」。
- 餐次行（`mealRows`），左侧 48dp 时间栏与时间轴一致，按推导状态（`effectiveStatus`）分四种样式，沿用日程状态视觉：
  - **待定**：虚线框（同空档）+「待定」+「＋ 记一笔」提示。
  - **已计划**：蓝卡（`primaryContainer`）+「已计划」标签 + 来源 + 菜品；卡内两个真按钮「改一改再确认」「✓ 吃了」。
  - **已吃**：灰卡（`surfaceContainerHigh`）+ ✓ +「已吃」标签 + 菜品 + 反馈标签 + 记一笔。
  - **没吃**：更淡的灰（`surfaceContainer`）、菜品划线、无 ✓。
- 点行 → 记一顿面板；「✓ 吃了」直接把状态改为已吃（不开面板）；「改一改再确认」打开面板并预选「已吃」。
- 列表末尾「＋ 加一餐」→ 记一顿面板，顶部多一个「餐次名」输入框。
- 时间栏下方小字「左侧时间取自当天日程」只在样式图里做说明，**不进 App**。

### 6.3 饮食 · 周视图（样式图 ②）

- 「日 | 周」切换是界面状态（`rememberSaveable`），不进 ViewModel。
- 标题「12月7日 – 13日」+ ‹ › 切周（选中日期 ±7 天，调用 `selectDate`）。
- 图例一行；表格：左列星期 + 日期（今天蓝底），四列为默认四餐；自定义餐次只在日视图出现。
- 格子样式同日视图四态，菜品最多 2 行省略；包含重样菜的格子带杏橙「重样」角标。
- 点某一天整行 → 选中该日期并切回日视图。

### 6.4 记一顿面板（样式图 ③，`ModalBottomSheet`）

- 标题：餐次名 + 「12月10日 星期四 · 11:30」（无匹配日程时不显示时间）。
- **状态**分段：待定 / 已计划 / 已吃 / 没吃。
  - 打开时的默认值：已有记录用推导状态（自动算已吃的预选「已吃」，保存后存成 `EATEN`）；没有记录时，日期已过、或今天且匹配日程的结束时间已过 → 「已吃」，否则「已计划」。
  - 选「待定」并保存 = 删除这一餐的记录。
- **菜品**输入框，标签随状态变：打算吃什么 / 实际吃了什么 / 原本打算吃什么；提示「一句大白话就行，不用填克数和热量」。
- **吃得怎么样**（仅「已吃」时显示）：`FEEDBACK_TAGS` 多选 chips + 「记一笔」单行输入。
- **同一顿饭也记给**：其他成员的胶囊，可多选，**每次默认不选**；只有 1 个成员时不显示。
- 底部：清空这顿（红字，仅已有记录时显示）/ 取消 / 保存；校验错误显示在对应输入框下。
- 保存时菜品和保存前不一样 → `source` 清空。

**同步给其他成员**：对每个勾选的成员，`loadMealsOf` → 同名餐次写入本次的菜品与状态（**保留对方自己的反馈、记一笔**；对方没有这顿就新建，不带反馈）→ `saveMealsOf`。

### 6.5 日程页轻联动（样式图 ④）

- `ScheduleUiState` 从 `DayData.meals` 推出 `mealOf(schedule): Pair<slot, Meal?>?`（用 `matchSlot`）。
- **时间轴蓝卡**（未完成未跳过的日程）匹配到餐次时，标题下多一行：碗图标 + 菜品；没有记录时为「还没定吃什么」。**只显示、不单独可点**，点整行仍是编辑日程（保持一行一个焦点）。已完成 / 已跳过行不显示菜单。
- **此刻卡**：进行中的日程匹配到餐次时，在标题下加一块菜单卡（菜品 + 「已计划 · 来源」/「已吃」），点它切到饮食 Tab 日视图。没有记录时不显示这块。
- `NowInlineRow`、`FloatingNow` 不显示菜单。
- 只改显示，不碰 `buildTimeline`、不重叠校验与 LazyColumn key。

### 6.6 AI 导入周食谱（样式图 ⑤）

- 饮食页 ✨ → `ImportViewModel.openMeals(weekStart)`，`weekStart` = 当前选中日期所在周的周一；日程页 ✨ 仍是原来的日程导入。
- 输入面板复用：标题「导入一周食谱」，占位提示「粘贴幼儿园 / 食堂 / 家里的一周菜单」，上限同为 2000 字；未配置引擎时同样先打开设置面板。
- 生成：`ScheduleGenerator` 增加 `generateWeekMeals(text, retryHint): WeekMealPlan`，`CloudGenerator` 用新的系统提示词 `MEAL_SYSTEM_PROMPT`（只输出 JSON；周一 = 1；餐次尽量用早餐 / 午餐 / 下午茶 / 晚餐；原文说「每天一样」就把 7 天都列出；`title` 给这份食谱起个简短名字），解析失败带原因重试 1 次，与日程导入一致。
- 预览（全屏 `Dialog`）：
  - 顶栏 ✕ +「预览本周食谱」；说明行「识别出 X 天 · Y 顿，写入 🐣 宝宝 的 M月D日–D日」+「点任意一顿可以改；已吃 / 没吃的不会被覆盖」。
  - 星期 Tab 只列出识别到的那几天；每顿一张卡：将写入的为蓝卡「将写为已计划」，会被保留的为灰卡划线「已吃 · 不覆盖」（打开预览时按当时数据用 `mergeImported` 算）。
  - 点蓝卡 → 小弹窗改菜品或删掉这一顿；一天删空就去掉这天的 Tab。
  - 底部：「重新识别」（回到输入面板，保留上次文字）/「写入本周（N 顿）」。
- 写入：对每一天**重新读取**当天餐食再 `mergeImported` → `saveMeals`；完成后关闭预览，Snackbar「已写入 N 顿」。写入对象始终是当前成员。

## 7. ViewModel

**`DietViewModel`（新，`ui/diet/`）**，构造参数 `ScheduleRepository`、`ProfileRepository`，在 `MainActivity` 用同一个 `store` 创建。
- 状态：当前日期、`nowMinute`（同 `ScheduleViewModel` 每 30 秒刷新，今天的餐到点自动变已吃）、本周 `week: Map<LocalDate, List<Meal>>?`（`null` = 加载中）、当天日程（用于时间栏，来自 `observeDay`）、正在编辑的餐（`editing`，含是否新增餐次）、校验错误、Snackbar `message`。
- `show(date)`：日期变了就切换观察本周的 `observeMeals` 与当天的 `observeDay`；换周时先把 `week` 置 null。
- 方法：`editMeal(slot)` / `addMeal()` / `cancelEdit()` / `saveMeal(...)` / `clearMeal(slot)` / `markEaten(slot)`。
- 所有写入在 `week == null` 时直接返回；写入前校验，校验放纯函数。
- 切换成员：`switchTo` 让两个 Flow 同步重新发射，`DietViewModel` 无需感知；切换只发生在成员面板，此时记一顿面板已关闭。

**`ImportViewModel`（改）**
- 增加模式（日程 / 周食谱）与 `weekStart`；新增 `mealPreview: WeekMealPlan?`、预览中正在编辑的一顿及校验错误。
- `generate` 按模式调用 `generate` 或 `generateWeekMeals`，重试、取消、错误处理共用。
- 新增 `saveWeekMeals()` 与预览编辑方法；原日程导入行为不变。

**`ScheduleViewModel`（小改）**
- `ScheduleUiState` 暴露当天餐食与 `mealOf(schedule)`，供时间轴和此刻卡显示。

## 8. 测试

**JVM 单元测试（必做）**
- `mealsToJson / FromJson`：往返一致；缺字段默认值；未知状态、空餐次跳过；重复餐次保留第一条。
- `matchSlot`：四餐同义词；只看「·」前的名字（「刷牙 · 吃完奶和早餐再刷」不匹配）；⏰ 前缀；自定义餐次；内置作息的匹配结果。
- `effectiveStatus`：过去日期的已计划 → 已吃；今天按匹配日程结束时间；今天没匹配日程的保持已计划；已吃 / 没吃不变。
- `mealRows`：有时间按时间排、无时间按锚点、自定义餐次在后。
- `repeatedDishes`：跨天重复被找出；`STAPLES` 被忽略；没吃不算。
- `mergeImported`：已吃 / 没吃保留，已计划与空白被写入，未提及的餐次不动。
- `parseWeekMeals`：正常、带解释文字、同义词归一、自定义餐次、越界 weekday、全空（empty）。
- 校验：`dishesError`、`slotNameError`。
- `DietViewModel`（仿 `ScheduleViewModelTest` 用假 Repository）：保存、「吃了」、选待定即删除、同步保留对方反馈、加载中不写入。

**真机 / 模拟器手动验收**
- 老数据覆盖安装：日程、成员、模板不变，饮食页全部待定。
- 导入后翻到前几天：已计划的显示为已吃；今天晚餐日程结束后自动变已吃。
- 记一顿 → 吃了 → 周视图出现、重样角标正确；切换成员后看到各自的饮食；删除成员后其饮食一并清除。
- 内置作息套用后，日程页早餐 / 晚餐行显示菜单，此刻卡在晚餐时显示菜单卡，点它切到饮食页。
- AI 导入一段幼儿园周食谱：预览、改一顿、写入；已吃的那顿未被覆盖。
- 360dp 窄屏：两个 Tab 顶部按钮不被挤掉；横屏矮屏可用。

## 9. 我替主人做的决定（请审阅时留意）

1. 餐食存进成员现有的日程文件（键 `m_<date>`），不另建文件。
2. 「待定」不存储，就是没有记录；选「待定」保存 = 删除这一餐。
3. 默认四餐（早餐 / 午餐 / 下午茶 / 晚餐）所有成员相同、不能删，不想记就留着「待定」；临时多吃的用「加一餐」。
4. 餐次与日程只按标题关键词匹配（路线图决策 4 的 A），暂不做日程编辑时手动关联（B）。
5. 日程页的菜单只显示、不单独可点（此刻卡里的菜单卡除外）。
6. 「同一顿饭也记给」每次默认不选；同步只带菜品与状态，不覆盖对方的反馈和记一笔。
7. 反馈标签 5 个、可多选，只在「已吃」时出现。
8. 重样只在同一周内比，忽略主食 / 饮品等常见条目。
9. 周视图只列默认四餐，自定义餐次只在日视图看。
10. 饮食页不放日期选择器和模板按钮；日期与日程页共享。
11. AI 导入写入当前选中日期所在的那一周；已吃 / 没吃的不覆盖。
12. AI 导入记下来源名（如「幼儿园食谱」），手动改过菜品就清掉。
13. 冷启动总是打开「日程」Tab。
14. ✅ 主人已选定：计划好的一顿时间过了自动算已吃（只推导、不改存储）；今天没对上日程的，到第二天才算。

## 10. 留给实现者

- 外壳文件名与位置、饮食相关文件拆分（建议 `ui/diet/DietViewModel.kt`、`DietScreen.kt`、`MealSheets.kt`、导入预览放 `ImportSheets.kt` 或新文件）。
- `STAPLES` 的完整列表。
- 碗、‹ › 等线条图标的具体画法。
- 深色模式下各状态的配色取值（只在现有主题角色中挑）。
- **必做**：实现完成后同步更新 `CLAUDE.md`（`m_` 键、`Meal` 与纯函数、`DietViewModel`、外壳与底部 Tab、`ImportViewModel` 的两种模式、架构树）。
