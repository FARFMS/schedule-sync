package com.schedulesync.app.ui

import android.view.HapticFeedbackConstants
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.ui.schedule.FlipTrace
import com.schedulesync.app.ui.schedule.GridCellTag
import com.schedulesync.app.ui.settings.SettingsKeys
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * D6 页签保活 R1：过渡期当前页命中 / 隐藏页输入通道 / 保活身份的宿主级行为钉。
 *
 * 覆盖（对应 fix-R1 合同 §2 的 I-2 / I-1 / N-5）：
 * - **I-2 过渡期命中归属**：设置/空闲淡出未落定（非零 alpha、旧层仍组合）时，新触摸必须归
 *   当前页；旧页控件不得被新触摸或「按下后切走再抬手」的捕获流触发；手动时钟停在过渡中段，
 *   以「旧层仍组合」为前置证明点按确发生在 fade 窗口内；
 * - **I-1 键盘/无障碍通道**：已聚焦控件在切走后不得再被 Enter 触发（含非零 alpha 淡出中）、
 *   隐藏页控件不得取得焦点；稳态（alpha=0）隐藏层对无障碍的判定以框架真实谓词
 *   （SemanticsOwnerKt.isHidden / isImportantForAccessibility，和控制器对 1.11.0 字节码的
 *   审计同一入口）钉住——不是节点存在性，也不是对隐藏节点调用点击动作；
 * - **N-5 保活身份**：用既有 FlipTrace 记录在有限页签往返中验证周页节点零新增
 *   （隐藏节点存在只证明「仍在组合」，本钉证明「跨往返不重建」）；
 * - **层序不变量**：overlay/scrim 在所有页层之上（空闲页为当前页时仍由 scrim 拦截并关闭）。
 *
 * 注：I-2 的修法（当前页状态驱动 zIndex，全部页层 z ≤ 0，仍在 scrim/overlay 之下）由
 * MainScreen.kt 承载；本文件只描述用户可见行为与框架判定，不把未经验证的实现假设写进断言。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainScreenKeepaliveTest {
    @get:Rule
    val rule = createComposeRule()

    /** 2026-09-28 是周一；与既有手势/预组装测试同基准（今天 = 第 2 周，三层页在场）。 */
    private val monday = LocalDate.of(2026, 9, 28)
    private val termStart = monday.minusWeeks(1)

    @Before
    fun resetTrace() {
        FlipTrace.reset()
    }

    @After
    fun restoreTraceAndClock() {
        FlipTrace.reset()
        FlipTrace.enabled = true
        rule.mainClock.autoAdvance = true
    }

    /** 课程夹具（与 CourseDetailSheetTest 同构：周三、2-3 节，every 周可见）。 */
    private fun course(id: Long = 1L) = CourseEntity(
        id = id,
        name = "数据结构",
        teacher = "张老师",
        location = "教三201",
        note = null,
        dayOfWeek = 3,
        periodStart = 2,
        periodEnd = 3,
        weekKind = "every",
        weekStart = null,
        weekEnd = null,
        colorIndex = 0,
        colorLocked = false,
        term = "2026秋",
        source = "local",
        lastModified = "2026-09-28T00:00:00Z",
    )

    private fun setMain(
        state: AppState,
        courses: List<CourseEntity> = listOf(course()),
        onPrefChange: (String, String) -> Unit = { _, _ -> },
    ) {
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                MainScreen(
                    state = state,
                    courses = courses,
                    teachingWeek = 1,
                    termStartMonday = termStart,
                    today = monday,
                    onPrefChange = onPrefChange,
                )
            }
        }
        rule.waitForIdle()
    }

    // ---------- 取样与点按工具 ----------

    /** 视口内（x∈[0, root宽]）的首个格子中心——邻页在视口外，靠位置排除。 */
    private fun viewportCellCenter(tag: String): Offset {
        val rootWidth = rule.onRoot().fetchSemanticsNode().size.width
        val cells = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
        val cell = cells.firstOrNull {
            it.positionInRoot.x >= -1f && it.positionInRoot.x + it.size.width <= rootWidth + 1f
        }
        assertNotNull("视口内应有 $tag 格子（共 ${cells.size} 个）", cell)
        return Offset(cell!!.positionInRoot.x + cell.size.width / 2f, cell.positionInRoot.y + cell.size.height / 2f)
    }

    private fun centerOf(text: String): Offset {
        val n = rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        return Offset(n.positionInRoot.x + n.size.width / 2f, n.positionInRoot.y + n.size.height / 2f)
    }

    /** 在 root 坐标 [at] 处完成一次点按（down→60ms→up）。 */
    private fun tapAt(at: Offset) {
        rule.onRoot().performTouchInput {
            down(at)
            advanceEventTime(60)
            up()
        }
        rule.waitForIdle()
    }

    /** 手动时钟切到 [target] 并停在过渡中段（frame + 60ms；前置断言证明旧层仍组合）。 */
    private fun switchAndHoldMidFade(state: AppState, target: Page, fadeMs: Long = 60) {
        rule.mainClock.autoAdvance = false
        state.go(target)
        Snapshot.sendApplyNotifications()   // 测试线程写：主推全局快照应用（否则重组不发生）
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(fadeMs)
    }

    private fun settleFade() {
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    /** 过渡未落定的前置证明：设置页内容仍在组合 = settingsAlpha>0 的 fade 窗口内。 */
    private fun assertSettingsStillComposed() {
        rule.onNodeWithText("深色模式", useUnmergedTree = true).assertExists()
    }

    /** 过渡未落定的前置证明：空闲页内容仍在组合 = freeAlpha>0 的 fade 窗口内。 */
    private fun assertFreeStillComposed() {
        rule.onNodeWithText("今天空闲", substring = true, useUnmergedTree = true).assertExists()
    }

    // ---------- I-2：设置 → 课表（顶层 → 底层）过渡期 ----------

    /**
     * 设置页落定后切回课表，在淡出未落定（设置页仍在组合、非零 alpha）时，于课表空格坐标完成
     * 一次新点按：必须触发当前页（课表）动作（开建课页），而不是被旧层截断成无响应。
     * 修复前：设置层仍在上、其整页滚动根截断命中 → overlay 保持 null（红）。
     */
    @Test
    fun `i2 settings to schedule mid fade - a new tap reaches the schedule page`() {
        val state = AppState()
        setMain(state)
        val cell = viewportCellCenter("${GridCellTag}_1_1")

        state.go(Page.Settings)
        rule.waitForIdle()                       // 落定：settingsAlpha=1、课表 alpha=0（保活仍组合）

        switchAndHoldMidFade(state, Page.Schedule)
        assertSettingsStillComposed()            // 前置：确在 fade 窗口内（旧层未退场）

        tapAt(cell)
        assertTrue(
            "过渡期中点在课表空格上的新点按应触发当前页动作（开建课页），实际 overlay=${state.overlay}",
            state.overlay is Overlay.EditCourse,
        )
    }

    /**
     * 同一过渡窗口内，在旧设置页控件（深色模式「浅色」chip）坐标点按：旧页动作不得被触发。
     * 修复前：设置层在上直接命中 chip → onPrefChange 被调（红）。
     */
    @Test
    fun `i2 settings to schedule mid fade - the fading settings control never fires`() {
        val state = AppState()
        val prefs = mutableListOf<Pair<String, String>>()
        setMain(state, onPrefChange = { k, v -> prefs.add(k to v) })
        state.go(Page.Settings)
        rule.waitForIdle()
        val chip = centerOf("浅色")

        switchAndHoldMidFade(state, Page.Schedule)
        assertSettingsStillComposed()

        tapAt(chip)
        assertTrue("过渡期中旧设置页 chip 不得被新点按触发，实际=$prefs", prefs.isEmpty())
    }

    /** 活性对照：同一 chip 坐标在设置页为当前页时点按，动作必须触发（探针活着）。 */
    @Test
    fun `control - the same settings tap fires while settings is current`() {
        val state = AppState()
        val prefs = mutableListOf<Pair<String, String>>()
        setMain(state, onPrefChange = { k, v -> prefs.add(k to v) })
        state.go(Page.Settings)
        rule.waitForIdle()

        tapAt(centerOf("浅色"))
        assertEquals("设置页为当前页时 chip 点按应写 prefs（控制组）", 1, prefs.size)
        assertEquals(SettingsKeys.DARK_MODE, prefs.single().first)
        assertEquals(SettingsKeys.DARK_LIGHT, prefs.single().second)
    }

    // ---------- I-2：设置 → 空闲（上层 → 中层）过渡期 ----------

    /**
     * 设置页切到空闲页，在淡出未落定时点按旧设置页 chip 坐标：旧页动作不得触发。
     * 修复前：设置层在上直接命中 chip → onPrefChange 被调（红）。
     */
    @Test
    fun `i2 settings to free mid fade - the fading settings control never fires`() {
        val state = AppState()
        val prefs = mutableListOf<Pair<String, String>>()
        setMain(state, onPrefChange = { k, v -> prefs.add(k to v) })
        state.go(Page.Settings)
        rule.waitForIdle()
        val chip = centerOf("浅色")

        switchAndHoldMidFade(state, Page.Free)
        assertSettingsStillComposed()

        tapAt(chip)
        assertTrue("过渡期中旧设置页 chip 不得被新点按触发，实际=$prefs", prefs.isEmpty())
    }

    // ---------- I-2：空闲 → 课表（中层 → 底层）过渡期 ----------

    /**
     * 空闲页切回课表，在淡出未落定时于课表空格坐标点按：必须开建课页。
     * 修复前：空闲层仍在上、其整页滚动根截断命中 → overlay 保持 null（红）。
     */
    @Test
    fun `i2 free to schedule mid fade - a new tap reaches the schedule page`() {
        val state = AppState()
        setMain(state)
        val cell = viewportCellCenter("${GridCellTag}_1_1")

        state.go(Page.Free)
        rule.waitForIdle()

        switchAndHoldMidFade(state, Page.Schedule)
        assertFreeStillComposed()

        tapAt(cell)
        assertTrue(
            "过渡期中课表空格新点按应开建课页，实际 overlay=${state.overlay}",
            state.overlay is Overlay.EditCourse,
        )
    }

    // ---------- I-2：按下未抬手切走（捕获流）的旧页动作 ----------

    /**
     * 在设置页 chip 上按下（设置页为当前页）→ 未抬手切到课表 → 在课表页上抬手：
     * 这一下属于已失活设置页的捕获流，不得触发 chip（onPrefChange）。
     * 修复前：设置层无失活消费块 → 抬手完成点击 → prefs 被写（红）。
     */
    @Test
    fun `i2 a press started on settings and finished after switching away never fires`() {
        val state = AppState()
        val prefs = mutableListOf<Pair<String, String>>()
        setMain(state, onPrefChange = { k, v -> prefs.add(k to v) })
        state.go(Page.Settings)
        rule.waitForIdle()
        val chip = centerOf("浅色")

        rule.onRoot().performTouchInput {
            down(chip)
            advanceEventTime(30)
            state.go(Page.Schedule)   // 抬手前切走 → 设置页成为失活旧页
            advanceEventTime(60)
            up()
        }
        rule.waitForIdle()
        assertTrue("切页后完成的这一下不得落进设置页 chip，实际=$prefs", prefs.isEmpty())
    }

    // ---------- I-1：键盘通道 ----------

    /**
     * 已聚焦后切走：课表页「新建课程」按钮先取得焦点，切到设置页（含非零 alpha 淡出窗口）后
     * 按 Enter——不得再激活隐藏页动作；过渡落定后焦点也不得保留在该按钮上。
     * 修复前：焦点不随页失活释放，Enter 直接开建课页（红）。
     */
    @Test
    fun `i1 keyboard - a focused schedule control cannot activate after switching away`() {
        val state = AppState()
        setMain(state, courses = emptyList())
        val button = rule.onNodeWithText("新建课程")
        button.requestFocus()
        button.assertIsFocused()                 // 前置：确实拿到了焦点

        // 切走并停在淡出中段：非零 alpha 窗口内按 Enter
        rule.mainClock.autoAdvance = false
        state.go(Page.Settings)
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(60)
        rule.onRoot().performKeyInput { pressKey(Key.Enter) }
        assertNull(
            "淡出窗口内 Enter 不得激活已失活课表页的按钮，实际 overlay=${state.overlay}",
            state.overlay,
        )

        // 过渡落定：焦点不得保留在隐藏页按钮上
        settleFade()
        assertNull("过渡落定后 overlay 仍应为 null", state.overlay)
        rule.onNodeWithText("新建课程").assertIsNotFocused()
    }

    /** 活性对照：课表页为当前页、按钮持焦时按 Enter，动作必须触发（探针活着）。 */
    @Test
    fun `control - keyboard activation works while schedule is current`() {
        val state = AppState()
        setMain(state, courses = emptyList())
        val button = rule.onNodeWithText("新建课程")
        button.requestFocus()
        button.assertIsFocused()

        rule.onRoot().performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertTrue(
            "当前页持焦按钮按 Enter 应开建课页（控制组），实际 overlay=${state.overlay}",
            state.overlay is Overlay.EditCourse,
        )
    }

    /**
     * 失活页不能取得焦点：设置页为当前页时，隐藏课表页的「新建课程」按钮请求焦点必须落空。
     * 修复前：按钮仍可被聚焦（红）。
     */
    @Test
    fun `i1 keyboard - a hidden page control cannot take focus`() {
        val state = AppState()
        setMain(state, courses = emptyList())
        state.go(Page.Settings)
        rule.waitForIdle()

        rule.onNodeWithText("新建课程").requestFocus()
        rule.onNodeWithText("新建课程").assertIsNotFocused()
    }

    // ---------- I-1：无障碍通道（框架真实谓词） ----------

    /**
     * 稳态（alpha=0）隐藏层的无障碍判定：框架透明度递归（NodeCoordinator.isTransparent →
     * SemanticsNode.isTransparent → isHidden）将隐藏课表页的格子节点判为 hidden / 非
     * a11y-important；回到当前页后同一判定翻正。谓词入口与 a11y delegate 消费的是同一套
     * 1.11.0 字节码方法（控制器审计 result.json），不是「unmerged 节点存在」或测试侧点击。
     */
    @Test
    fun `i1 a11y - the hidden schedule layer is not important for accessibility while fully transparent`() {
        val state = AppState()
        setMain(state)
        val tag = "${GridCellTag}_1_1"

        fun cellNode(): SemanticsNode = rule.onAllNodesWithTag(tag, useUnmergedTree = true)
            .fetchSemanticsNodes().first()

        // 控制组：当前页（alpha=1）格子对无障碍是可见/重要的
        val shown = cellNode()
        assertFalse("当前页格子不得被框架判为隐藏", frameworkHidden(shown))
        assertTrue("当前页格子对无障碍应重要", frameworkImportant(shown))

        // 隐藏页（alpha=0 落定）：框架按透明度判定隐藏
        state.go(Page.Settings)
        rule.waitForIdle()
        val hidden = cellNode()
        assertTrue(
            "alpha=0 的隐藏课表页格子应被框架判为 hidden（isTransparent 递归）",
            frameworkHidden(hidden),
        )
        assertFalse(
            "隐藏课表页格子对无障碍不得重要（isImportantForAccessibility=false）",
            frameworkImportant(hidden),
        )
    }

    /** 框架 1.11.0 的真实判定入口（与 a11y delegate 同一方法；反射仅为跨模块访问 internal）。 */
    private fun frameworkHidden(node: SemanticsNode): Boolean =
        SemanticsOwnerKtMethods.isHidden(node)

    private fun frameworkImportant(node: SemanticsNode): Boolean =
        SemanticsOwnerKtMethods.isImportantForAccessibility(node)

    private object SemanticsOwnerKtMethods {
        private val cls = Class.forName("androidx.compose.ui.semantics.SemanticsOwnerKt")
        private val hiddenMethod = cls.getMethod("isHidden", SemanticsNode::class.java)
        private val importantMethod =
            cls.getMethod("isImportantForAccessibility", SemanticsNode::class.java)

        fun isHidden(node: SemanticsNode): Boolean = hiddenMethod.invoke(null, node) as Boolean
        fun isImportantForAccessibility(node: SemanticsNode): Boolean =
            importantMethod.invoke(null, node) as Boolean
    }

    // ---------- N-5：保活身份（FlipTrace 往返零新增） ----------

    /**
     * 保活身份：普通有限往返（课表→设置→课表→空闲→课表→设置→课表）中，周页节点
     * （PAGE_INSTANCE）不得新增——先证初始实例记录非零且窗口未环形覆盖，再 reset 计窗；
     * 每步增量断言，避免依赖末尾快照。旧 if 退场或 key(state.page) 重建会在此判红。
     */
    @Test
    fun `n5 keepalive identity - tab round trips build no new week page instances`() {
        val state = AppState()
        setMain(state)

        val initial = FlipTrace.snapshot().filter { it.kind == FlipTrace.Kind.PAGE_INSTANCE }
        assertTrue("初始组合须已记录周页实例（探针有效）", initial.isNotEmpty())
        assertTrue(
            "初始记录窗口未环形覆盖（${FlipTrace.snapshot().size} < ${FlipTrace.MaxRecords}）",
            FlipTrace.snapshot().size < FlipTrace.MaxRecords,
        )

        FlipTrace.reset()
        val steps = listOf(
            Page.Settings, Page.Schedule, Page.Free, Page.Schedule, Page.Settings, Page.Schedule,
        )
        for (target in steps) {
            state.go(target)
            rule.waitForIdle()
            val records = FlipTrace.snapshot()
            val instances = records.filter { it.kind == FlipTrace.Kind.PAGE_INSTANCE }
            assertTrue(
                "往返到 $target 不得新建周页实例（累计记录=${records.size}，实例=$instances）",
                instances.isEmpty(),
            )
            assertTrue(
                "计窗内记录不得环形覆盖（${records.size} < ${FlipTrace.MaxRecords}）",
                records.size < FlipTrace.MaxRecords,
            )
        }
    }

    // ---------- 层序不变量：scrim/overlay 在全部页层之上 ----------

    /**
     * 空闲页为当前页时打开详情卡：scrim 必须仍在页层之上——点卡片下方空白关闭的是 scrim，
     * 而不是被空闲页层截走（页层若越过 scrim，本钉判红）。
     */
    @Test
    fun `scrim stays above every page layer - tap closes the sheet instead of reaching the free page`() {
        val state = AppState(initialOverlay = Overlay.CourseDetail(1L))
        setMain(state)
        state.go(Page.Free)
        rule.waitForIdle()

        val scrim = rule.onNodeWithTag(DetailScrimTag, useUnmergedTree = true)
        scrim.assertExists()
        val scrimNode = scrim.fetchSemanticsNode()
        val card = rule.onNodeWithTag(DetailCardTag, useUnmergedTree = true).fetchSemanticsNode()
        val localY = (card.positionInRoot.y + card.size.height + 12f) - scrimNode.positionInRoot.y
        assertTrue("取样点须落在 scrim 内", localY in 0f..scrimNode.size.height.toFloat())
        tapAt(Offset(scrimNode.positionInRoot.x + scrimNode.size.width / 2f, scrimNode.positionInRoot.y + localY))

        assertNull("空闲页为当前页时 scrim 空白点按应关闭详情（证明 scrim 在页层之上）", state.overlay)
    }

    // ---------- R2（F1）：M-1 触手扩展——抬手 / 锁定转移的 isConsumed 护栏 ----------

    /**
     * R2 S1（F1①，验收核心）：课表当前时下指 → 单次 move 越过 2dp 锁定且越过 25% 位移
     * （锁定 + rawPx≈30% 屏宽）→ **未抬手**切页（模拟第二指页签）→ **无任何后续 move**
     * 直接抬手。抬手事件已被宿主对失活页的全量 Initial 消费收回 → release() 不得再按
     * 手算位移提交。断言 0 COMMIT，且除切页自身一发 LIGHT 外无任何震动。
     * 修复前：:582-588 抬手分支不看 isConsumed → release() 按 30% 位移判据提交 + LIGHT（红）。
     */
    @Test
    fun `r2 s1 - switch away then lift with no further move must not commit or buzz`() {
        val state = AppState()
        val recorder = setMainRecording(state)
        val w = rule.onRoot().fetchSemanticsNode().size.width
        val h = rule.onRoot().fetchSemanticsNode().size.height

        rule.onRoot().performTouchInput {
            down(Offset(w * 0.9f, h * 0.55f))
            moveTo(Offset(w * 0.9f - w * 0.3f, h * 0.55f))   // 越 2dp 锁定 + 越 25% 位移
        }
        state.go(Page.Free)                                   // 第二指页签：未抬手、此后无本指针 move
        rule.waitForIdle()
        val afterSwitch = recordedHaptics(recorder)           // = [LIGHT]（切页自带一发）

        rule.onRoot().performTouchInput {
            advanceEventTime(600)                             // 速度窗清空 → 判据只剩位移
            up()                                              // 隐藏期直接抬手
        }
        rule.waitForIdle()

        assertEquals(
            "S1：无 move 直接抬手不得提交翻周（release 按位移判据已越阈；F1① 应归位不提交），" +
                "实际=${commits()}",
            0, commits().size,
        )
        assertEquals(
            "S1：抬手不得新增震动（除切页自身一发 LIGHT），实际=${recordedHaptics(recorder)}",
            afterSwitch, recordedHaptics(recorder),
        )
        assertEquals(
            "S1：切页自带一发 LIGHT（震动记录链活着），实际=$afterSwitch",
            listOf(HapticLevel.LIGHT), afterSwitch,
        )
    }

    /**
     * R2 活性对照（当前页）：同一手势形态在课表当前页完成（down → move 越 25% → 等 600ms
     * 清速度窗 → 抬手）必须恰好提交 1 条 COMMIT，并恰一发 LIGHT 震动——后者同时证明记录
     * 视图链对 release() 的震动可观测、非空洞（链若接错，本用例的震动断言即判红）。
     */
    @Test
    fun `r2 control - a locked drag on the current page commits with one light buzz`() {
        val state = AppState()
        val recorder = setMainRecording(state)
        val w = rule.onRoot().fetchSemanticsNode().size.width
        val h = rule.onRoot().fetchSemanticsNode().size.height

        rule.onRoot().performTouchInput {
            down(Offset(w * 0.9f, h * 0.55f))
            moveTo(Offset(w * 0.9f - w * 0.3f, h * 0.55f))
            advanceEventTime(600)
            up()
        }
        rule.waitForIdle()

        assertEquals(
            "控制组：当前页越阈横滑应恰提交一条 COMMIT，实际=${commits()}",
            1, commits().size,
        )
        assertEquals(
            "控制组：release() 提交恰一发 LIGHT（震动记录链活着），实际=${recordedHaptics(recorder)}",
            listOf(HapticLevel.LIGHT), recordedHaptics(recorder),
        )
    }

    /**
     * R2 活性对照（M-1 原实验组，仍须绿）：锁定并越阈后未抬手切走 → 隐藏期继续 move：
     * :613 M-1 防线先命中（取消归位动画 + M6 同参归零 + break），不 release/不提交/不震动。
     */
    @Test
    fun `r2 m1 - a locked drag continued with a further move after switching away must not commit`() {
        val state = AppState()
        val recorder = setMainRecording(state)
        val w = rule.onRoot().fetchSemanticsNode().size.width
        val h = rule.onRoot().fetchSemanticsNode().size.height

        rule.onRoot().performTouchInput {
            down(Offset(w * 0.9f, h * 0.55f))
            moveTo(Offset(w * 0.9f - w * 0.3f, h * 0.55f))
        }
        state.go(Page.Free)
        rule.waitForIdle()

        rule.onRoot().performTouchInput {
            moveTo(Offset(w * 0.9f - w * 0.42f, h * 0.55f))   // 隐藏期继续 move → M-1 防线命中
        }
        rule.onRoot().performTouchInput {
            advanceEventTime(600)
            up()
        }
        rule.waitForIdle()

        assertEquals(
            "M-1 组：失活后继续 move/up 不得提交翻周，实际=${commits()}",
            0, commits().size,
        )
        assertEquals(
            "M-1 组：除切页自身一发 LIGHT 外无震动，实际=${recordedHaptics(recorder)}",
            listOf(HapticLevel.LIGHT), recordedHaptics(recorder),
        )
    }

    // ---------- R2 工具 ----------

    /**
     * R2 用例专用组合：注入记录视图（[RecordingView]）。MainScreen 的默认 sink 接线与
     * 课表页手势自带的 `Haptics(LocalView.current)` 都落在同一张记录表上——LIGHT 震动
     * 断言的真实判据（课表手势不经 `state.hapticSink`，无法用 sink 桩观测）。
     */
    private fun setMainRecording(state: AppState): RecordingView {
        val recorder = RecordingView(RuntimeEnvironment.getApplication())
        rule.setContent {
            CompositionLocalProvider(LocalView provides recorder) {
                ScheduleSyncTheme(darkTheme = false) {
                    MainScreen(
                        state = state,
                        courses = listOf(course()),
                        teachingWeek = 1,
                        termStartMonday = termStart,
                        today = monday,
                    )
                }
            }
        }
        rule.waitForIdle()
        return recorder
    }

    /** 记录表 → 语义等级（与 HapticAuditTest 同一映射；未登记常量即判红）。 */
    private fun recordedHaptics(recorder: RecordingView): List<HapticLevel> =
        recorder.feedback.map { constant ->
            when (constant) {
                HapticFeedbackConstants.CLOCK_TICK -> HapticLevel.LIGHT
                HapticFeedbackConstants.KEYBOARD_TAP -> HapticLevel.MEDIUM
                HapticFeedbackConstants.CONFIRM -> HapticLevel.SUCCESS
                HapticFeedbackConstants.REJECT -> HapticLevel.WARNING
                else -> throw AssertionError("未登记的反馈常量 $constant")
            }
        }

    /** FlipTrace 的提交记录（判 COMMIT 的唯一依据，与 M-1 探针同口径）。 */
    private fun commits(): List<FlipTrace.Record> =
        FlipTrace.snapshot().filter { it.kind == FlipTrace.Kind.COMMIT }

    /**
     * 记录视图（与 HapticAuditTest 同法）：只记账，返回 true 使 `Haptics.fire` 不再落
     * vibrator 回退分支。基类取 FrameLayout：Material ripple 从 `LocalView` 向上找
     * ViewGroup（父链上须有容器），独立注入的视图自身就必须是容器，否则点按即抛
     * IllegalArgumentException。
     */
    private class RecordingView(context: android.content.Context) : FrameLayout(context) {
        val feedback = mutableListOf<Int>()

        override fun performHapticFeedback(feedbackConstant: Int): Boolean {
            feedback += feedbackConstant
            return true
        }
    }
}
