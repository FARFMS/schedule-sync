# Plan 2 android-core 收档（closeout）— 2026-09-24

计划：`docs/superpowers/plans/2026-09-23-01-android-core.md`（11 任务）
分支：`android-core`（62dc0ad → 5a04191，20+ 提交）；终审 = With fixes → 修复波 `5a04191` → scoped 复审 6/6 ADDRESSED 无新破坏。
最终状态：**16 suites / 70 tests / 0 fail**、assembleDebug ✓、APK ≈15.27MB（<20MB 预算）。
（原 SDD 工作区 `.superpowers/sdd/2026-09-23-01-android-core/` 已按流程删除，本文件=其持久摘要。）

## Rulings I made（P1-P44，序；代价=若错的返工面）

### 预裁 P1-P10（执行前计划自审）
- **P1**：apiCall=URL 由 `base.trimEnd('/')+"/api/"+path` 拼接、createHttpClient 只装插件；Api 三参带默认 `base=""`/`EmptyToken`；Bearer 测试改三参 — Cost: 评审兜底。
- **P2**：教学周断言以 `assertEquals(4, …2026-09-23…)`（08-31 起算第 4 周）为准 — Cost: 一行断言值。
- **P3**：TokenStore 补 `currentRefresh()`；doRefresh 一行取值；get2 测试改走 `AuthApi.me()`（断言 pairId/状态）— Cost: 测试辅助层。
- **P4**：tempEntity `colorIndex=r.colorIndex ?: 0` 本地预览、**不引 ColorPicker**（消 T6→T7 反向依赖）— Cost: 首建课本地色短暂 0 号，同步回写。
- **P5**：transitionSpec 链式（弃乘法算子）；Motion 补 TabsSlide/SheetSpringOffset；haptics=LocalView+hapticSinkDefaulted — Cost: 动效参数微调。
- **P6**：T9 四项收敛（Overlay FQN / 局部 var acc / 双 pointerInput / 红线 offset+60s tick / weekNumberOn 加 termStartMonday 参 / 横滑跟手+TabsSlide 回弹）— Cost: UI 手感细节。
- **P7**：FreeText 断言改静态集合+summary+禁词扫；segmentStatus 唯一签名（旧带 today 签名作废）— Cost: 测试一行重写。
- **P8**：bootstrap 走 LaunchedEffect(Unit)；darkPref 首帧读（重启生效+toast）；termStartMonday 缺省=mondayOf(today) — Cost: 启动流一处改写。
- **P9**：UI 结构级规格段=逻辑必须落指定可测类、UI 体只绑定 — Cost: UI 风格差，评审按规格核。
- **P10**：测试计数一律以 XML 汇总实数为准 — Cost: 无。

