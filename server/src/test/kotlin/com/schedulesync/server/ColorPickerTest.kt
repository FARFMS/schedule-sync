package com.schedulesync.server

import com.schedulesync.server.schedule.*
import kotlinx.serialization.json.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class ColorPickerTest {
    private val root = File("docs/design/color-test-vectors.json")
        .takeIf { it.exists() } ?: File("../docs/design/color-test-vectors.json")

    @Test fun `all shared vectors pass`() {
        val json = Json.parseToJsonElement(root.readText()).jsonObject
        assertEquals(json["paletteSize"]!!.jsonPrimitive.int, ColorPicker.PALETTE_SIZE)
        json["cases"]!!.jsonArray.forEach { case ->
            val o = case.jsonObject
            val neighbors = o["neighbors"]!!.jsonArray.map {
                val n = it.jsonObject
                Neighbor(n["day"]!!.jsonPrimitive.int, n["ps"]!!.jsonPrimitive.int,
                    n["pe"]!!.jsonPrimitive.int, n["colorIndex"]!!.jsonPrimitive.int)
            }
            val locked = o["lockedColor"]?.jsonPrimitive?.int
            val actual = ColorPicker.pick(neighbors,
                o["day"]!!.jsonPrimitive.int, o["ps"]!!.jsonPrimitive.int,
                o["pe"]!!.jsonPrimitive.int, locked)
            assertEquals(o["expect"]!!.jsonPrimitive.int, actual, "向量失败: ${o["name"]!!.jsonPrimitive.content}")
        }
    }
}
