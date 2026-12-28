package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class NovaDiveControlRoutingTest {
    private class FakeUi : AgentLoop.UiController {
        var screen = "الشاشة الأولى"
        var swiped: String? = null
        override fun screenText(): String = screen
        override fun tap(index: Int): Boolean = false
        override fun type(text: String): Boolean = false
        override fun scroll(): Boolean = false
        override fun back(): Boolean = false
        override fun home(): Boolean = false
        override fun openApp(name: String): Boolean = false
        override fun swipe(direction: String): Boolean {
            swiped = direction
            screen = "الشاشة بعد التمرير"
            return true
        }
    }

    @Test
    fun agent_loop_routes_directional_swipe_to_ui_controller() {
        val ui = FakeUi()
        var decisions = 0
        val model = object : ModelClient {
            override fun decide(system: String, user: String): String {
                decisions++
                return if (decisions == 1) {
                    """{"action":"swipe","text":"up","why":"المحتوى المطلوب أسفل الشاشة"}"""
                } else {
                    """{"action":"done","why":"تم الوصول للمحتوى"}"""
                }
            }
        }

        AgentLoop(model, ui, maxSteps = 2, settleMs = 0)
            .run("مرر الشاشة لأعلى للوصول للمحتوى") {}

        assertEquals("up", ui.swiped)
        assertEquals(2, decisions)
    }
}