### 执行期 P11-P44
- **P11**：compileSdk=36（activity-compose 1.11.0 硬要求）、targetSdk 仍 35 — 若错：36-only API 误用风险（评审可抓）。
- **P12**：`android.builtInKotlin=false`+`newDsl=false` 保 Kotlin 2.1.21 外插件；AGP10 移除时重估 — 若错：升 AGP10 集中返工（有记录）。
- **P13**：sdk.dir 落 gitignored `local.properties` — 若错：无（等价）。
- **P14**：`exported=true` 正确（LAUNCHER 硬事实），矛盾系我约束块转义笔误 — 若错：无。
- **P15**：SmokeTest 占位断言换真接线断言（BuildConfig 字面对照）；「先红」尽力不追溯 — 若错：无下行，测试更强。
- **P16**：Spring 幻觉收敛 `DampingRatioNoBouncy`(=1.0f) 接受 — 若错：手感偏软，消费点一行调参。
- **P17**：rememberHaptics 延后到首个消费者 — 若错：引用时一次补条。
- **P18**：ScreenPush=`FiniteAnimationSpec<IntOffset>`（Float 系 Interfaces 笔误），计划已回写 — 若错：消费点一行改型。
- **P19**：Api 构造**必须显式传 base+tokens**（单参默认仅限 MockEngine 测试）为下游硬规则 — 若错：相对 URL 真机崩，记录可追。
- **P20**：DAO 保 suspend、测试包 runBlocking（生产形态优先）— 若错：评审报 finding 凭此裁答复。
- **P21**：TokenStore 继承 TokenProvider（IS-A 统一）— 若错：接口双形态混淆可再报。
- **P22**：离线不崩+**仅鉴权确认失败清 token**（传输异常→保底 LOGGED_IN 保 token；AuthExpired/code∈{bad_refresh,unauthorized} 才 clear）— 若错：误登出或误保 token，真机断网可验。
- **P23**：T6 外部双提交**不 reset**（已推 GitHub，改写需 force-push 破坏类副作用）；合并时 squash 归一 — 若错：历史嫌臃肿可 squash（有记录）。
- **P24**：Global Constraint **prose 权威**——SyncEngine catch 链尾补 `Cancellation/AuthExpired 透传 + catch(_:Exception)→OFFLINE`（replay 同兜底→break 留队）+200-HTML 用例 — 若错：吞真 bug，200-HTML 用例可兜。
- **P25**：rememberHaptics 维持延后（简报未引用）——Task 9/10/11 dispatch 各带一行条件补条 — 若错：Task 11 引用时一次补条。
- **P26**：CourseDetail 关闭**垂直下滑镜像入场**（我 fence 只判 targetState 致关闭横出）——条件改 `targetState||initialState is CourseDetail` — 若错：动画手感受终审/真机验。
- **P27**：「顶栏槽位」=计划冗余措辞，各页自管顶栏，不实现为对 — 若错：下游引用时该任务补（P25 同款）。
- **P28**：动效以 **spring 规格**为最终形态（320/300ms 字面不强制 tween）——iOS 式 spring 贴北极星 — 若错：终审坚持字面则一处 tween 替换。
- **P29**：重点当前页签**不震动**=iOS 选择反馈语义（反馈=选择真变化）— 若错：真机你觉得该震，一行改。
- **P30**：overlay 不盖页签栏→Task 11 收口（go() 时 close）；Task 9/10 记 concern 不加码 — 若错：P40 已落地可验。
- **P31**：T9 两条测试期望修正接受（week4 `[3,4,1]`、week5 `[3,2,1]`，原值数学不可达）——评审独立重算确认 — 若错：断言放宽失约束（评审已验算）。
- **P32**：displayMonday 归一 `mondayOf(today)` 追认（原码非周一位移列错位）— 若错：评审独立同判，风险低。
- **P33**：拖拽累计=**像素级 accPx**、读取点取整（round total≠sum rounds）+ onDragStart 复位 — 若错：长拖亚像素漂移（密度已换算）。
- **P34**：FreePageTest 断言取 `assertTrue`（注释/Interfaces/fence/REQUIREMENTS:46 四源合流）— 若错：空闲判定反向，真机首验可见。
- **P35**：ColorResetter 邻居=**渐进已重排**语义（静态版过不了自身测试）— 若错：色重置邻接冲突，9 向量兜。
- **P36**：EditDraft 本任务不扩展（Files 未列）——下游引用扩展字段时该任务补 — 若错：Task 11 编译错一次补条（实际未触发）。
- **P37**：Detail 保持占位（Step 3 无规格胜 Files 括注）；note 显示核验挂终审（C-D 已了结）— 若错：详情增强留 Plan 3。
- **P38**：EditPage 第 6 参 `haptic` 带默认值=接受（括注胜字面 5 参）— 若错：默认值兜住编译。
- **P39**：追认 `SyncEngine : SyncOps` 超类型（fence 编译前提、Files 外 3 行）— 若错：终审双面对质（已过）。
- **P40**：追认 P30 最小修**豁免 Login 页签关闭**（护登录门；副作用双 LIGHT 记 deferred）— 若错：登录门可绕=安全洞，真机手测⑦可验。
- **P41**：SyncCoordinator runCatching 吞取消**必修**（Cancellation 透传先行，对齐 P24）— 若错：catch 结构微调，行为差异极小。
- **P42**：（采纳终审异议升格 C-H）学期起始入口=计划 prose 已决策的**实现缺口**非产品裁量 → 合并前必修（已随修复波）— 若错：多一行设置项，无害。
- **P43**：（采纳升格 today）RF#7 跨零点 binding → today 进 60s tick（已随波）— 若错：tick 多一次重算，成本≈0。
- **P44**：（采纳升格主题色 B）spec 设计要素+Task10 立即预览承诺 → pairColorB 根消费（已随波）— 若错：多一个带默认值参数。

