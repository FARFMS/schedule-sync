package com.schedulesync.app.design

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-13 §2.5 震动语义表逐行核对（源码级因果表审计）。
 *
 * - 每行的 haptic 调用点字面在场，且**计数唯一**——同一事件只 fire 一次（无多震动）；
 * - 四级 pattern 字节不动（`Haptics.kt:49-54` 字面）；
 * - P29 反向钉：重点页签重复点选在 `AppState.go` 的同页提前返回之后、震动之前，
 *   TabBar 段自身不带任何 haptic 调用。
 *
 * 所有钉都用**完整调用字面**（`haptic(HapticLevel.X)` / `haptics.fire(...)` /
 * `state.hapticSink(...)`），注释与 KDoc 不含这些字面，故无需剥注释即可判。
 */
class HapticAuditTest {

    /** 从测试工作目录向上找主源码（与 TabBarTest 同法）。 */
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

    private fun main(rel: String): String =
        sourceOf("src/main/java/com/schedulesync/app/$rel")

    private fun count(src: String, needle: String): Int = src.split(needle).size - 1

    // ---------- 波形底座：四级 pattern 字节不动 ----------

    @Test
    fun `waveform base - four levels keep their exact pattern bytes`() {
        assertArrayEquals("LIGHT [0,8]", longArrayOf(0, 8), Haptics.patternFor(HapticLevel.LIGHT))
        assertArrayEquals("MEDIUM [0,16]", longArrayOf(0, 16), Haptics.patternFor(HapticLevel.MEDIUM))
        assertArrayEquals(
            "SUCCESS [0,10,60,14]", longArrayOf(0, 10, 60, 14),
            Haptics.patternFor(HapticLevel.SUCCESS),
        )
        assertArrayEquals(
            "WARNING [0,30,80,30]", longArrayOf(0, 30, 80, 30),
            Haptics.patternFor(HapticLevel.WARNING),
        )
    }

    // ---------- 行 1/2/3：课表页手势三触点（保持，各一处） ----------

    @Test
    fun `schedule rows - long press MEDIUM and commit SUCCESS and week swipe LIGHT fire once each`() {
        val s = main("ui/schedule/SchedulePageImpl.kt")
        assertEquals("行1 长按起手准备拖拽：MEDIUM 恰一处", 1, count(s, "haptics.fire(HapticLevel.MEDIUM)"))
        assertEquals("行2 拖拽落定建课：SUCCESS 恰一处", 1, count(s, "haptics.fire(HapticLevel.SUCCESS)"))
        assertEquals(
            "行3 横滑超阈切周：LIGHT 恰一处（阈值两侧共用单点，无重复 fire）",
            1, count(s, "haptics.fire(HapticLevel.LIGHT)"),
        )
    }

    // ---------- 行 5：页签切换到其它页 LIGHT（AppState.go 单点） ----------

    @Test
    fun `tab switch row - go fires LIGHT once and returns before firing on same page`() {
        val s = main("ui/AppState.kt")
        val go = s.substringAfter("fun go(").substringBefore("fun open(")
        assertEquals("行5 切到其它页：LIGHT 恰一处", 1, count(go, "hapticSink(HapticLevel.LIGHT)"))
        val earlyReturn = go.indexOf("if (target == page) return")
        val fire = go.indexOf("hapticSink(HapticLevel.LIGHT)")
        assertTrue(
            "行4/P29：同页重复点选在震动之前提前返回（重复点选不震动）",
            earlyReturn in 0 until fire,
        )
    }

    // ---------- 行 4/P29：TabBar 段自身不带 haptic ----------

    @Test
    fun `p29 reverse pin - the tab bar itself carries no haptic call`() {
        val s = main("ui/MainScreen.kt")
        val tabBar = s.substringAfter("private fun TabBar(")
        assertEquals(
            "P29：TabBar 段内零 haptic 调用（震动只经 AppState.go「切到其它页」）",
            0, count(tabBar, "hapticSink("),
        )
        assertEquals("页签点选仍走 state.go(p)", 1, count(tabBar, "state.go(p)"))
    }

    // ---------- 行 6/7/8：编辑页（校验 WARNING、删除 WARNING、保存 SUCCESS、色块 LIGHT） ----------

    @Test
    fun `edit page rows - two WARNING one SUCCESS and one new LIGHT each fire once`() {
        val s = main("ui/edit/EditPage.kt")
        assertEquals(
            "行6+行7 编辑页：校验失败 + 删除确认两处 WARNING（保持，合计恰两处）",
            2, count(s, "haptic(HapticLevel.WARNING)"),
        )
        assertEquals("行8 保存成功：SUCCESS 恰一处", 1, count(s, "haptic(HapticLevel.SUCCESS)"))
        assertEquals(
            "行9 色块选中：LIGHT 恰一处（T-13 新增，无重复 fire）",
            1, count(s, "haptic(HapticLevel.LIGHT)"),
        )
        assertTrue(
            "LIGHT 调用点落在色块命中区",
            s.contains(".clickable { haptic(HapticLevel.LIGHT); form.pickColor(i) }"),
        )
    }

    // ---------- 行 6/8：登录（校验 WARNING、成功 SUCCESS） ----------

    @Test
    fun `login rows - validation WARNING and success SUCCESS fire once each`() {
        val s = main("ui/LoginOverlay.kt")
        assertEquals("行6 登录校验失败：WARNING 恰一处", 1, count(s, "state.hapticSink(HapticLevel.WARNING)"))
        assertEquals("行8 登录成功：SUCCESS 恰一处", 1, count(s, "state.hapticSink(HapticLevel.SUCCESS)"))
    }

    // ---------- 行 8：配对成功 SUCCESS ----------

    @Test
    fun `pairing row - success fires once`() {
        val s = main("ui/settings/PairingOverlay.kt")
        assertEquals("行8 配对成功：SUCCESS 恰一处", 1, count(s, "state.hapticSink(HapticLevel.SUCCESS)"))
    }

    // ---------- 行 7/9：设置页（重置 WARNING、色块 LIGHT、开关 LIGHT） ----------

    @Test
    fun `settings rows - reset WARNING and the two new LIGHT call sites fire once each`() {
        val s = main("ui/settings/SettingsPageImpl.kt")
        assertEquals("行7 重置确认：WARNING 恰一处", 1, count(s, "haptic(HapticLevel.WARNING)"))
        assertEquals(
            "行9 色块选中 + 开关切换：LIGHT 调用点恰两处（A/B 两行共用同一调用点，无重复 fire）",
            2, count(s, "haptic(HapticLevel.LIGHT)"),
        )
        assertTrue(
            "色块调用点字面",
            s.contains(".clickable { haptic(HapticLevel.LIGHT); onSelect(hex) }"),
        )
        assertTrue(
            "开关调用点字面（§3.5.6）",
            s.contains("Switch(checked = anni, onCheckedChange = {"),
        )
    }
}
