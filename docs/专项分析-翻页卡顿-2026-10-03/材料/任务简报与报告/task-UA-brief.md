# 升级批次 A 简报 — 第三轮需求快修批（条 2/3/4/8 + 条 1 准备）
**分支 `upgrade/batch-a`（自 main 开出）；基线 293 tests / 36 suites / 0 fail。**
权威需求：`docs/REQUIREMENTS.md §10`（含 §10.2 三轮确认表——**逐字按确认结果做**）；对照图 `docs/测试/图像/`。

## 各条任务（独立 commit）

### 条 2 今日列头注释（严格按 9-24 目标图）
- 现状：今日（周二）**整列高亮**——列头底加深 + 列头下方全部空闲块同加深，没课时整列灰条盖格。
- 改：**仅列头**「周几」文字 + 「M/d」日期变主题色（`primary` token）+ **日期下方短横线**（约 2-4dp 宽居中/与文字同宽，`primary`）；**列身今日高亮全部取消**（空闲块/格子底恢复与普通列一致）。
- **当前时间红线保留不动**（用户明示叠加保留）。今日的其他既有语义（todayText 判断、bgCell 相关测试）逐条核对：只删"列身高亮"，不删"今日可识别"。
- 落点预计 `WeekGrid.kt` 列头 sticky 区与今日底色逻辑；**不改列头结构/行高/7 列布局**。
- 测试：`WeekGridStructureTest`/`WeekGridTest`/`WeekGridTest` 今日相关钉同步改（列头蓝字+横线断言、列身=普通底断言）；突变（横线去掉→红、列身高亮回植→红）。

### 条 3 翻周切换延迟卡顿
- 现象：手势顺滑，但右上「第 x 周」标签切换延迟+卡顿，**后端卡顿期间手势被锁**，必须等卡完才能再滑。
- 定位方向：`weekOffset` 变更 → 「第 x 周」标签更新与周数据计算/重组是否同步串行；翻周路径是否在主线程做重活。
- 要求：① **周数标签即时更新**（松手/过半判定瞬间就变，不等数据）；② **周数据计算/加载异步或预取相邻周**，翻周完成不阻塞下一次滑动手势；③ 手势锁只允许存在于必要临界（若能完全无锁更好——以实测为准）。
- **不改档 A 结构**（整页跟手、阈值、spring 参数、轴向仲裁字节不动——只动数据供给与标签时序）。
- 测试：补"标签随 offset 立即可见/数据未就绪不锁输入"的行为断言（Robolectric 能模拟的层面）；既有手势测试（`SchedulePageGestureTest`/`WeekPagerTest`）全保绿。

### 条 4 退出登录 / 切换账号
- 设置页加「退出登录」入口（预计账号/关于分区；红色/warning 语义文字按钮，位置与样式贴 §3.5 分组节奏）→ 点击弹确认（AlertDialog 问句式，与「重置全部课程色」同构）→ 确认后：清 token/session/本地账号态 → **回登录门**。
- **最高红线：门五语义逐字保持**（`initialOverlayFor`/`dismissGate`/`loginGateShowing`/守卫/接线）——退出必须**走既有门机制**（退出后 `initialOverlayFor(session)` 正确给出登录门），不新造绕行、不改门块字节；改动前后门块 grep 对比入报告。
- 切换账号 = 退出后再注册/登录另一账号（无多账号切换器——§10.2 已记为假设）。
- 测试：退出→门在场断言、token 清空断言、再登录成功链既有测试保绿；突变。

### 条 8 外观仅留深色模式
- 删设置页外观卡**主题色自配置区**（8 色块+选中态+选中 LIGHT 震动+相关源码钉）；深色模式**三选（跟随系统/浅/深）原样保留**。
- 清核：仅服务主题色选中的测试钉删（`SettingsPageTest` 色块行钉等）；**`asTextOn` 闸门消费点保留**（TabBar/邀请码等仍消费 primary——条 9 才改配色，本条不碰颜色值）。
- 震动：删色块选中 LIGHT 的同时同步 `HapticAuditTest`/`SettingsPageTest` 对应钉（**§2.5 新增行随功能删除而撤**，报告注明）。

### 条 1 启动卡顿（本批只做准备，不盲改）
- `StartupTrace` 打点已就位（R2）。本批：**审计打点覆盖完整性**（容器构造/首帧/TTFD/bootstrap 三段之外有无缺口）+ 确认复测命令可用（`adb logcat -s StartupTrace`、`am start -W`）→ 报告写清"读数待用户插线回填，回填后再定向优化"。
- **未经真机读数不做猜测性优化**；若代码审计发现明确的首帧阻塞残留（如仍有主线程 IO/网络），可修并注明依据。

## 硬约束（违者返工）
1. 门五语义零动（条 4 例外配合=只调用不修改）；档 A 手势结构零动（条 3 只动数据供给/标签时序）。
2. 范围：`WeekGrid.kt`/`SchedulePageImpl.kt`/`MainScreen.kt`（顶栏周标签）/`SettingsPageImpl.kt`/`AppState.kt`（仅退出调用）/`AuthRepository.kt`/`MainActivity.kt`（仅条1 打点）+ 相关测试。**不碰**：server/、EditPage、PairingOverlay、LoginOverlay 表单、Motion 参数、8 色课块底表。
3. 全量 **≥293/0 + assembleDebug + pristine**；先提交再突变；各条独立 commit；不 push、不碰 main、不派子代理。
4. 构建 `--max-workers=2` + `unset GRADLE_USER_HOME`；宿主内存紧先 `./gradlew --stop`。
5. **中性工程措辞**（本项目既定纪律）。

## 交付
报告：`.superpowers/sdd/2026-09-29-01-upgrade-wave/task-UA-report.md`（逐条改动前后、commit、突变、门块对比、条1 审计结论）。
最终回复 ≤15 行：Status、各条 commit 短 SHA、测试摘要、顾虑、报告路径。
