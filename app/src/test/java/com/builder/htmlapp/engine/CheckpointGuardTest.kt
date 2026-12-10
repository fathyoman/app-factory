package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A screen that is waiting for the person stops the loop by itself.
 *
 * The prompt asks the model not to type a password, which is a promise. A captcha, a two-factor code
 * or an identity check cannot be passed by the agent at all, so the loop reads the screen it is about
 * to act on and stops there, whatever the model would have answered.
 */
class CheckpointGuardTest {

    private class Model(private val replies: List<String>) : ModelClient {
        var calls = 0
        override fun decide(system: String, user: String): String = replies[minOf(calls++, replies.size - 1)]
    }

    private class Ui(private val screens: List<String>) : AgentLoop.UiController {
        var taps = 0
        private var i = 0
        override fun screenText(): String = screens[minOf(i++, screens.size - 1)]
        override fun tap(index: Int): Boolean { taps++; return true }
        override fun type(text: String) = true
        override fun scroll() = true
        override fun back() = true
        override fun home() = true
        override fun openApp(name: String) = true
    }

    private fun tapAt(index: Int) = "{\"action\":\"tap\",\"index\":$index,\"text\":null,\"why\":\"x\"}"

    @Test
    fun a_two_factor_screen_stops_the_loop_before_the_model_is_asked() {
        val m = Model(listOf(tapAt(0)))
        val ui = Ui(listOf("foreground: com.bank\n[0] EditText \"رمز التحقق\"\n[1] Button \"تأكيد\"\n"))
        val result = AgentLoop(m, ui, 6, 0L).run("افتح التطبيق") { }
        assertEquals("the model never decided anything", 0, m.calls)
        assertEquals(0, ui.taps)
        assertTrue(result, result.startsWith("وقفت"))
        assertTrue("it says what the screen wants: " + result, result.contains("كود تحقق"))
    }

    @Test
    fun a_screen_that_turns_into_a_checkpoint_after_an_action_stops_there() {
        val m = Model(listOf(tapAt(0), tapAt(1)))
        val ui = Ui(listOf(
            "foreground: com.app\n[0] Button \"دخول\"\n",
            "foreground: com.app\n[0] Text \"I'm not a robot\"\n[1] Button \"تحقق\"\n"
        ))
        val result = AgentLoop(m, ui, 6, 0L).run("افتح التطبيق") { }
        assertEquals("the press happened, then the loop stopped", 1, ui.taps)
        assertTrue(result, result.contains("روبوت"))
    }

    @Test
    fun a_normal_screen_is_not_a_checkpoint() {
        assertNull(CheckpointGuard.check("foreground: com.shop\n[0] Button \"رجوع\"\n[1] Text \"السعر 100\"\n"))
        assertNull(CheckpointGuard.check(""))
    }

    @Test
    fun each_kind_is_recognised_by_name() {
        val cases = mapOf(
            "two_factor" to "Two-factor authentication is on",
            "captcha" to "اكتب الكابتشا اللي تحت",
            "unusual_activity" to "We noticed unusual activity on your account",
            "identity" to "Please confirm your identity to continue",
            "account_locked" to "Your account is locked",
            "pin" to "أدخل الرقم السري",
            "recovery_code" to "Enter your recovery code",
            "sign_in_again" to "Please sign in again",
            "otp" to "We sent an OTP to your phone",
            "robot" to "I'm not a robot"
        )
        for ((kind, screen) in cases) {
            val hit = CheckpointGuard.check(screen)
            assertEquals("$kind in: $screen", kind, hit?.kind)
        }
    }

    @Test
    fun a_masked_field_is_a_checkpoint() {
        val hit = CheckpointGuard.check("foreground: com.bank\n[2] EditText \"${ScreenDsl.MASK}\"\n")
        assertEquals("secret_field", hit?.kind)
    }

    @Test
    fun a_password_field_rendered_by_the_dsl_is_a_checkpoint() {
        val node = object : DslNode {
            override val packageName = "com.bank"
            override val className = "android.widget.EditText"
            override val text: String? = null
            override val contentDescription: String? = null
            override val hint: String? = "كلمة المرور"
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
        val rendered = ScreenDsl.render(node, 1080, 2400)
        assertEquals("the model sees a mask, and the loop sees the same thing",
            "secret_field", CheckpointGuard.check(rendered.text)?.kind)
    }
}
