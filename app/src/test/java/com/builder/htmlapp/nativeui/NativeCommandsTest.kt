package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** «فا يتكلم ونوفا تنفّذ»: الكلام العادي بيروح لأداة، والسؤال بيروح للموديل. */
class NativeCommandsTest {

    @Test
    fun openingAnAppBecomesTheOpenAppTool() {
        assertEquals("open_app", NativeCommands.parse("افتح واتساب")?.id)
        assertEquals("واتساب", NativeCommands.parse("افتح واتساب")?.args?.get("app"))
        assertEquals("يوتيوب", NativeCommands.parse("افتح تطبيق يوتيوب")?.args?.get("app"))
        assertEquals("open_app", NativeCommands.parse("open whatsapp")?.id)
    }

    @Test
    fun theFlashlightGoesBothWays() {
        val on = NativeCommands.parse("شغّل الفلاشة")
        assertEquals("flashlight", on?.id)
        assertEquals("on", on?.args?.get("on"))
        assertEquals("off", NativeCommands.parse("طفي الفلاشة")?.args?.get("on"))
        assertEquals("off", NativeCommands.parse("اقفل الكشاف")?.args?.get("on"))
    }

    @Test
    fun remindersUnderstandTheDurationsHeUses() {
        val a = NativeCommands.parse("فكرني بعد 10 دقايق أشرب مياه")
        assertEquals("schedule_reminder", a?.id)
        assertEquals("600", a?.args?.get("seconds"))
        assertTrue(a!!.args["title"]!!.contains("أشرب"))

        assertEquals("1800", NativeCommands.parse("فكرني بعد نص ساعة")?.args?.get("seconds"))
        assertEquals("7200", NativeCommands.parse("ذكرني بعد ساعتين")?.args?.get("seconds"))
        assertEquals("30", NativeCommands.parse("فكرني بعد 30 ثانية")?.args?.get("seconds"))
    }

    @Test
    fun musicSpeechRateAndCameraAreRouted() {
        assertEquals("play_music", NativeCommands.parse("شغل أغنية فيروز")?.id)
        assertEquals("فيروز", NativeCommands.parse("شغل أغنية فيروز")?.args?.get("query"))
        assertEquals("stop_music", NativeCommands.parse("وقف الموسيقى")?.id)
        assertEquals("set_speech_rate", NativeCommands.parse("سرّع صوتك شوية")?.id)
        assertEquals("take_photo", NativeCommands.parse("افتح الكاميرا")?.id)
        assertEquals("last_photo", NativeCommands.parse("إيه آخر صورة")?.id)
    }

    @Test
    fun notesAndRecallWork() {
        assertEquals("save_note", NativeCommands.parse("احفظ ملاحظة اشتري لبن")?.id)
        assertEquals("اشتري لبن", NativeCommands.parse("احفظ ملاحظة اشتري لبن")?.args?.get("text"))
        assertEquals("recall", NativeCommands.parse("افتكر القهوة")?.id)
    }

    @Test
    fun adviceQuestionsAreNotCommands() {
        assertNull(NativeCommands.parse("البطارية بتنزل بسرعة، أعمل إيه؟"))
        assertNull(NativeCommands.parse("ازاي أشغل الفلاشة؟"))
        assertNull(NativeCommands.parse("انت فاكر إننا اتكلمنا امتى؟"))
    }

    @Test
    fun ordinaryTalkIsNotACommand() {
        assertNull(NativeCommands.parse("الجو النهاردة حلو"))
        assertNull(NativeCommands.parse(""))
        assertNull(NativeCommands.parse("   "))
    }

    @Test
    fun aLinkIsOnlyOpenedWhenThereIsARealUrl() {
        assertEquals("open_link", NativeCommands.parse("افتح اللينك https://example.com/x")?.id)
        assertEquals("https://example.com/x", NativeCommands.parse("افتح اللينك https://example.com/x")?.args?.get("url"))
        assertNull(NativeCommands.parse("افتح اللينك"))
    }
}
