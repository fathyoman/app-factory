package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** الخريطة لازم تعكس اللي متسجل فعلًا، وتقول المقفول بالاسم بدل ما تسيبه. */
class NativeSelfMapTest {

    private val groups = listOf(
        "قراءة" to listOf("time", "battery"),
        "مخزن" to listOf("save_note", "add_task"),
        "ملفات" to emptyList(),
        "جهاز" to listOf("copy_text")
    )

    @Test
    fun theMapCountsWhatIsActuallyThere() {
        val text = NativeSelfMap.render(groups)
        assertTrue(text.contains("الأدوات الشغالة دلوقتي (5)"))
        assertTrue(text.contains("قراءة (2): time، battery"))
        assertTrue(text.contains("مخزن (2)"))
        assertTrue(text.contains("جهاز (1)"))
    }

    @Test
    fun anEmptyGroupIsNamedAsClosedNotHidden() {
        val text = NativeSelfMap.render(groups)
        assertTrue("المقفول لازم يتقال", text.contains("مقفول: ملفات"))
        assertTrue("المقفول مايتعدّش", !text.contains("ملفات (0)"))
    }

    @Test
    fun everythingClosedSaysSoPlainly() {
        val text = NativeSelfMap.render(listOf("قراءة" to emptyList(), "مخزن" to emptyList()))
        assertTrue(text.contains("مفيش أدوات متسجلة"))
    }

    @Test
    fun theToolIsOffWithTheFlag() {
        assertEquals(0, NativeSelfMap.ids(false) { groups }.size)
        assertEquals(listOf("selfmap"), NativeSelfMap.ids(true) { groups })
    }

    @Test
    fun aBrokenSupplierIsAFailureNotAnEmptyMap() {
        val tool = NativeSelfMap.build(true) { throw IllegalStateException("boom") }.first()
        val (ok, text) = tool.execute(emptyMap())
        assertTrue(!ok)
        assertTrue(text.contains("مش هأدّعي"))
    }
}
