# 任务 UA 报告 — 升级批次 A（条 2/3/4/8 + 条 1 审计）

- **Status**: 实现完成，待评审。分支 `upgrade/batch-a`（自 `059b4da` 开出），**4 个独立 commit、未 push、main/stash 未动、未派子代理**。
- **提交**：
  | 条 | commit | 测试基线（该 commit 实测） |
  |---|---|---|
  | 条 2 今日列头 | `56f79c2` | 293 tests / 36 suites / 0 fail |
  | 条 3 翻周不卡 | `829bc4e` | 298 / 36 / 0（+5） |
  | 条 4 退出登录 | `8f2cf27` | 302 / 36 / 0（+4） |
  | 条 8 外观精简 | `fcd18e5` | 300 / 36 / 0（−2，撤色块两测） |
  | 条 1 打点审计 | 无代码改动 | — |
- 开工基线实测：**293 tests / 36 suites / 0 fail / 0 skipped**（`059b4da`，`--rerun-tasks`）。
- 最终全量回归见 §6（`--rerun-tasks` + `assembleDebug` + pristine）。

## 一、逐条改动（前 → 后）

### 条 2 今日列头注释（严格 9-24 目标图 + 红线保留）
**改前**：今日整列高亮——列头底加深（`bgCell`）+ 列头下方 11 行空闲块同加深（`matchParentSize` 条带铺过行间 gap），没课时整列灰条。
**改后**（落点 `WeekGrid.kt` 列头 sticky 区 + 列身底色逻辑）：
- 今日列头「周几」「M/d」→ `MaterialTheme.colorScheme.primary.asTextOn(bgPage, textSecondary)`（§2.1.1 亮度闸门，失守降级 `textSecondary`），Semibold 保留；
- 日期下 **短横线**：`TodayUnderlineThickness = 2.dp`，长度与「M/d」文字同宽（日期+横线同组 `Modifier.width(IntrinsicSize.Min)`，`fillMaxWidth` 即同宽），同色，挂 `TodayUnderlineTag`；
- **列身今日高亮全删**：`if (isToday) { Box(matchParentSize…bgCell…TodayColumnTag) }` 整段移除；**列头今日 `bgCell` 底同删**（列头底全列统一 `bgPage`，目标图核对：列头背景与普通列一致）；
- **保留**：`val isToday = d == today` 判断、Semibold、`NowLineTag` 当前时间红线（60s tick、`tokens.nowLine`、仅今日节内）、空格底 `else -> tokens.bgCell`、7 列结构/行高/sticky 一字未动。
**测试同步**：`WeekGridTest` 两钉重写（① 列头文字色=primary 闸门值 + 日期/非今日四色断言 + 短横线几何（恰 1 条、2dp、与文字同宽、居中、在日期下方）+ 源码钉；② 逐 11 行扫描「今日标记恰 1 处且不超高列头」+ 列身 `matchParentSize`/`.background(tokens.bgCell)`/`if (isToday) {` 三处删除钉）；原「条带覆盖列头与全部11行且行间连续」整测随功能撤；`WeekGridStructureTest` 对比度钉底色 `bgCell`→`bgPage`（两主题 ≥4.5 + 图形级 ≥3）。

