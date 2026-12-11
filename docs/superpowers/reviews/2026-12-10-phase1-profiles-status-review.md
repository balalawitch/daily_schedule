# 第 1 期代码 Review 与设计核验记录

- **分支**：`feature/phase1-profiles-status`（审阅基线：`54c1dc6`，对比 `origin/main` `63909cb`）
- **核验文档**：[2026-12-09-phase1-profiles-status-design.md](../specs/2026-12-09-phase1-profiles-status-design.md)（按 `3152d6e` 修订后的版本）
- **日期**：2026-12-10

---

## 1. 设计核验结论

核心功能、数据结构、隔离策略、状态闭环及 JVM 单元测试与第 1 期详细设计**整体高度一致**：

- **§5.1 模型与校验**：`Profile`、12 个预设 emoji、默认 id `"default"`、`codePointCount <= 10` 及三段错误文案均完全一致。
- **§5.2 存储与唯一切换入口**：`ProfileRepository` + `ProfileStore` + `resolveProfiles`；`ScheduleStore` 默认成员沿用 `"schedule"` 实现零迁移；`deleteProfileData` 先 `clear().commit()` 再删文件；`switchProfile` 严格按「置空 `day` → `switchTo` → `saveActive`」执行，所有写入方法均在 `day == null` 时拦截。
- **§5.3 成员 UI**：顶部独立成员胶囊行（矮屏随 `header` 滚动，未改动 `WeekHeader`）、切换面板、共用新增/编辑面板、删除确认弹窗及删除顺序均符合设计。
- **§6.1–6.4 日程状态闭环**：`SKIPPED` 文案改为「已跳过」、旧 `UNDONE` 读成 `SKIPPED` 且保留起止时间与备注、未知 status 跳过、`DayProgress.skipped`、删除 `reopenRecord`、时间轴淡底+划线+标签+无 ✓、编辑弹窗仅对等待/进行中显示「跳过」、此刻卡左侧描边「跳过」+ 四格统计（「已跳过」不可点）、补记面板提前跳过隐藏实际时间与 chips、上划提示取 `before.size` 且文案一致。
- **§7 单元测试**：`ProfileTest`、`ScheduleJsonTest`、`ProgressTest`、`ScheduleViewModelTest` 覆盖了文档必做用例。
- **§8 必做项（需本地确认）**：`CLAUDE.md` 在 `.gitignore` 中被忽略、未纳入 git，请在维护该文件的开发机上确认已同步更新。

---

## 2. 发现的问题

### [中] 1. 切换成员后列表滚动位置与「此刻」卡展开态不会重置

- **位置**：`app/src/main/java/love/panyi/forever/ui/schedule/ScheduleScreen.kt`（L101、L124–L126）
- **原因**：
  `ScheduleViewModel.switchProfile` 在 `Dispatchers.Main.immediate` 下先把 `day` 置为 `null`，随后立刻同步调用 `repository.switchTo(id)` 重新发射新成员的 `day`。在 Compose 视角下，同一帧内 `loaded`（`state.day != null`）始终保持 `true`，且 `state.date` 未变化，因此：
  - `var expanded by remember(state.date) { mutableStateOf(true) }` 不会重置；
  - `LaunchedEffect(state.date, loaded)` 不会触发重新滚动。
- **影响**：成员 A 向上翻看历史并折叠了此刻卡后切到成员 B，页面会停留在成员 A 原先的滚动偏移和折叠状态，不会自动锚定到成员 B 的「此刻」或首条日程。
- **建议修复**：将 `state.activeProfileId` 加入两处 key：
  ```kotlin
  var expanded by remember(state.date, state.activeProfileId) { mutableStateOf(true) }

  LaunchedEffect(state.date, state.activeProfileId, loaded) {
      if (loaded) listState.scrollToItem(anchorIndex)
  }
  ```

### [中] 2. `ProfileListSheet` 与 `ProfileEditSheet` 缺少垂直滚动，矮屏或弹键盘时底部按钮可能被遮挡

- **位置**：`app/src/main/java/love/panyi/forever/ui/schedule/ProfileSheets.kt`（`ProfileListSheet`、`ProfileEditSheet` 顶层 `Column`）
- **原因**：两个 `ModalBottomSheet` 内容区均使用无滚动的普通 `Column`。
- **影响**：
  - 在横屏矮屏（高度 < 480dp）或打开编辑面板弹出软键盘时，标题 + 输入框 + 12 个 emoji 网格 + 底部操作行容易超出可视高度，导致「删除成员 / 取消 / 保存」按钮不可达；
  - 成员数量较多时，`ProfileListSheet` 也会超出屏幕高度。
- **建议修复**：参考 `ImportSheets.kt`，为两个面板的 `Column` 加上 `.verticalScroll(rememberScrollState())`。

### [低] 3. 360dp 窄屏及放大系统字体下的布局拥挤风险

- **位置**：
  - `app/src/main/java/love/panyi/forever/ui/schedule/ScheduleScreen.kt`（`NowCard` L580–L598、`StatCell` L623–L648）
  - `app/src/main/java/love/panyi/forever/ui/schedule/ScheduleDialogs.kt`（`ScheduleDialog` `dismissButton`）
- **细节**：
  1. `StatCell` 由 3 格改为 4 格后仍沿用 `padding(horizontal = 12.dp)`，360dp 屏每格净宽约 49dp，放大系统字体时「已完成 / 进行中 / 已跳过」容易折行。建议收窄水平内边距至 `8.dp` 并为标签加 `maxLines = 1`。
  2. `NowCard` 中「跳过」收窄了 `contentPadding`，但右侧「提前完成」仍使用默认 24dp 水平内边距，360dp 屏下左侧「还剩 1 小时 35 分钟」容易换行。建议同步适度收窄「提前完成」的水平内边距。
  3. `ScheduleDialog` 的 `dismissButton` 用单个 `Row` 包裹了「删除」「跳过」「取消」三个按钮，极窄屏/大字体下无法拆行。

### [低] 4. `ProfileStore` 初始化对异常空列表未写回修正

- **位置**：`app/src/main/java/love/panyi/forever/data/ProfileStore.kt`（L20–L28）
- **细节**：当前判断条件为 `if (storedList == null || storedActive != a)`。若异常情况下 prefs 中存了 `list = "[]"` 且 `active = "default"`，`resolveProfiles` 会补出默认成员，但 `init` 不会把修正后的 `list` 写回磁盘。
- **建议修复**：改为 `if (storedList == null || storedList != profilesToJson(l) || storedActive != a)`。

---

## 3. 轻微优化与测试补充建议

- **浅色模式「已跳过」底色区分度**：`DoneBlock`（`ScheduleScreen.kt` L932）已跳过用 `surfaceContainer`（`#EEF1F8`），已完成用 `surfaceContainerHigh`（`#E9EDF5`），浅色下底色差值较微弱（深色模式较明显）。若真机视觉感觉接近，可考虑改为 `surfaceContainerLow`（`#F2F4FB`）。
- **单测补充**：`ScheduleViewModelTest.kt` 可补充 `saveProfile`（新增后自动切换、重名拦截）、`deleteProfile`（剩 1 人拦截、删非当前成员）及 `skip` / `unskip` 的行为测试。
