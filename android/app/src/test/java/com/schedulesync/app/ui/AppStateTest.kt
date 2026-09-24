package com.schedulesync.app.ui

import com.schedulesync.app.design.HapticLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppStateTest {
    @Test fun `tab switch fires LIGHT haptic and sets page`() {
        val fired = mutableListOf<HapticLevel>()
        val s = AppState()
        s.hapticSink = { fired.add(it) }
        s.go(Page.Settings)
        assertEquals(Page.Settings, s.page)
        assertEquals(listOf(HapticLevel.LIGHT), fired)
    }

    @Test fun `open and close overlay roundtrip`() {
        val s = AppState()
        s.open(Overlay.CourseDetail(42))
        assertEquals(Overlay.CourseDetail(42), s.overlay)
        s.close()
        assertNull(s.overlay)
    }

    @Test fun `edit overlay carries drag prefill day and periods`() {
        val s = AppState()
        s.open(Overlay.EditCourse(EditDraft(id = null, day = 3, ps = 1, pe = 4)))
        val d = s.overlay as Overlay.EditCourse
        assertEquals(3, d.draft.day); assertEquals(1, d.draft.ps); assertEquals(4, d.draft.pe)
        assertNull(d.draft.id)                 // 拖拽新建 = 无 id
    }
}
