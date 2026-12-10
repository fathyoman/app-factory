package com.builder.htmlapp.engine

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** JVM boundary tests. Source check is not an Android runtime wiring test. */
class DslModelPrivacyBoundaryTest {
    private class PasswordNode : DslNode {
        override val packageName = "com.example.notes"
        override val className = "android.widget.EditText"
        override val text = "fixture-body-value"
        override val contentDescription = "fixture-description-value"
        override val hint = "fixture-hint-value"
        override val isPassword = true
        override val isVisible = true
        override val clickable = true
        override val editable = true
        override val scrollable = false
        override val checked = false
        override val enabled = true
        override val left = 0
        override val top = 0
        override val right = 100
        override val bottom = 50
        override val childCount = 0
        override fun child(index: Int): DslNode? = null
    }

    private open class Ui : AgentLoop.UiController {
        var screenReads = 0
        override fun screenText(): String {
            screenReads++
            return ScreenDsl.render(PasswordNode(), 1080, 1920).text
        }
        override fun tap(index: Int) = false
        override fun type(text: String) = false
        override fun scroll() = false
        override fun back() = false
        override fun home() = false
        override fun openApp(name: String) = false
    }

    @Test fun renderedPasswordFieldsAreMaskedAndNeverReachTheModelAtAll() {
        var captured = ""
        val client = object : ModelClient {
            override fun decide(system: String, user: String): String {
                captured = user
                return "{\"action\":\"done\"}"
            }
        }
        val ui = Ui()
        val result = AgentLoop(client, ui, 1, 0L).run("open notes") { }
        /* The renderer still masks everything secret-looking, which is what this test has always
           protected, and the loop now stops on the field before any of it is sent anywhere. */
        val rendered = ScreenDsl.render(PasswordNode(), 1080, 1920).text
        assertTrue(rendered.contains(ScreenDsl.MASK))
        assertFalse(rendered.contains("fixture-body-value"))
        assertFalse(rendered.contains("fixture-description-value"))
        assertFalse(rendered.contains("fixture-hint-value"))
        assertEquals("the model is not asked anything about a screen with a secret field", "", captured)
        assertTrue("the loop stops and says why: " + result, result.startsWith("وقفت"))
        assertEquals(1, ui.screenReads)
    }

    @Test fun moneyTaskRefusesBeforeAnyScreenReadOrModelCall() {
        var modelCalls = 0
        val client = object : ModelClient {
            override fun decide(system: String, user: String): String { modelCalls++; error("must not call") }
        }
        val ui = Ui()
        val result = AgentLoop(client, ui, 1, 0L).run("pay the bank invoice") { }
        assertEquals(RiskGate.MONEY_REFUSAL, result)
        assertEquals(0, ui.screenReads)
        assertEquals(0, modelCalls)
    }

    @Test fun productionScreenReaderReferencesDslInsteadOfLegacyWalk() {
        val source = listOf("src/main/java/com/builder/htmlapp/NovaAccessibilityService.java",
            "app/src/main/java/com/builder/htmlapp/NovaAccessibilityService.java").map { File(it) }.firstOrNull { it.isFile }
        assertNotNull("production service source missing", source)
        val text = source!!.readText()
        assertTrue("production service must call DSL renderer", text.contains("ScreenDsl") && text.contains(".render("))
        assertFalse("legacy screen walk must not remain the active path", text.contains("walk(root, sb, 0)"))
    }
    @Test fun knownMoneyPackageContentIsBlockedBeforeRenderingOrModelPrompt() {
        val pkg = "com.example.bank"
        val allowed = AppPolicy.parse(pkg)
        var rendered = false
        var captured = ""
        val ui = object : Ui() {
            override fun screenText(): String {
                if (!AppPolicy.isAllowed(allowed, pkg)) return "app not allowed"
                rendered = true
                return "fixture-money-screen-content"
            }
        }
        val client = object : ModelClient {
            override fun decide(system: String, user: String): String {
                captured = user
                return "{\"action\":\"done\"}"
            }
        }
        AgentLoop(client, ui, 1, 0L).run("open notes") { }
        assertFalse(rendered)
        assertFalse(captured.contains("fixture-money-screen-content"))
    }
}
