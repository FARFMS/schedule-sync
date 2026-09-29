package com.schedulesync.app.ui.free

import androidx.compose.ui.graphics.Color
import com.schedulesync.app.design.DesignTokens
import com.schedulesync.app.design.SchedulesyncDefaults
import com.schedulesync.app.design.contrastRatio
import com.schedulesync.app.design.meetsGraphicContrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-12 §3.4 空闲页视觉（纯 JVM：token/源码钉，不走 Robolectric）：
 *
 * - **文案源零改动**（约束 1）：`FreeText.kt` 的字符串字面集合逐字钉死，新增任何文案即红；
 * - **A-09 对比达标**（约束 2）：空闲段灰字 `alpha = 0.5f`（亮色卡面实测 3.29:1 ✗）→
 *   `textSecondary`（亮 5.23 / 暗 6.61），亮暗双主题 ≥4.5:1 断言 + 旧写法 known-below 反向守护；
 * - **字阶**（§3.4 字面）：摘要 `headlineSmall`、段标题 `titleSmall`、课名 `bodySmall`；
 * - **卡片**：`AppCard` 底座（R-lg）+ 内距 `Space.M`（16dp，§2.3 M 级）；
 * - **双线索圆点**（§3.4 字面）：空闲=空心环、有课=实心 themeA——结构源码钉 + themeA 卡面 ≥3:1。
 */
class FreePageVisualTest {

    // ---------- 源码读取（与 EditPageSheetTest 同法：从工作目录向上找） ----------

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

    /**
     * 剥注释（块注释 + 行注释）并归一行尾——注释里引用的旧写法/spec 名会让源码钉假绿/假红；
     * 空白折叠到单词间距，钉子因此不惧换行排版。
     */
    private fun stripped(text: String): String =
        text
            .replace("\r\n", "\n")
            .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .replace(Regex("//.*"), "")
            .lines()
            .joinToString("\n") { it.trimEnd() }

    private fun flat(relPath: String): String =
        Regex("\\s+").replace(stripped(sourceOf(relPath)), " ")

    private fun freePage() = flat("src/main/java/com/schedulesync/app/ui/free/FreePageImpl.kt")

    private fun freeText() = flat("src/main/java/com/schedulesync/app/ui/free/FreeText.kt")

    /** fg 以 alpha 叠在 bg 上的合成色——还原旧 `copy(alpha = …)` 写法的真实观感。 */
    private fun over(fg: Color, bg: Color, alpha: Float): Color = Color(
        red = fg.red * alpha + bg.red * (1 - alpha),
        green = fg.green * alpha + bg.green * (1 - alpha),
        blue = fg.blue * alpha + bg.blue * (1 - alpha),
    )

    // ---------- 约束 1：文案零改动 ----------

    @Test
    fun `FreeText file keeps its exact copy set - nothing added or reworded`() {
        val literals = Regex("\"([^\"]*)\"")
            .findAll(freeText())
            .map { it.groupValues[1] }
            .toSet()
        assertEquals(
            "FreeText.kt 字符串字面集合逐字钉死（约束 1：一个字的文案都不许新增改写）",
            setOf("空闲", "有课", "今天空闲 \$freeCount 段"),
            literals,
        )
        assertEquals("今天空闲 2 段", FreeText.summary(2))
        assertEquals(setOf("空闲", "有课"), setOf(FreeText.FREE, FreeText.BUSY))
    }

    // ---------- §3.4 字阶 + 色 token（源码钉） ----------

    @Test
    fun `free page uses the 3点4 type scale and text tokens`() {
        val src = freePage()
        assertTrue(
            "顶部摘要 headlineSmall（§3.4 第 3 点字面：空闲页的「观点」）",
            src.contains("FreeText.summary(freeCount)") &&
                src.contains("MaterialTheme.typography.headlineSmall"),
        )
        assertTrue("段标题 titleSmall（§3.4 第 2 点字面）", src.contains("MaterialTheme.typography.titleSmall"))
        assertTrue("课名 bodySmall（§3.4 第 2 点字面）", src.contains("MaterialTheme.typography.bodySmall"))
        assertTrue("文字色走 LocalDesignTokens（A-09：不碰运气）", src.contains("LocalDesignTokens"))
        assertTrue("空闲段/课名取 textSecondary", src.contains("tokens.textSecondary"))
        assertTrue("卡片内距 Space.M = 16dp（§3.4 第 2 点字面）", src.contains("padding(SchedulesyncDefaults.Space.M)"))
        assertTrue("卡片走 AppCard 底座（R-lg）", src.contains("AppCard("))
    }

    @Test
    fun `A-09 - legacy alpha greys are gone from the free page`() {
        val src = freePage()
        assertFalse("空闲段不再 alpha 0.5（A-09 实测亮色 3.29:1）", src.contains("alpha = 0.5f"))
        assertFalse("课名不再 alpha 0.6（A-09 实测亮色 4.49:1）", src.contains("alpha = 0.6f"))
    }

    // ---------- 约束 2：A-09 亮暗双主题 ≥4.5:1 ----------

    @Test
    fun `A-09 - textSecondary on card meets 4点5 in both themes`() {
        for ((name, t) in listOf("light" to DesignTokens.Light, "dark" to DesignTokens.Dark)) {
            val r = contrastRatio(t.textSecondary, t.bgCard)
            assertTrue(
                "$name 主题 textSecondary on bgCard = ${"%.2f".format(r)}:1 应 ≥4.5",
                r >= 4.5,
            )
        }
        // known-below 反向守护：旧 alpha=0.5 灰字在亮色卡面就是不达标那一档（守护失效则本断言变红）
        val legacy = over(DesignTokens.Light.textPrimary, DesignTokens.Light.bgCard, 0.5f)
        assertTrue(
            "旧写法（alpha 0.5）亮色卡面应 <4.5，否则本守护无意义",
            contrastRatio(legacy, DesignTokens.Light.bgCard) < 4.5,
        )
    }

    // ---------- 约束 4：双线索圆点结构 + 可见性 ----------

    @Test
    fun `dual cue - hollow ring for free and solid themeA dot for busy`() {
        val src = freePage()
        assertTrue(
            "实心 themeA 圆点（有课）",
            src.contains("if (busy) Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)"),
        )
        assertTrue(
            "空心圆点（空闲，textSecondary 描边）",
            src.contains("else Modifier.border(1.5.dp, tokens.textSecondary, CircleShape)"),
        )
        assertTrue("两个圆点各有断言 tag", src.contains("FreeDotBusyTag") && src.contains("FreeDotFreeTag"))
        // 实心点可见性：themeA 在卡面 ≥3:1（图形级），亮暗两档
        assertTrue(
            "themeA 亮色卡面 ≥3:1",
            meetsGraphicContrast(SchedulesyncDefaults.PairColorA, DesignTokens.Light.bgCard),
        )
        assertTrue(
            "themeA 暗色卡面 ≥3:1",
            meetsGraphicContrast(SchedulesyncDefaults.PairColorADark, DesignTokens.Dark.bgCard),
        )
    }
}
