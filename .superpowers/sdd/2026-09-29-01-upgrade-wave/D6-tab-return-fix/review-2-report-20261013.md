# D6 页签保活 R1 scoped 复审报告（review-2，2026-10-13）

- 被审范围：`fix/d6-tab-keepalive`，`f5a41ac35a4726ce7389d7a9e98015363d623a4c..9676c116d69ad0f26697ae041efc8647327a5a49`（5 生产/测试文件，含 M-1 授权单点）。
- 复审者：独立 scoped 复审（非实现者、非控制器）。全程未改任何生产/测试/配置/文档（本报告除外）、未 Git 写、未 ADB、未构建 App、未派子代理。
- 方法：静态审查（以 M-1 授权、R5–R9 裁定、fix-R1 合同为基准逐条核）+ 对全部 XML/日志/SHA 的离线独立复算。复算脚本（scratch）：`C:/Users/Administrator/AppData/Local/hermes/cache/scratch/d6r2_xml_agg.py`、`d6r2_xml_detail.py`、`d6r2_names.py`、`d6r2_anchors.py`。
- 备注：复审期间分支 tip 已前移到 `9fcaaf2`（纯 docs 打包提交：review-2-brief/package/pointer/commits/stats）；被审 5 文件在 `9676c11` 与 HEAD 逐 blob 相同，结论对当前 tip 有效。工作树除既有未跟踪 `android/.kotlin/` 外干净（`git status -- android` 仅此一项；`git stash` 空）。

## 0. 两个裁定

**Spec Compliance：⚠️（基本达标；一处 Important 缺口：R7/M-1「隐藏期不得提交/震动」未完全封闭——已锁定横滑的「抬手」路径未设防，隐藏页提交+LIGHT 震动在可构造双指序列下仍可达）**

**Task quality：Needs fixes（唯一实质项＝下述 F1 的极小扩展；其余代码、测试、证据质量经复核合格）**

## 1. 树身份、范围与审阅包完整性（独立复核）

| 项 | 复核结果 |
|---|---|
| `git diff --name-only f5a41ac..9676c11` | 共 16 文件＝5 生产/测试文件 + 11 份 docs（2×.superpowers 控制器 docs + 9×docs/），与审阅范围一致 |
| 冻结 5 文件（WeekGrid/PreassembleDock/WeekCourseCache/FlipTrace/Motion）base==9676c11==HEAD | 全 SAME（另核 AppState.kt 亦三侧同值=fixer 冻结 6 口径） |
| 5 文件 blob base/head | 与 `review-2-pointer.json` 逐项相等；工作树 `git hash-object` 也相等（含新文件 MainScreenKeepaliveTest.kt `cb510117…`，base=null） |
| `git diff 9676c11..HEAD -- android` | 空（被审代码在 tip 上未被后续改动） |
| main | 仍 `3b43e95`（未动） |
| 审阅包 `review-2-package.diff` | 内容与 `git diff f5a41ac..9676c11 -- android` 逐字节相同（经 `tr -d '\r'` 归一后 diff 空）；覆盖 5 文件完整 diff。**注意**：盘上文件为 CRLF（54,615B），pointer 的 `package_bytes/sha256`（53,553B / `c937e521…`）是 LF 版口径——因 `core.autocrlf=true`（`git ls-files --eol` 显示 i/lf w/crlf），非完整性问题；直接对盘上文件 `sha256sum` 会得 `0ec16df2…`，阅读者勿误判 |
| 提交 scope | `58ad81b`＝MainScreen.kt+KeepaliveTest（标题 I-2/I-1 相符）；`8205c91`＝MotionTest+CourseDetailSheetTest（标题 N-1..N-4 相符）；`5235aed`/`97123ce`＝纯 docs；`9676c11`＝仅 SchedulePageImpl.kt 单 hunk +14（与授权逐字相符）；无越界改动、无夹带 |

## 2. 关键数字独立复算（不采信任何自述）

