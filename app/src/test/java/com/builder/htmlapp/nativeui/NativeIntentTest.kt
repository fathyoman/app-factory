package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** مين بيطلب أداة ومين بيقول كلام عادي — بالكلام المصري اللي فا بيستخدمه. */
class NativeIntentTest {

    @Test
    fun theClockIsATool() {
        assertEquals(NativeTool.TIME, NativeIntent.match("الساعة كام؟"))
        assertEquals(NativeTool.TIME, NativeIntent.match("الوقت دلوقتي كام؟"))
        assertEquals(NativeTool.TIME, NativeIntent.match("النهارده كام"))
    }

    @Test
    fun theBatteryIsATool() {
        assertEquals(NativeTool.BATTERY, NativeIntent.match("البطارية فيها كام؟"))
        assertEquals(NativeTool.BATTERY, NativeIntent.match("بتشحن؟"))
    }

    @Test
    fun spaceAndRamAreTools() {
        assertEquals(NativeTool.STORAGE, NativeIntent.match("فاضل مساحة قد إيه؟"))
        assertEquals(NativeTool.RAM, NativeIntent.match("الرام الفاضية كام"))
    }

    @Test
    fun statusIsAToolAndWinsOverRam() {
        assertEquals(NativeTool.STATUS, NativeIntent.match("الصوت شغال؟"))
        assertEquals(NativeTool.STATUS, NativeIntent.match("حالتك إيه"))
    }

    @Test
    fun askingWhatIRememberIsTheMemoryTool() {
        assertEquals(NativeTool.MEMORY, NativeIntent.match("فاكر لما قلتلك على المشروع؟"))
        assertEquals(NativeTool.MEMORY, NativeIntent.match("افتكر كلامنا امبارح؟"))
    }

    /** العيب اللي المراجعة مسكتته: «فاكر» جوه جملة عادية كانت بتحوّل الدور لتفريغ ذاكرة. */
    @Test
    fun rememberingInsideASentenceIsNotAMemoryRequest() {
        assertNull(NativeIntent.match("انت فاكر إننا اتكلمنا في المشروع امبارح"))
        assertNull(NativeIntent.match("الوقت ضايع وأنا لسه بادئ"))
        assertNull(NativeIntent.match("البطارية خلصت وأنا بره"))
    }

    @Test
    fun normalTalkIsNotATool() {
        assertNull(NativeIntent.match("إزيك يا نوفا"))
        assertNull(NativeIntent.match("احكيلي حكاية"))
        assertNull(NativeIntent.match("ساعدني أفكر في المشروع"))
        assertNull(NativeIntent.match(""))
    }

    @Test
    fun aLongMessageIsConversationEvenIfItMentionsAClock() {
        val long = "كنت بقول إن الساعة بقت late وانا لسه شغال على المشروع وعايز أرتب الأولويات " +
            "وأشوف إيه اللي مهم النهارده وأبدأ فيه من غير ما أتوه"
        assertNull(NativeIntent.match(long))
    }

    @Test
    fun lettersAreNormalised() {
        assertEquals("الساعه", NativeIntent.norm("السَّاعَة"))
        assertEquals("مساحه", NativeIntent.norm("مساحة"))
        assertEquals("علي", NativeIntent.norm("على"))
    }

    @Test
    fun arabicDigitsAreNotLetters() {
        assertEquals(NativeTool.TIME, NativeIntent.match("الساعة ١٢ كام"))
    }
}
