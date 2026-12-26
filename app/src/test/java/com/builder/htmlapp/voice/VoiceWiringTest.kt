package com.builder.htmlapp.voice

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * الشات بقى بينادي الطبقة الصوتية فعلًا — مش بس المرادفات مكتوبة في الخريطة.
 *
 * المشكلة اللي التست ده بيقفلها (٢٦ ديسمبر): `index.html` مكنش فيه ولا نداء واحد لـ`VoiceMode`،
 * ففتحي يكتب «شغّلي السماع» في الشات ومفيش حاجة بتحصل: الخدمة مابتبدأش. مرادفات `selfmap` خريطة
 * قراية، مش تنفيذ. الفحص هنا على الصفحة الحقيقية اللي بتتشحن، مش على نسخة مكتوبة بالإيد.
 */
class VoiceWiringTest {

    private fun root(): File {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        return d
    }

    private fun read(rel: String): String = File(root(), rel).readText()

    private fun page(): String = read("ai-agent/index.html")

    /** جسم دالة في الصفحة: من أول تعريفها لحد أول قوس مقفول في أول السطر (الدوال في الصفحة top-level). */
    private fun body(src: String, decl: String): String {
        val at = src.indexOf(decl)
        assertTrue("مفيش «$decl» في الصفحة", at >= 0)
        val end = src.indexOf("\n}\n", at)
        assertTrue("قوس «$decl» مش مقفول", end > at)
        return src.substring(at, end + 3)
    }

    @Test
    fun the_page_has_a_voice_command_that_calls_the_bridge() {
        val fn = body(page(), "function nvVoiceCommand(")
        assertTrue("الصفحة مش بتسأل الجسر عن التصنيف", fn.contains("VoiceMode.command("))
        assertTrue("الصفحة مش بتنادي VoiceMode.start()", fn.contains("VoiceMode.start()"))
        assertTrue("الصفحة مش بتنادي VoiceMode.stop()", fn.contains("VoiceMode.stop()"))
        assertTrue("الإذن الناقص مش بيتطلب", fn.contains("VoiceMode.requestMic("))
        assertTrue("الصفحة مش بتقرا الحالة عشان تفرّق بين إذن ناقص وخدمة اترفضت", fn.contains("VoiceMode.status("))
    }

    @Test
    fun the_two_replies_he_asked_for_are_the_ones_in_the_page() {
        val src = page()
        assertTrue("رد التشغيل مش «السماع شغال»", src.contains("say:'السماع شغال'"))
        assertTrue("رد الإيقاف مش «السماع وقف»", src.contains("say:'السماع وقف'"))
        assertTrue("الإذن الناقص مش بيتقال", src.contains("محتاجة إذن المايك"))
    }

    @Test
    fun the_command_runs_before_the_model_in_send() {
        val send = body(page(), "async function send(source){")
        val call = send.indexOf("nvVoiceCommand(_t)")
        assertTrue("send() مش بينادي أمر السماع", call >= 0)
        val repair = send.indexOf("nvSelfRepair")
        assertTrue("أمر السماع متأخر عن مسار الموديل", repair < 0 || call < repair)
        /* الرسالة اللي اتقرت أمر بتتسجل زي أي رسالة، ومابتكملش للموديل. */
        val branch = send.substring(call, minOf(send.length, call + 800))
        assertTrue("الرسالة مش بتتعرض في الشات", branch.contains("addMsg('me',_t)"))
        assertTrue("الرد مش بيظهر في الشات", branch.contains("addMsg('bot',_vc.say)"))
        assertTrue("الفرع مش بيرجع قبل الموديل", branch.contains("return;"))
    }

    @Test
    fun an_older_apk_without_the_bridge_does_not_swallow_the_message() {
        val fn = body(page(), "function nvVoiceCommand(")
        assertTrue(
            "من غير فحص وجود الدالة، رسالة الشات بتتبلع في نسخة قديمة من الـAPK",
            fn.contains("typeof VoiceMode.command!=='function'")
        )
        assertTrue("غير start/stop لازم يرجّع null ويكمّل للموديل", fn.contains("return null;"))
    }

    @Test
    fun the_bridge_exposes_exactly_what_the_page_calls() {
        val bridge = read("app/src/main/java/com/builder/htmlapp/voice/VoiceBridge.kt")
        for (m in listOf("command", "start", "stop", "requestMic", "status")) {
            assertTrue("الجسر مالوش @JavascriptInterface fun $m", Regex("@JavascriptInterface fun " + m + "\\s*\\(").containsMatchIn(bridge))
        }
        assertTrue("MainActivity مش مسجّل الجسر باسم VoiceMode", read("app/src/main/java/com/builder/htmlapp/MainActivity.java").contains("\"VoiceMode\""))
    }
}