| 运行 | 证据目录 | 我复算的结果 |
|---|---|---|
| 全量（R1 轮） | `fix-R1-evidence/20261013T112803+0800-r1/final-full-xml/`（48 XML） | **48 suites / 403 tests / 0 failed / 0 error / 0 skipped**；SHA256SUMS 48/48 逐文件校验通过；内部 testsuite `timestamp` 12:11:37–12:11:54(+0800)（真实生成窗） |
| 全量（M-1 轮） | `…/20261013T125122+0800-r1-m1/m1-full-xml/`（48 XML） | **48 suites / 403 tests / 0 failed / 0 error / 0 skipped**；SHA256SUMS 48/48 通过；内部 ts 12:59:2x–3x |
| 两轮全量一致性 | 上述两目录 | 48 文件测试**名集合**逐一相同（含 13 项新增：Keepalive 12 + MotionTest 夹具 1）；CourseDetailSheet=20、MotionTest=14、Keepalive=12；非旧文件复用 |
| 种子 RED | `…-r1/red3-xml/` | 12 tests / **7 failed**（失败名与我复核的 I-1×2 + I-2×5 完全一致；5 项种子绿=a11y 谓词钉、scrim 运行钉、两活性对照、n5） |
| 修复 GREEN | `…-r1/green2-xml/` | 12 / 0（与 red3 同名集合） |
| M-1 探针 RED | `…-r1-m1/red-m1-xml/` | 2 tests / **1 failed**＝实验组实际 `COMMIT(monday=2026-10-05, dir=1)`（控制组绿）；XML sha256 `33758e35…8eee1ec` 与自述一致 |
| M-1 探针 GREEN | `…-r1-m1/green-m1-xml/` | 2 / 0（控制组仍 1 COMMIT、实验组 0）；sha256 `2842cae9…0755a` 一致 |
| 探针源文件 | `…-r1/m1-probe/MainScreenM1ProbeTest.kt` | sha256 `49201c8f…7221e`（与 `probe-sha256.txt` 一致）；**未提交**（`git ls-files`、`git log --all`、工作树三查均无） |
| 突变 ×7 | `…-r1/mutation-MUT1..7-xml/` | 逐条见 §3.C/§3.D；7 条目标红方向全部为真，但 **MUT-2/MUT-5 运行被测试执行器内存崩溃中途中止**（见 F3） |
| APK | `android/app/build/outputs/apk/debug/app-debug.apk`（12:15）与证据副本 | sha256 `95ebb165…ba3c7`、15,785,019B 与自述一致 |

## 3. 逐项结论（对应 brief §2 A–F）

### A. I-2 过渡期当前页命中（R6）——成立，机制分工经突变证伪

- 修法核实：`MainScreen.kt:180-236` 三层共用 `keepalivePageLayer`（:327-343）：`zIndex(if(active) 0f else -1f)`、非当前页 `focusProperties{canFocus=active}`、非当前页 Initial 全量消费（实时读 `state.page`，不重启）；free/settings 内容门控 `alpha>0f || active`（:203/:217）——覆盖 R6「当前页首帧也要可命中」。
- **新触摸归当前页**是 zIndex 承重：MUT-1（z 拉平）后 12 项中恰 2 红＝两条 “new tap reaches the schedule page”；同轮「旧控件不被触发」两类断言仍绿 → 消费块与层序两机制分工成立（不是把点击变 no-op）。
- z 上限红线：全部页层 z∈{0,-1}，DetailScrim/overlay 为更晚放置的同 z 兄弟 → 仍在最上；|MUT-6|（z 抬正 1f）恰红 z 钉 + 3 条浮层运行钉（scrim 点关、拖动两向）＝越过浮层的真实后果被抓死。
- 保活身份未破坏：无 `key(state.page)`/无搬槽；MUT-7（`key(state.page)` 包住 SchedulePageImpl）恰红 n5 身份钉（实例记录显示往返即重建）。
- 断言真实性我另做了词法复核：`zIndex(` 全文件仅 1 处、实参 `if (active) 0f else -1f` 无正字面量；`active = schedule/free/settingsActive` 各 1 次；关键锚（`SchedulePageImpl(`、`keepalivePageLayer(`、`ScheduleAlpha` 三声明、`// —— T-08`）唯一性全部成立。

### B. I-1 分通道（R5）——结论成立；未重犯 review-1 框架错误

