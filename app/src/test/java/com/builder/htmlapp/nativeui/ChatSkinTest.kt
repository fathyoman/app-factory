package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * الشات الأصلي بيلبس نفس أرقام الصفحة، والأرقام دي متقروءة منها لا من الذاكرة.
 *
 * العيب اللي بيمنعه: «قرّب الشكل» بتتحوّل بسرعة لزوق شخصي، وبعدها الشكل بيبعد عن اللي فا عارفه
 * من غير ما حد ياخد باله. التست ده بيقرا `ai-agent/index.html` ويقارن — لو الصفحة اتغيّرت،
 * اللي بيقع هو الشات الأصلي، مش هو.
 */
class ChatSkinTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun page(): String = File(repoRoot(), "ai-agent/index.html").readText()

    /** أول لون hex جوه المقطع اللي بنحدده. */
    private fun color(fragment: String): Int {
        val i = page().indexOf(fragment)
        assertTrue("المقطع مش موجود في الصفحة: " + fragment, i >= 0)
        val m = Regex("#([0-9a-fA-F]{6})").find(page().substring(i, i + fragment.length + 200))
        assertTrue("مفيش لون جوه: " + fragment, m != null)
        return (0xFF000000.toInt()) or m!!.groupValues[1].toInt(16)
    }

    @Test
    fun theBackgroundAndTheInkAreThePages() {
        assertEquals(color("body{background:#131314"), ChatSkin.BG)
        assertEquals(color("body{background:#131314"), 0xFF131314.toInt())
    }

    @Test
    fun hisBubbleIsThePages() {
        val me = page().substring(page().indexOf(".me{background:#282a2c"))
        assertTrue("خلفية فقاعته", me.contains("#282a2c"))
        assertEquals(color(".me{background:#282a2c"), ChatSkin.MINE_BG)
        assertTrue("أقصى عرض ٨٢٪", me.contains("max-width:82%"))
        assertTrue("حشو ١٠/١٦", me.contains("padding:10px 16px"))
        assertEquals(0.82f, ChatSkin.MINE_MAX, 0.001f)
    }

    @Test
    fun theNovaReplyHasNoBubbleAtAll() {
        val bot = page().substring(page().indexOf(".bot{background:transparent"))
        assertTrue("رد نوفا من غير خلفية", bot.startsWith(".bot{background:transparent"))
        assertTrue("وحشو ٦/٢", bot.contains("padding:6px 2px"))
        assertEquals(6, ChatSkin.NOVA_PAD_V)
        assertEquals(2, ChatSkin.NOVA_PAD_H)
    }

    @Test
    fun theBubbleTypeAndRadiusAreThePages() {
        val msg = page().substring(page().indexOf(".msg{max-width:100%;font-size:16px"))
        assertTrue("حجم ١٦", msg.contains("font-size:16px"))
        assertTrue("سطر ١٫٧٥", msg.contains("line-height:1.75"))
        assertTrue("زوايا ٢٠", msg.contains("border-radius:20px"))
        assertEquals(16f, ChatSkin.BUBBLE_FONT, 0.001f)
        assertEquals(1.75f, ChatSkin.BUBBLE_LINE, 0.001f)
        assertEquals(20f, ChatSkin.BUBBLE_RADIUS, 0.001f)
    }

    @Test
    fun theChatPaddingIsThePages() {
        assertTrue(page().contains("#chat{padding:64px 16px 8px}"))
        assertEquals(64, ChatSkin.CHAT_PAD_TOP)
        assertEquals(16, ChatSkin.CHAT_PAD_SIDE)
        assertEquals(8, ChatSkin.CHAT_PAD_BOTTOM)
    }

    @Test
    fun theInputBarIsOneRoundedPillWithThePagesColours() {
        assertTrue(page().contains("#inputRow{background:#1e1f20;border-radius:28px"))
        assertEquals(color("#inputRow{background:#1e1f20"), ChatSkin.BAR_BG)
        assertEquals(28f, ChatSkin.BAR_RADIUS, 0.001f)
        assertTrue("المسافات ٦/١٠/١٠", page().contains("margin:6px 10px 10px"))
        assertEquals(6, ChatSkin.BAR_MARGIN_TOP)
        assertEquals(10, ChatSkin.BAR_MARGIN_SIDE)
        assertEquals(10, ChatSkin.BAR_MARGIN_BOTTOM)
        assertEquals(color("#inputRow button,header button{color:#c4c7c5"), ChatSkin.ICON_INK)
    }

    @Test
    fun theSendButtonIsThePagesGradient() {
        val send = page().substring(page().indexOf("#sendBtn{background:linear-gradient(135deg,#4f8cff,#a56bff"))
        assertTrue(send.contains("#4f8cff"))
        assertTrue(send.contains("#a56bff"))
        assertEquals(0xFF4F8CFF.toInt(), ChatSkin.SEND_FROM)
        assertEquals(0xFFA56BFF.toInt(), ChatSkin.SEND_TO)
        assertTrue("٤٨px", page().contains("#inputRow #sendBtn{width:48px!important;height:48px!important"))
        assertEquals(48, ChatSkin.SEND_SIZE)
    }

    @Test
    fun theOnStatesAreThePages() {
        assertTrue(page().contains("#inputRow button.on{background:#2a3a6b!important;color:#8ab4f8!important}"))
        assertEquals(0xFF2A3A6B.toInt(), ChatSkin.ON_BG)
        assertEquals(0xFF8AB4F8.toInt(), ChatSkin.ON_INK)
        assertTrue(page().contains("#inputRow #micBtn.on{background:#5c2b2b!important;color:#f28b82!important}"))
        assertEquals(0xFF5C2B2B.toInt(), ChatSkin.MIC_ON_BG)
        assertEquals(0xFFF28B82.toInt(), ChatSkin.MIC_ON_INK)
        assertTrue(page().contains("#inputRow #offChatBtn.on{background:#b91c1c!important"))
        assertEquals(0xFFB91C1C.toInt(), ChatSkin.OFF_ON_BG)
    }

    @Test
    fun theButtonsAreInThePagesOrder() {
        val row = page().substring(page().indexOf("<div id=\"inputRow\">"))
        val end = row.indexOf("</div></div>")
        assertTrue("صف الكتابة ملوش آخر", end > 0)
        val html = row.substring(0, end)
        val ids = listOf(
            "model" to "nvModelPill", "offline" to "offChatBtn", "see" to "seeBtn",
            "input" to "id=\"input\"", "attach" to "attachBtn", "camera" to "camBtn",
            "study" to "studyBtn", "mic" to "micBtn", "send" to "sendBtn"
        )
        assertEquals("نفس الترتيب اللي في الكود", ids.map { it.first }, ChatSkin.ROW)
        var last = -1
        for ((_, needle) in ids) {
            val at = html.indexOf(needle)
            assertTrue("الزرار مش موجود في الصفحة: " + needle, at >= 0)
            assertTrue("الترتيب اتغيّر عند " + needle, at > last)
            last = at
        }
    }
}
