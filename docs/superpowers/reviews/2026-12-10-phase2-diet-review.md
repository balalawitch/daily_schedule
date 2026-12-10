# 第 2 期代码 Review 与设计核验记录

- **分支**：`feature/phase2-diet`（审阅基线：`9ae0ced`，对比 `feature/phase1-profiles-status` `54c1dc6`）
- **核验文档**：[2026-12-10-phase2-diet-design.md](../specs/2026-12-10-phase2-diet-design.md)
- **日期**：2026-12-10

---

## 1. 设计核验结论

整体架构清晰，复用第 1 期按成员分文件的 `ScheduleStore`（键 `m_<date>`）实现零迁移与天然隔离，纯逻辑、ViewModel 与单元测试覆盖度高：

- **§5.1–5.3 模型、存储与接口**：`Meal`、`MealStatus`、`DEFAULT_SLOTS`、`FEEDBACK_TAGS`、`m_<date>` 存储、`mealsToJson` / `mealsFromJson`、删除成员确认文案补充「饮食记录」、`DayData.meals` 及 `ScheduleRepository` 新增方法均符合设计。
- **§5.4 纯逻辑**：`matchSlot`、`mealRows`、`effectiveStatus`、`repeatedDishes`、`mergeImported`、`parseWeekMeals` 实现与设计完全对齐。
- **§6.1–6.6 界面与交互**：双 Tab 外壳、日/周视图、记一顿面板、日程页餐点轻联动与 AI 导入周食谱全流程均已落地，但存在下方列出的状态推导边界与窄屏/布局问题。
- **§8 单元测试**：`MealTest`、`MealLogicTest`、`WeekMealParseTest`、`DietViewModelTest`、`ImportViewModelTest`、`ScheduleViewModelTest` 覆盖了设计文档要求的全部必测项。
- **§10 必做项（需本地确认）**：`CLAUDE.md` 在 `.gitignore` 中被忽略、未纳入 git，请在维护该文件的开发机上确认已同步更新。

---

## 2. 发现的问题

### [中] 1. 选中本周其他日期时，「今天」到点自动算已吃的状态会在周视图与星期条回退为「已计划」

- **位置**：`app/src/main/java/love/panyi/forever/ui/diet/DietViewModel.kt`（`DietUiState.weekStatus` L57–L60、`show(date)` L93–L107）
- **原因**：`weekStatus(day, meal)` 仅在 `day == date` 时才取 `rows` 中的日程结束时间 `end`，其余日期 `end = null`：
  ```kotlin
  fun weekStatus(day: LocalDate, meal: Meal): MealStatus {
      val end = if (day == date) rows.firstOrNull { it.slot == meal.slot }?.end else null
      return effectiveStatus(meal, mealPassed(day, today, nowMinute, end))
  }
  ```
- **影响**：例如今天（周四）早餐日程 07:30 已结束，选中周四时星期条显示 `●`、周视图显示灰卡「已吃」；一旦点击查看周三或周五（仍在同一周），周四的 `day != date` 导致 `end` 变为 `null`，周四早餐在星期条和周视图里会突然回退为 `○` / 蓝卡「已计划」。与设计 §5.1「日视图、周视图、星期条小点、小结都用推导后的状态」不一致。
- **建议修复**：参考 `ImportViewModel.keptFor`，当 `today in weekDates` 时额外订阅 `observeDay(today)` 缓存 `todaySchedules`；`weekStatus` 只要 `day == today` 即用 `todaySchedules` 计算 `end`。

### [中] 2. 记一顿面板 4 项 `SegmentedButton` 漏传 `icon = {}`，360dp 窄屏选中「已计划」会折行

- **位置**：`app/src/main/java/love/panyi/forever/ui/diet/MealSheets.kt`（L100–L108）
- **原因**：`DietHeader` 的「日 | 周」传了 `icon = {}`，但 `MealSheet` 的四态分段按钮（`待定 / 已计划 / 已吃 / 没吃`）未传 `icon = {}`。360dp 屏内宽 320dp，每格仅 80dp，扣掉默认水平内边距（24dp）与选中态勾选图标（~26dp）后仅剩约 30dp，「已计划」三字会被挤成两行。
- **建议修复**：补充 `icon = {}`，给标签文本加 `maxLines = 1`，必要时适度收窄 `contentPadding`。

### [中] 3. 双层 `Scaffold` 导致日程 Tab 的 Snackbar 遮挡右下角新建 FAB

- **位置**：
  - `app/src/main/java/love/panyi/forever/ui/MainScreen.kt`（L43 `snackbarHost`）
  - `app/src/main/java/love/panyi/forever/ui/schedule/ScheduleScreen.kt`（内层 `Scaffold` 的 `floatingActionButton`）
