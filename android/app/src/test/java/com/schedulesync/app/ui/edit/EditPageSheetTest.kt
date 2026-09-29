package com.schedulesync.app.ui.edit

import androidx.compose.animation.core.SpringSpec
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.IntOffset
import com.schedulesync.app.data.CourseEntity
import com.schedulesync.app.design.HapticLevel
import com.schedulesync.app.design.Haptics
import com.schedulesync.app.design.Motion
import com.schedulesync.app.design.ScheduleSyncTheme
import com.schedulesync.app.network.CourseReq
import com.schedulesync.app.ui.AppState
import com.schedulesync.app.ui.EditDraft
import com.schedulesync.app.ui.MainScreen
import com.schedulesync.app.ui.Overlay
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T-09 §3.7 编辑页 sheet 的可回归断言（分组 + 行内校验 + 多错聚焦 + 48dp 命中区 + 键盘）。
 *
 * 覆盖硬约束 1/2/3/4/5/6/8 的 JVM 侧证据：
 * - A-12：Toast 消失（源码钉）、错误落字段下方 `bodySmall`+`error`、提交多错聚焦第一个出错字段；
 * - A-14：色块命中区 ≥48dp、视觉 30dp 不变、`pickColor` 逻辑源码逐字未动；
 * - 震动字面保持（四条 pattern 直接调 `Haptics.patternFor` 断言 + 编辑页调用点计数）
 *   ＋ T-13 §2.5 新增「色块选中 LIGHT」一处（调用点计数与运行时单发同钉）；
 * - O1：`pe > 11` 源码字面在场 + 12 节判非法、11 节合法；
 * - sheet 开合消费 `Motion.SheetSpringOffset`（与详情卡同参镜像；T-13 落表后字面
 *   同步为 `spring(400, 1.0f)`，等式钉语义不变）；
 * - `imePadding` 保持、sheet 整层吞点击（不穿透到下层课表）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EditPageSheetTest {
    @get:Rule
    val rule = createComposeRule()

    private val density: Float
        get() = rule.density.density

    private val haptics = mutableListOf<HapticLevel>()
    private var saved: CourseReq? = null
    private var saveCount = 0
    private var deleted = false

    /** 组合编辑页（默认：新建课，名字空 → 提交必错）。 */
    private fun editPage(
        draft: EditDraft = EditDraft(null, 3, 2, 3),
        existing: CourseEntity? = null,
        onDelete: (() -> Unit)? = { deleted = true },
    ) {
        haptics.clear()
        saved = null
        saveCount = 0
        deleted = false
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) {
                EditPageImpl(
                    draft = draft,
                    existing = existing,
                    onSave = { req, _ -> saved = req; saveCount++ },
                    onDelete = onDelete,
                    onCancel = { },
                    haptic = { haptics.add(it) },
                )
            }
        }
        rule.waitForIdle()
    }

    /**
     * 真实手势把 [matcher] 节点滚进视口。
     *
     * `performScrollTo()`/`performScrollToNode()` 对本页的 `verticalScroll` 实测**无效**
     * （探针：目标坐标滑动前后不变——T-09 调试记录），故用表单体上的真实上滑/下滑，
     * 顺带证明表单体可滚。
     */
    private fun scrollIntoView(matcher: SemanticsMatcher, maxSwipes: Int = 8) {
        val viewHeight = rule.onRoot().fetchSemanticsNode().size.height.toFloat()
        repeat(maxSwipes) {
            val node = rule.onNode(matcher).fetchSemanticsNode()
            val top = node.positionInRoot.y
            val bottom = top + node.size.height
            if (top >= 0f && bottom <= viewHeight) return
            val scrollUp = bottom > viewHeight
            rule.onNodeWithTag(EditScrollTag).performTouchInput {
                if (scrollUp) {
                    swipe(
                        start = Offset(width / 2f, height * 0.85f),
                        end = Offset(width / 2f, height * 0.35f),
                        durationMillis = 200,
                    )
                } else {
                    swipe(
                        start = Offset(width / 2f, height * 0.35f),
                        end = Offset(width / 2f, height * 0.85f),
                        durationMillis = 200,
                    )
                }
            }
            rule.waitForIdle()
        }
    }

    private fun sampleCourse(id: Long = 7L) = CourseEntity(
        id = id,
        name = "数据结构",
        teacher = "张老师",
        location = "教三201",
        note = "记得带计算器",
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

    // ---------- 源码读取（与 CourseDetailSheetTest 同法：从工作目录向上找） ----------

    private fun sourceOf(relPath: String): String {
        var dir: java.io.File? = java.io.File(".").absoluteFile
        repeat(7) {
            if (dir == null) return@repeat
            listOf(java.io.File(dir, relPath), java.io.File(dir, "app/$relPath")).forEach { f ->
                if (f.exists()) return f.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("找不到 $relPath（工作目录 ${java.io.File(".").absolutePath}）")
    }

    private fun editPageSource(): String =
        sourceOf("src/main/java/com/schedulesync/app/ui/edit/EditPage.kt").replace("\r\n", "\n")

    private fun mainScreenSource(): String =
        sourceOf("src/main/java/com/schedulesync/app/ui/MainScreen.kt")

    /**
     * 剥注释（块注释 + 行注释）并去掉行尾空白——注释里的字面（如旧写法、spec 名）
     * 会让源码钉假绿/假红（T-07 M3 教训）。
     */
    private fun stripped(text: String): String =
        text
            .replace("\r\n", "\n")                       // 行尾归一（git autocrlf 下工作副本可能是 CRLF）
            .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .replace(Regex("//.*"), "")
            .lines()
            .joinToString("\n") { it.trimEnd() }

    // ---------- §3.7 结构：sheet 头 + 四分组 + 固定底行 ----------

    @Test
    fun `sheet structure - header title groups and the fixed bottom action row`() {
        editPage()

        rule.onNodeWithText("新建课程").assertExists()          // 新建/编辑按 editingId 分流
        rule.onNodeWithText("基本信息").assertExists()
        rule.onNodeWithText("时间").assertExists()
        rule.onNodeWithText("周次").assertExists()
        rule.onNodeWithText("颜色").assertExists()
        rule.onNodeWithText("课名").assertExists()
        rule.onNodeWithText("保存").assertExists()
        rule.onNodeWithText("删除").assertExists()
        assertEquals("右上取消 + 底部取消（§3.7.1 字面）", 2, rule.onAllNodesWithText("取消").fetchSemanticsNodes().size)

        val src = stripped(editPageSource())
        assertTrue("标题走 titleLarge（§3.7.1 字面）", src.contains("style = MaterialTheme.typography.titleLarge"))
        assertTrue("组间 24dp（§2.3/§3.7.2 字面）", src.contains("verticalArrangement = Arrangement.spacedBy(24.dp)"))
        assertTrue("组内 12dp（§2.3/§3.7.2 字面）", src.contains("verticalArrangement = Arrangement.spacedBy(12.dp)"))
        assertTrue("编辑课程/新建课程分流", src.contains("if (form.editingId != null) \"编辑课程\" else \"新建课程\""))
    }

    @Test
    fun `editing an existing course shows the edit title`() {
        editPage(draft = EditDraft(7L, 3, 2, 3), existing = sampleCourse())
        rule.onNodeWithText("编辑课程").assertExists()
        rule.onNodeWithText("新建课程").assertDoesNotExist()
        rule.onNodeWithText("记得带计算器").assertExists()
    }

    // ---------- 约束 2 / A-12：行内错误 + Toast 消失 ----------

    @Test
    fun `inline validation - the toast is gone and the error renders under the field`() {
        editPage()

        rule.onNodeWithText("保存").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("课名不能为空").assertExists()          // 行内 bodySmall + error
        assertEquals("校验失败震动保持 WARNING", listOf(HapticLevel.WARNING), haptics)
        assertEquals("校验失败不落保存", 0, saveCount)

        val raw = editPageSource()
        val src = stripped(raw)
        assertFalse("源码钉：EditPage 不得再出现 Toast.makeText（A-12）", src.contains("Toast.makeText"))
        assertFalse("连 import 都不留", raw.contains("import android.widget.Toast"))
        assertTrue("行内样式 = bodySmall + error token", src.contains("MaterialTheme.typography.bodySmall") && src.contains("MaterialTheme.colorScheme.error"))
        assertTrue("错误取自字段映射（supportingText）", src.contains("supportingText = shownErrors[EditField.NAME]"))
        assertTrue("多错聚焦第一个出错字段（pro-rules 字面）", src.contains("focusOf(errs.first()).requestFocus()"))
    }

    @Test
    fun `inline error clears when the value is fixed and the save goes through`() {
        editPage()

        rule.onNodeWithText("保存").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("课名不能为空").assertExists()

        rule.onNodeWithText("课名").performTextInput("数据结构")      // 输入即校验：改对即清除
        rule.waitForIdle()
        rule.onNodeWithText("课名不能为空").assertDoesNotExist()

        rule.onNodeWithText("保存").performClick()
        rule.waitForIdle()
        assertEquals("保存成功一次", 1, saveCount)
        assertEquals("校验失败 WARNING → 保存成功 SUCCESS（字面保持）",
            listOf(HapticLevel.WARNING, HapticLevel.SUCCESS), haptics)
        assertEquals("课名透传", "数据结构", saved?.name)
    }

    @Test
    fun `name validates on blur - judged after a focus, not on the first frame`() {
        editPage()

        rule.onNodeWithText("课名不能为空").assertDoesNotExist()     // 首帧不报
        rule.onNodeWithText("课名").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("课名不能为空").assertDoesNotExist()     // 聚焦中不报
        rule.onNodeWithText("老师").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("课名不能为空").assertExists()            // 失焦即判空（§3.7.4）
    }

    // ---------- 约束 2：多错聚焦第一个出错字段 ----------

    @Test
    fun `multi error submit - every error renders inline and the first field takes focus`() {
        editPage()

        // 课名空 + 学期清空 → 两个错
        scrollIntoView(hasText("2026-2"))
        rule.onNodeWithText("2026-2").performTextClearance()
        rule.waitForIdle()

        rule.onNodeWithText("保存").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("课名不能为空").assertExists()
        rule.onNodeWithText("学期不能为空").assertExists()
        assertEquals("多错只打一次校验失败震动", listOf(HapticLevel.WARNING), haptics)
        assertEquals(0, saveCount)

        // 聚焦的是**第一个**出错字段（NAME 在 TERM 之前），学期不聚焦
        rule.onNodeWithText("课名").assertIsFocused()
        rule.onNodeWithText("学期").assertIsNotFocused()

        assertTrue("字段序 = 原判定序（源码钉）",
            stripped(editPageSource())
                .contains("enum class EditField { NAME, DAY, PERIOD, WEEK_KIND, WEEK_START, WEEK_END, TERM }"))
    }

    // ---------- §3.7.4：周次范围即判 ----------

    @Test
    fun `week range - judged while typing and cleared when fixed`() {
        editPage()

        scrollIntoView(hasText("范围"))
        rule.onNodeWithText("范围").performClick()
        rule.waitForIdle()
        scrollIntoView(hasText("起始周"))
        rule.onNodeWithText("起始周").performTextInput("8")
        rule.waitForIdle()
        rule.onNodeWithText("结束周").performTextInput("3")
        rule.waitForIdle()
        rule.onNodeWithText("起始周不能大于结束周").assertExists()     // 输入即校验

        rule.onNodeWithText("结束周").performTextClearance()
        rule.onNodeWithText("结束周").performTextInput("12")
        rule.waitForIdle()
        rule.onNodeWithText("起始周不能大于结束周").assertDoesNotExist()  // 改对即清除
    }

    // ---------- 约束 1 / A-14：色块 48dp 命中 + 30dp 视觉 + 逻辑零改动 ----------

    @Test
    fun `swatch hit target is 48dp while the visual circle stays 30dp`() {
        editPage()

        val hit = rule.onNodeWithTag(SwatchHitTag + "0", useUnmergedTree = true).fetchSemanticsNode()
        val visual = rule.onNodeWithTag(SwatchColorTag + "0", useUnmergedTree = true).fetchSemanticsNode()

        assertTrue("命中区宽 ≥48dp（实际 ${hit.size.width / density}dp）",
            hit.size.width >= 48f * density)
        assertTrue("命中区高 ≥48dp（实际 ${hit.size.height / density}dp）",
            hit.size.height >= 48f * density)
        assertEquals("视觉 30dp 不变", 30f, visual.size.width / density, 0.5f)
        assertEquals("视觉 30dp 不变", 30f, visual.size.height / density, 0.5f)

        val src = stripped(editPageSource())
        assertTrue("48dp 命中字面", src.contains(".size(48.dp)"))
        assertTrue("30dp 视觉字面", src.contains(".size(30.dp)"))
        assertTrue("命中 tag 挂在 48dp 外框", src.contains(".testTag(SwatchHitTag + i)"))
        for (i in 0..7) {
            rule.onNodeWithTag(SwatchHitTag + i, useUnmergedTree = true).assertExists()
        }
    }

    @Test
    fun `palette selection - swatch locks the color and auto clears it`() {
        editPage()

        rule.onNodeWithText("自动").assertIsSelected()
        scrollIntoView(hasText("自动"))
        rule.onNodeWithTag(SwatchHitTag + "2", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("自动").assertIsNotSelected()             // 点块即锁色
        assertEquals(
            "§2.5 色块选中：恰好一次 LIGHT（无多震动；可见反馈=2dp 选中描边）",
            listOf(HapticLevel.LIGHT), haptics,
        )

        rule.onNodeWithText("自动").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("自动").assertIsSelected()                // 点自动即回自动
        assertEquals("点「自动」不震动（表只点名色块选中）",
            listOf(HapticLevel.LIGHT), haptics)

        val src = stripped(editPageSource())
        assertTrue("选中描边保持", src.contains("if (selected) swatch = swatch.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)"))
        assertTrue("点块=锁色 + LIGHT", src.contains(".clickable { haptic(HapticLevel.LIGHT); form.pickColor(i) }"))
        assertTrue("点自动=清", src.contains("onClick = { form.pickColor(null) }"))
    }

    @Test
    fun `palette logic source - pickColor body is untouched`() {
        val src = stripped(editPageSource())
        val pickColorBody = "fun pickColor(index: Int?) {\n" +
            "        colorIndex = index\n" +
            "        colorLocked = index != null\n" +
            "    }"
        assertTrue("pickColor 方法体逐字保持（色板逻辑零改动）", src.contains(pickColorBody))
        assertTrue("选中判定逐字保持", src.contains("val selected = form.colorLocked && form.colorIndex == i"))
        assertTrue("自动 chip 判定逐字保持", src.contains("FilterChip(selected = !form.colorLocked"))
        // 其余持久化链路：toReq 透传 colorIndex/colorLocked
        assertTrue("toReq 透传锁定色", src.contains("colorIndex = colorIndex") && src.contains("colorLocked = colorLocked"))
    }

    // ---------- 约束 5：O1 裁定 pe > 11 保留 ----------

    @Test
    fun `o1 ceiling - pe above 11 stays invalid and the literal stays in the source`() {
        val ok = EditFormState(EditDraft(null, 3, 1, 11)).apply { name = "数据结构" }
        assertNull("11 节是合法上限", ok.errorOf(EditField.PERIOD))
        assertEquals(emptyList<EditField>(), ok.errors())
        assertNull("全字段合法 → validate 通过", ok.validate())

        val over = EditFormState(EditDraft(null, 3, 1, 12)).apply { name = "数据结构" }
        assertEquals("节次范围非法", over.errorOf(EditField.PERIOD))
        assertEquals(listOf(EditField.PERIOD), over.errors())
        assertEquals("节次范围非法", over.validate())

        assertTrue("源码字面 pe > 11（剥注释后判）", stripped(editPageSource()).contains("pe > 11"))
        assertTrue("上限取 Periods.MAX_PERIOD", stripped(editPageSource()).contains("coerceIn(1, Periods.MAX_PERIOD)"))
    }

    // ---------- 约束 3：震动字面全保持 ----------

    @Test
    fun `vibration literals - four patterns stay byte identical and edit call sites keep their levels`() {
        assertArrayEquals("LIGHT [0,8]", longArrayOf(0, 8), Haptics.patternFor(HapticLevel.LIGHT))
        assertArrayEquals("MEDIUM [0,16]", longArrayOf(0, 16), Haptics.patternFor(HapticLevel.MEDIUM))
        assertArrayEquals("SUCCESS [0,10,60,14]", longArrayOf(0, 10, 60, 14), Haptics.patternFor(HapticLevel.SUCCESS))
        assertArrayEquals("WARNING [0,30,80,30]", longArrayOf(0, 30, 80, 30), Haptics.patternFor(HapticLevel.WARNING))

        val src = stripped(editPageSource())
        assertEquals("校验失败 + 删除确认，两处 WARNING（保持）",
            2, src.split("haptic(HapticLevel.WARNING)").size - 1)
        assertEquals("保存成功，一处 SUCCESS（保持）",
            1, src.split("haptic(HapticLevel.SUCCESS)").size - 1)
        assertEquals("色块选中，一处 LIGHT（§2.5 新增行，T-13 落地——单点无重复 fire）",
            1, src.split("haptic(HapticLevel.LIGHT)").size - 1)
        assertTrue("LIGHT 调用点字面在色块命中区 clickable 内",
            src.contains(".clickable { haptic(HapticLevel.LIGHT); form.pickColor(i) }"))
        assertFalse("编辑页不新增 MEDIUM 级别震动",
            src.contains("haptic(HapticLevel.MEDIUM)"))
    }

    // ---------- §3.7.7：删除确认弹窗 + Cancel 保持 ----------

    @Test
    fun `delete - warning haptic, dialog with a cancel path, confirm deletes`() {
        editPage(draft = EditDraft(7L, 3, 2, 3), existing = sampleCourse())

        rule.onNodeWithText("删除").performClick()
        rule.waitForIdle()
        assertEquals("删除确认震动保持 WARNING", listOf(HapticLevel.WARNING), haptics)
        rule.onNodeWithText("删除这门课？").assertExists()

        // 弹窗 Cancel：全树「取消」= 页头 + 底行 + 弹窗三处，弹窗那处在末位
        val cancels = rule.onAllNodesWithText("取消")
        assertEquals("页头 + 底行 + 弹窗 = 3 处取消", 3, cancels.fetchSemanticsNodes().size)
        cancels[2].performClick()
        rule.waitForIdle()
        rule.onNodeWithText("删除这门课？").assertDoesNotExist()
        assertFalse("Cancel 路径不触发删除", deleted)

        rule.onNodeWithText("删除").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("删除")[1].performClick()             // [0]=页面按钮、[1]=弹窗确认
        rule.waitForIdle()
        assertTrue("确认路径触发删除", deleted)
    }

    // ---------- 约束 4：键盘避让保持 ----------

    @Test
    fun `keyboard avoidance - imePadding stays on the sheet root`() {
        editPage()
        val src = stripped(editPageSource())
        assertTrue("imePadding 在场（T-02 §3.3 保持）", src.contains(".imePadding()"))
        assertTrue("整层吞点击（防穿透）", src.contains(".pointerInput(Unit) { detectTapGestures { } }"))
        // 保存行在纵滚体之外 → 固定底部可见区，不随内容滚走、不被键盘盖住
        assertTrue("保存行在表单体之后且不进 verticalScroll",
            src.indexOf(".verticalScroll(scroll)") < src.indexOf("padding(top = 16.dp, bottom = 12.dp)"))
        assertTrue("weight(1f) 让位（底行恒在）", src.contains(".weight(1f)"))
    }

    // ---------- 约束 6：sheet 开合消费现有 M5 常量 ----------

    @Test
    fun `sheet entrance - the edit overlay rides the shared vertical sheet spring`() {
        val src = stripped(mainScreenSource())
        assertTrue("overlay 分支判 EditCourse", src.contains("targetState is Overlay.EditCourse"))
        assertTrue("入场 = slideInVertically(Motion.SheetSpringOffset)", src.contains("slideInVertically(Motion.SheetSpringOffset)"))
        assertTrue("出场 = slideOutVertically(Motion.SheetSpringOffset)", src.contains("slideOutVertically(Motion.SheetSpringOffset)"))
        assertFalse("MainScreen 不得自造 spring 参数", src.contains("spring(stiffness"))
        assertFalse("EditPage 不得自造 spring 参数", stripped(editPageSource()).contains("spring("))

        // 与详情卡同参镜像：同一枚 SheetSpringOffset
        val spec = Motion.SheetSpringOffset as SpringSpec<IntOffset>
        assertEquals("开合共用 spring(400)（§2.4 表字面，T-13 落表）",
            400f, spec.stiffness, 0f)
        assertEquals("damping = 1.0f（§2.4 表字面）", 1.0f, spec.dampingRatio, 0f)
    }

    // ---------- 单 sheet：点击不穿透到下层课表 ----------

    @Test
    fun `sheet swallows taps - nothing falls through to the page beneath`() {
        val state = AppState(initialOverlay = Overlay.EditCourse(EditDraft(null, 3, 2, 3)))
        val fired = mutableListOf<HapticLevel>()
        state.hapticSink = { fired.add(it) }
        rule.setContent {
            ScheduleSyncTheme(darkTheme = false) { MainScreen(state, courses = emptyList()) }
        }
        rule.waitForIdle()
        assertTrue(state.overlay is Overlay.EditCourse)

        // 点表单体的分组标题（自身无点击处理器）——若穿透到下层课表，会把 overlay 换成建课/详情
        rule.onNodeWithText("基本信息").performClick()
        rule.waitForIdle()

        assertEquals("点击不得穿透重开浮层（穿透探测由 overlay 状态承担）",
            Overlay.EditCourse(EditDraft(null, 3, 2, 3)), state.overlay)
        assertTrue("下层课表未收到点击（R1：记录器 0 发，open 不再补震动）", fired.isEmpty())
    }
}
