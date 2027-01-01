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

    @Test
    fun askingToDownloadAPackIsAnInstallCommand() {
        assertEquals(NativeTool.INSTALL_PACK, NativeIntent.match("نزّل مهارة أوراد"))
        assertEquals(NativeTool.INSTALL_PACK, NativeIntent.match("نزللي حزمة الأوراد"))
        assertEquals(NativeTool.INSTALL_PACK, NativeIntent.match("حمّل الثيم الجديد"))
        /* طلب تنزيل من غير اسم: بيتحسب أمر، والرد بيسأل عن الاسم. */
        assertEquals(NativeTool.INSTALL_PACK, NativeIntent.match("نزّل مهارة"))
        assertEquals("", NativeIntent.installRequest("نزّل مهارة"))
    }

    @Test
    fun thePackNameIsWhatTheUserSaid() {
        assertEquals("اوراد", NativeIntent.installRequest("نزّل مهارة أوراد"))
        assertEquals("اوراد", NativeIntent.installRequest("نزّل الحزمة بتاعة الأوراد"))
        assertEquals("ليل مداري", NativeIntent.installRequest("نزّل ثيم ليل مداري"))
        assertEquals("اوراد", NativeIntent.installRequest("نزّل مهارة الأوراد من دلوقتي"))
    }

    @Test
    fun downloadingSomethingElseIsNotAPackCommand() {
        /* فعل بلا كلمة حزمة، أو كلمة حزمة بلا فعل: الاتنين محادثة عادية. */
        assertNull(NativeIntent.match("حمّل الصفحة"))
        assertNull(NativeIntent.match("عايز أتعلم مهارة جديدة"))
        assertNull(NativeIntent.installRequest("حمّل الصفحة"))
        assertNull(NativeIntent.installRequest("عايز أتعلم مهارة جديدة"))
        assertNull(NativeIntent.installRequest(""))
    }

    /* إصلاح ٤: الأسئلة اللي فيها كلمة جهاز + سؤال حقيقي مابتتخطفش. */
    @Test
    fun aRealQuestionWithADeviceWordIsNotHijacked() {
        assertEquals(null, NativeIntent.match("البطارية بتنزل بسرعة، أعمل إيه؟"))
        assertEquals(null, NativeIntent.match("الرام بتخلص بسرعة ازاي أحلها؟"))
        assertEquals(null, NativeIntent.match("التخزين بيمتلي كل شهر، تنصحني بإيه؟"))
    }

    @Test
    fun aShortDeviceQuestionIsStillAnsweredDirectly() {
        assertEquals(NativeTool.BATTERY, NativeIntent.match("البطارية كام؟"))
        assertEquals(NativeTool.TIME, NativeIntent.match("الساعة كام؟"))
        assertEquals(NativeTool.RAM, NativeIntent.match("الرام كام؟"))
    }

    @Test
    fun aLongQuestionIsLeftToTheModel() {
        assertEquals(null, NativeIntent.match("البطارية كام والناس اللي في الشغل بيقولوا إن الموبايل بيسخن جدا لما بشحنه طول الليل؟"))
    }
}