- **原因**：`SnackbarHost` 位于外层 `MainScreen` 的 `Scaffold`，而新建日程的 `FloatingActionButton` 仍在内层 `ScheduleScreen` 的 `Scaffold` 中。外层 `Scaffold` 无法感知内层 FAB，在日程页套用模板或 AI 导入完成后弹出 Snackbar 时会直接压住 FAB。
- **建议修复**：将 `FloatingActionButton` 提升至 `MainScreen` 的 `Scaffold`（仅 `tab == TAB_SCHEDULE` 时渲染），并移除 `ScheduleScreen` 的内层 `Scaffold`。

### [中] 4. 饮食页顶栏 `DietHeader` 在 360dp 窄屏上存在省略与裁切问题

- **位置**：`app/src/main/java/love/panyi/forever/ui/diet/DietScreen.kt`（`DietHeader` L170–L214）
- **细节**：
  1. **周视图**：右侧 `SegmentedButtonRow(104.dp)` + `ImportEntryButton(48.dp)` 占 152dp，左侧两个默认 48dp 的 `IconButton`（`‹` `›`）占 96dp，中间日期区间（如 `12月7日 – 13日` 或跨月 `11月30日 – 12月6日`）只剩约 80dp，在 360dp 屏会直接被省略为 `12月7日 –…`。建议缩小左右翻周按钮宽度或将「日 | 周」收窄至 `88.dp`。
  2. **日视图（非今天）**：显示「今天」按钮时左侧仅剩约 116dp，「周四」仅设置了 `overflow = TextOverflow.Clip`，未沿用 `ScheduleScreen.kt` `WeekHeader` 里的 `weekdayFits` 隐藏逻辑，窄屏下星期文字会被拦腰截断半个字。

### [低] 5. AI 周食谱导入的两处细节瑕疵

- **位置**：
  - `app/src/main/java/love/panyi/forever/ui/diet/MealImportPreview.kt`（L120）
  - `app/src/main/java/love/panyi/forever/ui/schedule/ImportViewModel.kt`（`kept` 字段与 `keptFor`）
  - `app/src/main/java/love/panyi/forever/ui/schedule/ImportSheets.kt`（L78）
- **细节**：
  1. `PreviewMealCard` 硬编码了 `"已吃 · 不覆盖"`，当当天原有记录状态为「没吃」（`MealStatus.MISSED`）时也会误显示为「已吃 · 不覆盖」。建议将 `kept` 改为 `Map<Int, Map<String, MealStatus>>`，按实际状态展示 `"${status.label} · 不覆盖"`。
  2. `ImportScreen` 已将 `scheduleText` 与 `mealText` 拆分保存，但 `truncated` 仍共用单个布尔值：在日程导入触发超 2000 字截断后，再点饮食页 ✨ 打开空白输入框，仍会残留「超过 2000 字的部分已截断」提示。建议拆分为两个状态或在模式切换时独立计算。

### [低] 6. 其他边界、测试与清理项

- **「加一餐」里仍可选「待定」**（`MealSheets.kt` L42、L100–L108）：新增自定义餐次（`edit.isNew == true`）时「待定」无实际意义——输入名字选「待定」点保存会静默不新增，不输名字点保存反报「名字不能为空」。建议新增餐次时隐藏「待定」，仅展示 已计划 / 已吃 / 没吃。
- **日程页蓝卡对「没吃」且无菜品的回落文案**（`ScheduleScreen.kt` L907）：若未过期的某餐被标记为「没吃」且菜品为空，当前会显示 `"还没定吃什么"`；建议改为 `link.meal?.dishes?.ifEmpty { link.status?.label } ?: "还没定吃什么"`。
- **单测午夜时间边界风险**（`ScheduleViewModelTest.kt` L158 `mealOfLinksEarliestMatchingSchedule`）：用例构造了 `00:01–00:02` 的日程并依赖系统当前时间 `LocalTime.now()`，在 `00:00–00:01` 运行测试会偶发失败。
- **未使用字段清理**（`DietViewModel.kt` L44 `message` 与 `messageShown()`）：目前无任何写入与 UI 消费，可移除或在 `DietScreen` 接入 `snackbar`。
- **继承自第 1 期的两项问题**：本分支仍包含第 1 期 Review 中指出的 `ScheduleScreen` 切换成员未重置滚动位置 / `expanded`，以及 `ProfileSheets` 缺少 `verticalScroll`（`MealSheets.kt` 本身已正确加上 `verticalScroll`）。
