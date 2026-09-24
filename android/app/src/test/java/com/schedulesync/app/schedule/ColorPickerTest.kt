package com.schedulesync.app.schedule

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@Serializable
data class VCase(
    val name: String,
    val day: Int,
    val ps: Int,
    val pe: Int,
    val lockedColor: Int? = null,
    val neighbors: List<VN>,
    val expect: Int,
)
@Serializable data class VN(val day: Int, val ps: Int, val pe: Int, val colorIndex: Int)
@Serializable data class Vectors(val paletteSize: Int, val cases: List<VCase>)

class ColorPickerTest {
    private val rawBytes: ByteArray = checkNotNull(javaClass.classLoader
        ?.getResourceAsStream("color-test-vectors.json")) { "向量文件缺失：测试资源未复制" }
        .readBytes()
    private val rawText: String = rawBytes.decodeToString()   // 注记：提为类字段供 adjacency 守护断言
    private val vectors: Vectors =
        Json { ignoreUnknownKeys = true }.decodeFromString(Vectors.serializer(), rawText)

    @Test fun `vector count guard - file loss must not pass silently`() {
        assertEquals(8, vectors.paletteSize)
        assertEquals(9, vectors.cases.size)              // 9 条共享向量（计划1契约实数）
        assertTrue(vectors.cases.all { it.name.isNotBlank() })
    }

    @Test fun `all 9 shared vectors pass byte-exact against server algorithm`() {
        for (c in vectors.cases) {
            val got = ColorPicker.pick(
                neighbors = c.neighbors.map { Neighbor(it.day, it.ps, it.pe, it.colorIndex) },
                day = c.day, ps = c.ps, pe = c.pe, lockedColor = c.lockedColor)
            assertEquals("向量[${c.name}]", c.expect, got)
        }
    }

    @Test fun `pick is deterministic - same input same output across calls`() {
        val c = vectors.cases[6]   // 多邻居取最小空位
        val build = {
            ColorPicker.pick(c.neighbors.map { Neighbor(it.day, it.ps, it.pe, it.colorIndex) },
                c.day, c.ps, c.pe, c.lockedColor)
        }
        assertEquals(build(), build())
        assertEquals(build(), build())
    }

    // 自审注记守护断言：DTO 未建模 adjacency 段会被 ignoreUnknownKeys 吞掉——
    // 锁死 JSON 内三条公式串逐字文本，防与实现/服务端双端漂移。
    @Test fun `adjacency formulas pinned verbatim - drift must not pass silently`() {
        assertTrue(rawText.contains(
            "\"sameDayTouchOrOverlap\": \"other.pe >= ps-1 && other.ps <= pe+1\""))
        assertTrue(rawText.contains(
            "\"adjacentDayOverlap\": \"other.day in {wrap(day-1), wrap(day+1)} && other.pe >= ps && other.ps <= pe\""))
        assertTrue(rawText.contains(
            "\"wrap\": \"day 1 的昨天是 7，day 7 的明天是 1\""))
    }

    // Interfaces 契约：客户端复制体与仓库源文件逐字节一致（防复制后源文件改动造成漂移）。
    @Test fun `copied test resource is byte-identical to repo source`() {
        val source = repoSourceVector().readBytes()
        assertTrue("复制体与 docs/design/color-test-vectors.json 不一致（防漂移守护）",
            source.contentEquals(rawBytes))
    }

    /** 从测试工作目录向上回溯定位仓库源向量文件（读仓库源文件路径回退）。 */
    private fun repoSourceVector(): File {
        var dir: File? = File(System.getProperty("user.dir")).canonicalFile
        while (dir != null) {
            val candidate = File(dir, "docs/design/color-test-vectors.json")
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        error("仓库源向量文件未找到：docs/design/color-test-vectors.json（自 ${System.getProperty("user.dir")} 向上回溯失败）")
    }
}