### 条 3 翻周标签即时 + 数据异步（档 A 结构零动）
**改前**：`weekOffset += dir` 在 `Motion.PageSettle` 归位动画**结束后**才执行 → 「第 x 周」标签滞后整段 spring（数百 ms），且动画结束帧同时做三页重组（新邻页从零组合），该帧掉帧即用户感知的「后端卡顿」，期间下一次滑动被拖住。
**改后**（落点 `SchedulePageImpl.kt`，只动数据供给与标签时序）：
- **松手判定当帧提交**：`pageRelease` 判出方向后立即 `weekOffset += dir`（周数据 + 顶栏标签**同一份状态** → 标签即时可见，不存在滞后副本）；
- **提交时位移补偿**：新增纯函数 `dampedOffsetForTarget(target, W, canEarlier, canLater)` = `dampedOffset` 的精确反函数，令 `target = shown + dir×页宽`（三页周集合整体平移一格）→ **提交当帧屏上像素逐点等价**；自由区恒等、越页段用 `resist` 反解 `x = L·y/(L−y)`、受阻方向同式（值域内必有解）；
- **归位动画只回 0**：`animate(settled, 0f, velocityPxPerS, Motion.PageSettle)` —— 三页重组全部落在松手当帧，归位期间组合树稳定 → **动画结束零重组、翻周完成不阻塞下一次滑动**；
- **手势无锁**：`awaitEachGesture` 监听循环一字未改（无任何「归位中拒收输入」的闸），新手势仍按既有 `settleJob?.cancel()` 接管。
- **档 A 结构核对**（§硬约束 1）：`axisDecision`/`pageRelease`/`PageCommitWidthFraction=0.25f`/`PageCommitVelocityDpPerS=800f`/`PageDirectionHysteresisDp=10f`/`AxialLockThresholdDp=2f`/`PageEdgeResistanceFraction=0.2f`/`VelocityWindowMillis=100L`/`dampedOffset` 本体/**Motion.kt（M6 400f·0.8f、M9 400f·1.0f）** 全部与基线逐字同（`git diff 059b4da..HEAD -- Motion.kt` = 0 行；常量行号仅因新增函数整体位移 +42）。
**测试**：`WeekPagerTest` +3（补偿反函数往返：自由区/越页阻尼段/受阻方向 + 退化输入不产 NaN）；`SchedulePageGestureTest` +2（① 源码钉：提交在 `release()` 当帧、`settle` 段内无 `weekOffset`、归位目标=0 且不再是 `-dir×页宽`、手势段无 `settleJob?.isActive` 闸；② 行为钉：连续两次越阈翻周→第 4 周 + 三层不破 + 新晚一页补位）；既有手势 7 例全保绿。

### 条 4 退出登录 / 切换账号（门语义零动）
**改前**：设置页无退出入口；`expireSession()` 仅鉴权失败路径可达。
**改后**：
- `AuthRepository.logout() = expireSession()`——本地清退唯一路径复用（`store.clear()` + `_session.value = LOGGED_OUT`），**纯本地不发网络**；`expireSession` KDoc 改为「P22 + 条 4 共用」，实现一字未改；
- `SettingsPageImpl` 新增「账号」分区（插在纪念日与关于之间，`// 5.5` 段落注释沿用既有 x.5 编号习惯）：`TextButton("退出登录", color = tokens.warning)` + `heightIn(min=48.dp)` + `enabled = onLogout != null` → 点击弹**问句式** `AlertDialog("退出登录？")` / 确认「退出」/「取消」，与「重置全部课程色？」同构；**确认才 `scope.launch { logout() }`**；
- 接线：`SettingsPageImpl.onLogout` ← `MainScreen.onLogout` ← `MainActivity: onLogout = { AppContainer.authRepo.logout() }`；
- **回门走既有机制**：`logout → LOGGED_OUT → MainActivity 既有 LaunchedEffect(session) 的 state.open(Overlay.Login)`；`initialOverlayFor`/`dismissGate`/`loginGateShowing`/门守卫全部未改；
- 切换账号 = 退出后重新注册/登录（§10.2 已记假设，无多账号切换器）。
**测试**：`AuthRepositoryTest` +2（退出后 access/refresh 双清 + `store.cleared` + `LOGGED_OUT` + 调用次数不变（零网络）+ `initialOverlayFor(LOGGED_OUT) == Overlay.Login`；源码钉：logout 只委托 `expireSession()`、无 `Overlay`/`dismissGate`/`api.`/`http`）；`SettingsPageTest` +2（问句标题在场、打开/取消不执行退出、确认恰一次、**无新增震动点**、warning 色/48dp/禁用字面；链路三段源码钉：设置页只调回调 → 宿主接 `authRepo.logout` → 既有 `LOGGED_OUT → open(Overlay.Login)` 与 `LOGGED_IN → dismissGate` 在场）。

### 条 8 外观仅留深色模式
**改前**：外观卡 = 深色三选 + 主题色 A/B 两行 8 色块（48dp 命中 / 26dp 视圆 / 选中描边 / 选中 LIGHT 震动）。
**改后**（落点 `SettingsPageImpl.kt`）：
- 删：两处 `SwatchRow(...)` 调用、`SwatchRow` 组合函数整体、`SettingsSwatchHitTag`/`SettingsSwatchColorTag` 常量、页内 `colorA`/`colorB` 即时预览态、随之失效的 8 个 import（background/border/clickable/horizontalScroll/layout.Box/layout.size/CircleShape/testTag）；
- **留**：深色三选（跟随系统/浅色/深色 + `DARK_SYSTEM` 默认 + `FilterChip` + 写入缝 `prefs_dark_mode`）原样；`themeColorA/B` 参数与宿主接线面保留（颜色值与根主题消费链不碰，条 9 才改配色）；`asTextOn` 邀请码大码消费点保留；`colorHex`/`SettingsKeys.THEME_COLOR_*` 键保留。
**测试同步**：`SettingsPageTest` 撤「色块 48dp 命中」「色块点选写入缝」两测与 `swatchHit` 助手、两枚 import；震动计数钉 3→2、LIGHT 钉 2→1（`delete confirmation`/`invite copy`/`switch toggle` 三处）；间距测删「T-11① 首色块 Space.S 起始留白」钉；`HapticAuditTest` 设置页行 LIGHT 2→1 并加「色块调用点须已删除」反钉（**§2.5 新增行随功能删除而撤**）。深色三选、删除确认 WARNING、AlertDialog 字面三钉原样。

### 条 1 启动卡顿（只审计，不盲改）→ 见 §5

## 二、突变记录（每条先提交再突变，跑完 `git checkout --` 还原复跑绿）

| # | 突变 | 被测 | 结果 |
|---|---|---|---|
| M1 | 条 2：列身今日 `bgCell` 条带回植 | WeekGridTest | `今日标记只在列头不进列身 - 逐11行扫描 - 条2 FAILED`（1 failed） |
| M2 | 条 2：日期下短横线移除 | WeekGridTest | `今日列头主题色文字加日期下短横线 - 列头底与普通列同 - 条2 FAILED`（1 failed） |
| M3 | 条 3：`weekOffset += dir` 挪回归位动画结束 | SchedulePageGestureTest | `flip commits at release … FAILED` |
| M4 | 条 3：`dampedOffsetForTarget` 退化为恒等（不做阻尼反解） | WeekPagerTest | `compensation` ×3 全 `FAILED` |
| M5 | 条 4：`logout()` 不清 token（只置 LOGGED_OUT） | AuthRepositoryTest | `logout source …` + `logout clears both tokens …`（后者 `expected:<null> but was:<A>`） |
| M6 | 条 4：点入口即退出（绕过确认框） | SettingsPageTest | `logout entry … FAILED`（`打开确认框不得先执行退出 expected:<0> but was:<1>`） |
| M7 | 条 4：删既有 `LOGGED_OUT → open(Overlay.Login)` 门行 | SettingsPageTest | `logout wiring … FAILED`（既有 session 门钉） |
| M8a | 条 8：深色三选删「深色」一项 | SettingsPageTest | `dark three way entry … FAILED` |
| M8b | 条 8：主题色区（SwatchRow+两行调用+tag）回植 | HapticAuditTest + SettingsPageTest | `settings rows …`、`invite copy …`、`switch toggle …`、`delete confirmation …` 共 4 个 FAILED |

**9/9 全被杀**（无存活突变）；每轮还原后全量复跑绿（见 §6）。

## 三、门块对比（条 4 最高红线，改动前后 grep 对比）

命令：`git show 059b4da:<file> | grep -nE 'initialOverlayFor|dismissGate|loginGateShowing|SessionState.LOGGED_OUT|Overlay.Login'` vs 工作树同 grep。

| 文件 | 基线 `059b4da` | 现在 `fcd18e5` | diff 行数 |
|---|---|---|---|
| `ui/AppState.kt` | 36/38/39/53/69/77/84/91/96/97 行（initialOverlayFor、loginGateShowing、go/open/close 三守卫、dismissGate） | **逐行同、行号同** | **0** |
| `ui/LoginOverlay.kt`（表单） | — | — | **0** |
| `MainActivity.kt` | 40 import / 123 `initialOverlayFor(…)` / 189 `LOGGED_OUT → open(Overlay.Login)` / 191 `dismissGate()` | **四行逐字同、行号同**（仅 +2 行 `onLogout` 接线，见 §5 顾虑 1） | 仅 +2 |
| `design/Motion.kt`（M6/M9） | 400f·0.8f / 400f·1.0f | 同 | **0** |

结论：门五语义（`initialOverlayFor`/`dismissGate`/`loginGateShowing`/三守卫/接线）**零字节改动**；退出只「调用」不「修改」。

## 四、范围与硬约束自查

- `git diff --stat 059b4da..HEAD` = **13 files, +578/−294**，全在简报范围：`WeekGrid.kt`、`SchedulePageImpl.kt`、`MainScreen.kt`、`SettingsPageImpl.kt`、`AuthRepository.kt`、`MainActivity.kt`（+2 行，见顾虑 1）+ 相关测试（WeekGridTest/WeekGridStructureTest/WeekPagerTest/SchedulePageGestureTest/AuthRepositoryTest/SettingsPageTest/HapticAuditTest）。
- **未碰**：`server/`、EditPage、PairingOverlay、LoginOverlay 表单、`AppState.kt`（0 行）、Motion 参数、8 色课块底表（`Theme.kt` diff = 0 行）、Periods、widget。
- 构建全程 `--max-workers=2` + `unset GRADLE_USER_HOME`；宿主内存紧时先 `./gradlew --stop`（过程中出现一次测试 JVM `malloc failed` OOM，`--stop` 后复跑即绿，崩溃产生的 `hs_err/replay_*.log` 已删、未入库）。
- 各条独立 commit、先提交再突变、未 push、未碰 main、未派子代理；工作树最终 pristine。

## 五、条 1 打点审计结论（本条零代码改动）

**覆盖完整性（三段 + TTFD 均已就位，tag 统一 `StartupTrace`）**
1. **容器构造**：`App.kt:66` `AppContainer init Xms`（相对 `App.onCreate` 起点，主线程同步段：`EncryptedTokenStore` 构造、`createHttpClient`、`Room.databaseBuilder` 等）；
2. **首帧**：`MainActivity:179` `first composition +Xms`（相对 `onCreate` 起点）+ **`MainActivity:180` `reportFullyDrawn()`** → 系统 TTFD，`am start -W` 可读；
3. **bootstrap**：`MainActivity:186` `bootstrap Xms`（含 D4 已挪到 `Dispatchers.IO` 的安全存储首触 + 静默续期）。

**审计出的口径缺口（记录，不改）**
- 打点①挂在 `Application.onCreate` 自身起点，②③挂在 `Activity.onCreate` 起点 → **两段时间轴不一致，logcat 三段不可直接相加**；进程 fork→`Application.onCreate` 段无独立打点。读数口径建议：以 `am start -W` 的 `TotalTime` 为总时长，三段作分段定位，差值即框架/进程段。
- 代码层首帧阻塞扫描：主源码**无 `runBlocking`/`Thread.sleep`**；`EncryptedTokenStore.prefs` 为 `by lazy`（构造零 Keystore 触碰，首触已在 bootstrap 的 IO 协程）；Room 建库 lazy、查询走 Room 执行器；Ktor 请求 suspend 不占主线程；唯一主线程本地 IO = `AppContainer.settingsPrefs` 首次 `getSharedPreferences` 读盘（小文件，落在 ①→② 窗口内）——**属读数量级问题，未拿到读数前不动**。
- 结论：**无明确的首帧阻塞残留可修 → 本条零改动**；读数待用户插线回填后再定向优化。

**复测命令（可用性已核：tag 常量 `StartupTrace` 在 `App.kt:24`/`MainActivity`，debug 包名 `com.schedulesync.app.debug`）**
```
adb logcat -s StartupTrace
adb shell am start -W -S com.schedulesync.app.debug/com.schedulesync.app.MainActivity
```
回填项：`AppContainer init` / `first composition` / `bootstrap` / `TotalTime`（+`FullyDrawnTime`）四个数。

## 六、全量回归（最终）

- 命令：`cd /d/code/schedule-sync/android && unset GRADLE_USER_HOME && ./gradlew :app:testDebugUnitTest :app:assembleDebug --rerun-tasks --console=plain --max-workers=2`
- 结果：**见下方「终值」行**（同轮附 XML 聚合 `suites/tests/failures/errors/skipped` 与 APK 在盘时间）。
- pristine：`git status --short` 空、`git stash list` 空。

**终值**：**36 suites / 300 tests / 0 fail / 0 errors / 0 skipped**，`BUILD SUCCESSFUL in 2m 6s`；APK `app/build/outputs/apk/debug/app-debug.apk` 15,636,314 B（14:02 在盘）；`git status --short` 空（`.superpowers/` 本就不入库，既有任务报告同口径）。

## 七、顾虑 / 评审要点

1. **MainActivity +2 行（范围外的必要接线）**：简报范围标「`MainActivity.kt`（仅条 1 打点）」，但条 4 的 `authRepo` 与既有 session 门只在宿主可达，`onLogout = { AppContainer.authRepo.logout() }` 无其它落点；门块四行逐字未动（§3）。请裁定是否接受。
2. **条 3 取「松手即提交 + 位移补偿」而非字面「异步」**：主线程无法把 Compose 重组移出帧，唯一可行解是把重组从「归位结束帧」前移到「松手当帧」——动画结束零重组、下一次滑动不再等重组，等价于达成简报 ②③ 的验收口径；像素等价由反函数往返钉保证（M4 证明该钉有效）。代价：`release()` 提交分支改写（阈值/spring/轴向字节未动，§1 有逐条比对）。
3. **条 3 的「标签即时」在 Robolectric 下无法在归位动画中途取帧**（`mainClock.autoAdvance=false` 与 `performTouchInput` 交互不稳定）→ 以「提交在 `release()` 当帧 + 标签与三页同源 `displayMonday`」源码钉 + 「连续两次翻周不被阻塞」行为钉替代；真机复测：慢拖过 25% 松手瞬间看「第 x 周」是否即变、松手后立刻二次滑动是否被吞。
4. **条 4 未新增震动点**（§2.5 震动表本轮未授权）→ 退出登录无 haptic（重置有 WARNING）。若评审要求「完全同构含 WARNING 震动」，需同步改 `HapticAuditTest`/`SettingsPageTest` 的计数钉（2→3 / 1→2）。
5. **条 4 只清 token/session**：本地课程库与配对态不清（离线可见、spec 5.1）；重登后走既有 `LOGGED_IN` 分支 `coordinator.onAppOpen() + reloadMe()` 刷新配对态。若「本地账号态」应含清库，属数据清除决策，未擅动。
6. **条 8 保留 `themeColorA/B` 参数链**（仅删 UI 与页内预览态）：颜色值与根主题消费链不碰（条 9 才改配色），且删链需动 `MainScreen`/`MainActivity` 超出本条标注范围。
7. **条 2 短横线取形**：简报「约 2-4dp 宽 / 与文字同宽」两选项并存 → 取**厚度 2dp + 长度与「M/d」文字同宽**（对照目标图：细横线、长度贴日期文字）。
8. **真机手感项归用户复测**（实现者无真机）：条 2 列头注释观感、条 3 翻周顺滑度与标签即时性、条 4 退出回门与重登链、条 8 外观卡精简后布局。