- 稳态 a11y：修复者用框架真实谓词（反射 `SemanticsOwnerKt.isHidden` / `isImportantForAccessibility`，即控制器字节码审计同一入口）断言 alpha=0 后 hidden=true、important=false——**不是**节点存在性、**不是**测试侧点击隐藏节点，符合 R5。该用例修复前即绿（回归钉），层退场会使其判红。
- 键盘通道：2 条 RED→GREEN（「隐藏页控件不可获焦」「已聚焦控件切走后 Enter 不得激活」）+ MUT-2（删 `focusProperties` 一行）恰红这两条——通道封闭为真（MUT-2 运行口径见 F3）。
- 非零 alpha 淡出期指针：归 I-2，已由层序修法封闭。
- 淡出期 a11y 暴露「不加额外语义结构」：裁定为**成立**——按 R5「不加无必要结构」；该窗口与旧 AnimatedContent 交叉淡出同态（非本修引入），键盘与指针通道已封闭。补注：该窗口内（alpha>0）TalkBack 语义动作在理论上仍可达隐藏页（a11y 可达性只由框架透明度谓词裁决，`focusProperties` 管不到 TalkBack），但需用户在亚秒窗口内把读屏焦点导到正在退场的页上；属已描述边界。若控制器要更严口径，属新一轮 scoped 决定（本复审不要求）。

### C. M-1 授权单点（重点）

- **验收全过**：探针红→绿（控制组 1 COMMIT 保持、实验组 0 COMMIT），XML 数字、sha256 已独立复算（§2）。实现与授权逐字相符：锁定分支在 `rawPx+dx`/`consume` 之前查 `change.isConsumed` → 取消 settleJob → `animate(rawPx, 0f, velocity.velocityX(), Motion.PageSettle)` 归 0 → break；不 release/不 COMMIT/不震动（`SchedulePageImpl.kt:609-622`）。
- **红线零触**：初始认领 :556-566、`pointerInput(today, termStartMonday)` key、正常路径 :582-588 均零改；`5235aed..9676c11` name-only＝仅 SchedulePageImpl.kt；其余档 A 文件零改；无新魔数（复用 Motion.PageSettle）。
- **归位视觉对比（授权留项）**：M-1 归位与正常 M6 回弹**同参同制**——同 spec（`Motion.PageSettle=spring(400,0.8)`）、同 target 0、同初速语义（手指速度）；差异仅两点：①abort 初速不含抬手样本（抬手本就不该发生，语义更干净）；②起点可自 >25% 位移起弹（正常 M6 回弹多在 25% 以下，但正常提交归位也常自大位移起弹，属同一物理族）。**未发现代码级视觉异常/抖动差异**；真机目视仍由控制器既有真机项覆盖。
- **相邻边界通道裁定（brief 指定项）：真实存在、违反 R7 明文、评 Important**。修复者披露句「首个移动事件即锁定、无后续移动事件直接抬手」方向正确但**窄于实况**：真正的根因是**抬手/中断路径与锁定转移都没有 `isConsumed` 防线**，可下行两条可构造序列——
  - **S1（已上锁+位移过阈+切页+无 move 抬手）**：课表当前时下指并锁定、拖到 >25%（如 30%）→ 第二指切页（课表失活，宿主开始 Initial 全量消费，但此后无该指针的 move 事件）→ 第一指直接抬起：循环走 :582-588 `!change.pressed → release(velocity.velocityX())`；此时 shown≈30% > 25% → crossed → direction=±1 → **提交翻周 + `haptics.fire(LIGHT)`**（`SchedulePageImpl.kt:582-588`、`release()` :501-552）。位移判据即可提交，**不依赖速度**。
  - **S2（切页后才锁定+直接抬手）**：下指（课表当前）→ 第二指先切页 → 第一指首个 move 越 2dp：锁定转移分支（:598-604）**不查 isConsumed** → locked=true、`rawPx+=totalDx`（隐藏页被推移一截）→ 若下一事件直接抬手：同 :582-588 → `release()`；速度 >800dp/s（`pageRelease` 速度判据）则提交+LIGHT；否则 M6 回弹（不提交，但已有"隐藏页被推移后回弹"的运动副作用）。
  - 澄清：字面「手势自非当前页起手」不可达——隐藏层不在新触摸的命中路径（层序+全幅 pointerInput）；以上两条均以「down 发生在课表当前时」为前提，属同一捕获流族。条件共性：**切页与抬手之间无该指针的 move 事件**（真机取决于设备是否对静止手指持续上报 MOVE；探针 harness 下可确定构造——把既有探针实验组的 `moveTo(42%)` 一步去掉即是 S1 最小形态，预期仍红）。上述为静态推演（本复审不新增/运行测试）。
  - **为何评 Important 而非可接受边界**：结果面＝隐藏页提交翻周+震动，正是 R7/授权理由的明文禁止项；「松手可提交翻周（+LIGHT）」恰是原 review-1 M-1 语句的另一半（修复只关了"继续 move"半边）；控制器既定原则「两指/捕获流少见不能豁免」。可达性虽窄（需无 move 间隔），但按 R7 自身口径不能由复审静默降级。
