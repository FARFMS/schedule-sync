package com.schedulesync.app.ui.schedule

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 条 11 U6 **停靠容器选型探针**（DockProbe 三结构实测，数据入任务报告 §3.2）：
 *
 * - **probe1 只组合不 measure**：子组合发生（b=1）、子 measurePolicy 恒 0、父策略照常轮转
 *   → 组合付一次，但**子树从未测量** = LazyColumn 子组合（行/列头/格）不发生，
 *   行级组合与首测退到「页首次入槽」= 松手当帧 → **候选 (a) 覆盖不足，否决**；
 * - **probe2 每轮同约束触测**：父策略 3 轮、子策略恒 1 次 → Compose 约束缓存**跳过干净页**
 *   （停靠容器常驻测量的每轮成本 = O(页数) 纯检查）→ 选型 **(2) 组合+常驻测量+同约束触测**；
 * - **probe3 脏子失效**：脏页原地重测（1→2→3）、干净兄弟恒 1、父策略不重跑 → 失效只付单页；
 * - **probe4 只组合下脏子**：重组照常（b 递增）、仍不测量、无循环 → 候选 (a) 亦无稳定性问题，
 *   否决理由纯属覆盖不足。
 *
 * ⚠️ 过程事故（防回归）：计数器曾用 `mutableIntStateOf` 并在**测量策略内写入** → 测量期写
 * 可观察状态形成重组/重排循环（挂死，jstack 取证 `AndroidComposeView` 重排循环 ~38min CPU）。
 * 改纯字段后四探针全绿——**停靠容器测量策略内禁止写可观察状态**（进度上报走帧驱动协程）。
 *
 * 计数器用普通字段（非快照状态）：探针只观测，不得把快照写入混进被测机制。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DockProbeTest {
    @get:Rule
    val rule = createComposeRule()

    private class Tally {
        @JvmField var measures = 0
        @JvmField var bodies = 0
    }

    private class Counters {
        @JvmField var parentPasses = 0
    }

    /** [wDp] 进入子宽度：变化 = 子尺寸失效（脏）。 */
    @Composable
    private fun ProbeChild(t: Tally, wDp: Int) {
        SideEffect { t.bodies += 1 }
        Layout(
            modifier = Modifier.width(wDp.dp).height(50.dp),
            measurePolicy = MeasurePolicy { _, _ ->
                t.measures += 1
                layout(50, 50) {}
            },
        )
    }

    /** [measureChildren] = false → 只组合不 measure；true → 每轮以固定同约束 measure 并 place。 */
    @Composable
    private fun ProbeDock(
        c: Counters,
        widthDp: Int,
        measureChildren: Boolean,
        content: @Composable () -> Unit,
    ) {
        Layout(
            modifier = Modifier.width(widthDp.dp).height(200.dp),
            content = content,
            measurePolicy = MeasurePolicy { measurables, constraints ->
                c.parentPasses += 1
                val placeables =
                    if (measureChildren) {
                        val fixed = Constraints.fixed(50, 50)
                        measurables.map { it.measure(fixed) }
                    } else {
                        emptyList()
                    }
                layout(constraints.maxWidth, constraints.maxHeight) {
                    for (pl in placeables) pl.place(0, 0)
                }
            },
        )
    }

    // ---------- probe1：只组合不 measure（候选 a：覆盖不足的实证） ----------

    @Test
    fun `probe1 - compose without measure composes the child but never measures it`() {
        val c = Counters()
        val t = Tally()
        var width by mutableIntStateOf(100)
        rule.setContent {
            ProbeDock(c, width, measureChildren = false) {
                ProbeChild(t, 50)
            }
        }
        rule.waitForIdle()
        width = 110                              // 迫使父策略第二轮
        rule.waitForIdle()
        assertEquals(
            "只组合不 measure：子组合 1 次、子测量恒 0、父策略 2 轮（子树从不测量 → 行级子组合不发生）",
            "m=0 b=1 p=2",
            "m=${t.measures} b=${t.bodies} p=${c.parentPasses}",
        )
    }

    // ---------- probe2：同约束触测 → Compose 跳过干净页（选型 (2) 的成本前提） ----------

    @Test
    fun `probe2 - same constraints remeasure skips the clean child`() {
        val c = Counters()
        val t = Tally()
        var width by mutableIntStateOf(100)
        rule.setContent {
            ProbeDock(c, width, measureChildren = true) {
                ProbeChild(t, 50)
            }
        }
        rule.waitForIdle()
        width = 110
        rule.waitForIdle()
        width = 120
        rule.waitForIdle()
        assertEquals(
            "父策略 3 轮、子策略恒 1 次 = 同约束干净页被跳过（常驻触测成本 = O(页数) 纯检查）",
            "m=1 p=3",
            "m=${t.measures} p=${c.parentPasses}",
        )
    }

    // ---------- probe3：脏子原地重测、干净兄弟不动（选型 (2) 的失效面） ----------

    @Test
    fun `probe3 - dirty child remeasured alone - clean sibling untouched`() {
        val c = Counters()
        val dirty = Tally()
        val clean = Tally()
        var childW by mutableIntStateOf(50)
        rule.setContent {
            ProbeDock(c, 100, measureChildren = true) {
                ProbeChild(dirty, childW)
                ProbeChild(clean, 50)
            }
        }
        rule.waitForIdle()
        childW = 60
        rule.waitForIdle()
        childW = 70
        rule.waitForIdle()
        assertEquals(
            "脏页原地重测 3 次、干净兄弟恒 1、父策略恒 1 轮（失效只付单页）",
            "dirty=3 clean=1 p=1",
            "dirty=${dirty.measures} clean=${clean.measures} p=${c.parentPasses}",
        )
    }

    // ---------- probe5：movableContent 跨容器迁移后同约束仍重测 ----------
    // 关系验收硬标准：翻周提交时「离场周迁入停靠容器」若按同约束触测会额外付一整页重测
    // → 这正是停靠容器采用「每页至多测一次」（离场周标记跳过）的依据。

    @Test
    fun `probe5 - migrated content re-measures once while composition survives`() {
        val t = Tally()
        var inB by mutableIntStateOf(0)
        rule.setContent {
            val content = androidx.compose.runtime.remember {
                androidx.compose.runtime.movableContentOf {
                    ProbeChild(t, 50)
                }
            }
            androidx.compose.foundation.layout.Box(Modifier.width(200.dp).height(200.dp)) {
                if (inB == 0) {
                    ProbeDock(Counters(), 100, measureChildren = true) { content() }
                } else {
                    ProbeDock(Counters(), 100, measureChildren = true) { content() }
                }
            }
        }
        rule.waitForIdle()
        val first = t.measures
        inB = 1
        rule.waitForIdle()
        val second = t.measures
        assertEquals(
            "迁移后同约束仍整页重测（measure 1→2）、组合保活（bodies 不变）",
            "m=1 m2=2 b=1",
            "m=$first m2=$second b=${t.bodies}",
        )
    }

    // ---------- probe4：只组合容器下的脏子（候选 a 的稳定性面：重组照常、不测量、无循环） ----------

    @Test
    fun `probe4 - dirty child under compose-only dock recomposes without measuring or looping`() {
        val c = Counters()
        val t = Tally()
        var childW by mutableIntStateOf(50)
        rule.setContent {
            ProbeDock(c, 100, measureChildren = false) {
                ProbeChild(t, childW)
            }
        }
        rule.waitForIdle()
        childW = 60
        rule.waitForIdle()
        childW = 70
        rule.waitForIdle()
        assertEquals(
            "只组合容器下脏子重组 3 次、测量恒 0、父策略恒 1 轮（无重排循环；但行级子组合仍不发生）",
            "m=0 b=3 p=1",
            "m=${t.measures} b=${t.bodies} p=${c.parentPasses}",
        )
    }
}