## 终审 Deferred triage（摘要）
- **已随修复波闭环**：T6 HttpTimeout/锁项中的超时部分、T11 today 跨零点、C-H 学期入口、C-G 主题色 B。
- **后续计划覆盖**：P12 AGP10 迁移时重估内建 Kotlin；`@Transaction`+CREATE 幂等键、`?term=` 过滤、exportSchema/迁移基线、assembleRelease+R8、DEFAULT_BASE_URL 切 HTTPS、UI/手势 instrumentation 测试（当前 70 条全 JVM/Robolectric）。
- **可留 38 条**（终审裁不阻合并，按任务分组存档于原台账——要点）：gradle.properties sdk.dir 死行注释、ADR-0001 补 P11-P13、Haptics CONFIRM/REJECT API30+ 回退、ApiContractTest Json/死参、Http KDoc、四项测试缺口（patch/?term=/401/非JSON）、RED 仅报告引文、AuthRepository scope 形参未用、TokenStore KDoc 重复、doRefresh 副作用外溢、expireSession 双调、updateLocal 不清 DELETE、多步写非事务、failSecond 死变量、repoSourceVector 仓库布局依赖、vectors[6] 下标、toNeighbor 无直测、组合期写字段、重点页签无震动(P29)、report:62 措辞、拖放双震动(手测②)、今天列头变色、手势仲裁(手测①)、红线 clip、WARNING haptic 挂按钮步、claim 零反馈、LoginOverlay 默认参、WeekCN coerce、Instant.parse 兜底、today 进程级陈旧已修但 remember 键形态留观、Placeholder 7 占位死代码、authApi.me 无 401 重试(并入 P42 链路后风险已降)、datastore-preferences 死依赖、Entities.kt:31 注释、SyncDatabase exportSchema、release 未验、term 过滤缺、KDoc 重复项。

## 真机手测清单（8 项，合并/部署后执行）
1. **拖拽手势仲裁**：长按拖拽中水平漂移 >120px 松手**不应**误切周；仅横滑松手才切周+LIGHT。
2. **拖放双震动**：MEDIUM(起拖)+SUCCESS(落点) 真机是否可感为「一次成功反馈」；碎震则回 deferred 裁定。
3. **今天列高亮观感**：深/浅主题下星期头 primary 高亮可读性与克制度。
4. **详情卡显示 note（spec P0）**：点色块→详情应有「备注」行（有值时）；看到「详情 N」占位字样=回退，需报。
5. **完整闭环**：注册→邀请码→第二账号 claim 配对→建课→对方「最近更新于」更新→杀进程重开无感登录。
6. **离线启动（RF#1）**：断网冷启动→不白屏，本地缓存课表+「离线数据」chip。
7. **登录门（P40 验证）**：无 token 首启登录 overlay；点页签**不应**能关掉；注册后未配对自动弹配对。
8. **主题立即预览**：改深色/主题色 A（及波后 B）→ 根主题即时变化。

## 发布前检查单（终审 Recommendations）
- 真机跑手测 8 项（优先 5/6/7/8）+「杀进程冷启动/断网冷启动」入发布检查单。
- `DEFAULT_BASE_URL` 切真实域名/HTTPS；`assembleRelease`+R8 首验；Room `exportSchema=true` 留迁移基线。
- Plan 3（widget/提醒/导入/动效）另起计划时：先读本文件 Rulings 防重蹈接缝（尤其 P42 教学周入口教训=prose 承诺必须落规格）。