- **最小修复建议（需控制器对新区域另行授权）**：① 抬手分支（:582-588）release() 前查 `change.isConsumed`，true → 走与 M-1 同款"无提交归位"（settleJob 取消 + 同参 animate 到 0 + 不 release/不提交/不震动）；② 锁定转移（:598-604 HORIZONTAL 分支）同查，被消费则不锁定、归位或继续忽略；③ 评估 `change==null` 中断路径（:578-581 `release(0f)`，同族、可达性更低）。注意三处均在现行授权「区域（约:608-612）」之外，须新授权。验收建议：探针加"已锁定+过阈+切走+直接抬手（无 move）"用例红→绿。

### D. N-1..N-5 守卫强度（R8）——四条全部真补强

- **N-1（M10 双锚）**：`sliceBetween` 要求两锚各自唯一/存在/顺序，任一失败返回 null 判红（MotionTest.kt:275-282）；夹具（:189-256）覆盖合法多行正例、单删起点锚、单删终点锚、锚重复、锚逆序；补 `slideOutVertically(TabsSlide)` 负断言。**MUT-4**（改终点锚）恰 1 红且消息＝锚唯一性断言——旧 `length<src.length` 写法在此会绿，弱化已封。
- **N-2（M2 按页消费）**：全文件 contains 改为按页 `consumesScreenFade`（先剥注释再判；:264-272），三页分别断言。**MUT-3**（settingsAlpha 换 spec、另两页保留）恰 1 红、消息指向 settingsAlpha——「其它页代偿」反例被封。
- **N-3（层序）**：旧 `scheduleAlpha` 声明锚废弃；新钉用真实调用位（三页 `active=` 挂点、`SchedulePageImpl(`、`DetailScrim(`、`label="overlay"`）+ zIndex 正数扫描。**MUT-5**（页层整体移到 scrim 后）源钉恰红 + 运行钉（scrim 点空白）连带红；**MUT-6**（z 抬正）z 钉恰红 + 3 条浮层/拖动运行钉连带红。两反例都被对应钉抓死。
- **N-5（保活身份）**：先证初始 PAGE_INSTANCE 非零、窗口未环形覆盖（<64），reset 后每步断言零新增 + 窗口不覆盖（MainScreenKeepaliveTest.kt:430-460）；**MUT-7**（key 重建）恰 1 红、消息含重建实例记录。方向覆盖＝R8 要求的"旧 if 退场与身份变化"已知方向。
- **N-4（措辞）**：MainScreen 页层区注释、MotionTest M2/M10 KDoc、CourseDetailSheetTest 层序 KDoc 均已同步；「三页常驻」「fade 过渡期点击不受影响」旧说法已撤。**遗留一处**：`MainScreen.kt:324-325` 仍写「手算位移的横滑循环不看 isConsumed（M-1：超出本宿主层范围…另行处置）」——M-1 落地后已过时（循环现已部分检查），建议随 R2 一并同步（F2）。

### E. 测试与构建证据真实性

- 全量 48/403/0/0/0 两轮均按 §2 独立复算；两项 SHA256SUMS 48/48 通过；测试名集合两轮全同且含全部 13 项新增 → **非旧文件复用、非 UP-TO-DATE 假绿**。
- 命令偏差评估（合同单发组合→分步跑）：**不影响真实性**。`final-spec-attempt1.log` 的失败为原生内存分配失败（真实现场：本机 16GB 无页面文件；`android/hs_err_pid18944` 等与本轮全部 hs_err 均"insufficient memory / errno=1455"，与披露一致）；随后强制编译（23/23 executed）+ 分步全量（testDebugUnitTest 任务真实执行 1 executed）+ assemble 均真实退出 0；固定源码诊断仅既存 3 条 `w:`。m1 轮同样成立（12:58 强编译 23/23、12:59 全量 1 executed、XML 内部 ts 12:59:2x 全新）。
- 环境处置：daemon-kills 仅 2 个自产 PID（10468/18288，杀前核对命令行），`gradlew --stop` 未用；12:52-12:54 的 ~40 份 hs_err（G1 预约失败/errno=1455）与 attempt1 memfail 时间线吻合。**披露的"通配 java 清理不能完全排除波及并行会话（12:10-12:20 窗）"为真实现场风险**：对本任务证据无影响（其证据链可独立复算），对并行会话可能有时间窗干扰——建议控制器与并行会话对时确认；此项记为流程风险而非本轮质量扣分（已如实披露）。
- 探针未提交 ✓（三查）。
- 证据瑕疵两处（见 F3/F4，皆不改变关键数字方向）。

### F. 冻结面与整体 diff

- 生产 diff 仅 MainScreen.kt + SchedulePageImpl.kt（单授权 hunk）；测试 diff 含 MotionTest/CourseDetailSheetTest/MainScreenKeepaliveTest ✓。
- `f5a41ac..9676c11` 中无任何冻结文件；冻结 5 文件（+AppState）三侧同值 ✓；`main` 未动、无 push ✓。
- 四个生产/测试提交（3b43e95、04faef8、b40195b、58ad81b、8205c91、9676c11 中本轮新增的两个半）scope 与标题相符，无越界改动藏在里面 ✓。

## 4. 发现清单

- **F1（Important，Spec 缺口）**：`SchedulePageImpl.kt:582-588`（抬手分支）与 `:598-604`（锁定转移）未设 `isConsumed` 防线 → 隐藏页 `release()` 提交+LIGHT 震动仍可达（S1/S2 序列见 §3.C）。**修复**：同授权精神扩展三处防点（需新授权区域）；验收：探针加"无 move 直接抬手"用例红→绿。
- **F2（Minor，文档同步）**：`MainScreen.kt:324-325` KDoc 仍称横滑循环不看 isConsumed、M-1"另行处置"——与 M-1 落地后的实现不符，建议随 R2 同步（对应 N-4/R9 自身标准）。
- **F3（Minor，证据记录）**：MUT-2/MUT-5 突变运行被测试执行器内存崩溃中途中止（8/12、10/20，各 1 skip；日志有 "Test process encountered an unexpected problem"），报告表述"恰 2 红"仅覆盖已完成子集；两条目标红方向正确（MUT-2＝两条键盘用例；MUT-5＝源钉+运行钉），未见反证，但"恰"字未覆盖未执行项——建议报告补一句运行口径说明。
- **F4（Minor，证据记录）**：报告称 R1 轮全量 XML "mtime 全为 12:12:00"；盘上现值为 12:15:17（inventory 记录 12:12:00.3xx、内部 ts 12:11:37-54）。内容真实性已由 SHA256SUMS 48/48 + 内部 ts + 测试名集合独立证实；差异来自事后一次拷贝重戳——陈述与盘面不一致属细节，建议以 inventory/内部 ts 为准表述。
- **F5（Minor，词法守卫）**：N-3 的 `DetailScrim(` 锚未做唯一性断言（定义 `private fun DetailScrim(` 亦命中；现 indexOf 取到的是调用位，且运行钉兜底），可选加固。
- 其余全部核过无异常：I-2 机制与红线、I-1 分通道、M-1 验收与红线、N-1..N-5、冻结面、提交 scope、探针未提交、APK sha。

## 5. 未能裁定 / 真机项（沿控制器既定计划）

1. 归位回弹与正常 M6 的**目视**对照（本复审完成参数级对比，无代码级异常；渲染观感留真机）。
2. 淡出窗口内 TalkBack 端到端可达性（机制边界已描述；真机可确认）。
3. 隐藏层持续测量的内存/帧成本与主观收益（真机基线项）。
4. S1/S2 在真实设备上的触发概率（取决于设备对静止手指的 MOVE 上报行为）——R2 可用探针在 harness 下确定性锁定。

## 6. 结论

除 M-1 抬手路径一处 Important 缺口外，本轮修复的其余全部明文要求（R5–R9、fix-R1 合同、M-1 授权验收与红线）经独立复算达标；代码质量、测试非空洞性（7 条突变均打在承重断言上）、证据可复算性与披露诚实性总体合格（F3/F4 为记录级瑕疵）。控制器如选择派 R2，建议范围＝F1 三处单点防 + 探针补一例 + F2 一行 KDoc；如选择显式重划 R7 口径以接受该边界，请在裁定中写明理由与残余风险（不建议静默通过）。
