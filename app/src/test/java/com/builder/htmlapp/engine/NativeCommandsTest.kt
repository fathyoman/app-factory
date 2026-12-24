package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * والتطبيق مقفول: الأداة الأصلية بتعدي على البوابة، وأداة الصفحة بتترفض بصراحة.
 *
 * اللي بيتأكد هنا: القرار نفسه (مين أصلي ومين لأ) والكلام اللي بيوصل لفتحي — مفيش تعليق ومفيش
 * ادعاء تنفيذ. اللي مش هنا: التنفيذ الفعلي على الجهاز (بيتقاس على التليفون).
 */
class NativeCommandsTest {

    @Test
    fun onlyTheToolsWithANativeBodyAreNative() {
        assertTrue(NativeCommands.isNative("open"))
        assertTrue(NativeCommands.isNative("  OPEN "))
        assertFalse("أمر جسمه في الصفحة اتحسب أصلي", NativeCommands.isNative("ocr"))
        assertFalse(NativeCommands.isNative("agent"))
        assertFalse(NativeCommands.isNative("tool"))
    }

    @Test
    fun everyNativeToolHasARealGateIdFromTheCatalog() {
        val ids = NovaCatalog.all.map { it.id }.toSet()
        for (verb in NativeCommands.GATED.keys) {
            val id = NativeCommands.gateId(verb)
            assertTrue("أمر أصلي من غير مُعرِّف: " + verb, id != null)
            assertTrue("مُعرِّف مش في الكتالوج: " + id, ids.contains(id))
        }
    }

    @Test
    fun aPageToolSaysTheAppMustBeOpenAndNamesItself() {
        val msg = NativeCommands.needsApp("ocr")
        assertTrue(msg, msg.contains("محتاج التطبيق مفتوح"))
        assertTrue(msg, msg.contains("ocr"))
        assertTrue(msg, msg.contains("مفيش حاجة اتنفذت"))
        assertTrue("الرسالة مش بتقول إيه اللي شغال", msg.contains("open"))
    }

    @Test
    fun anUnknownVerbIsAlsoTreatedAsNotNative() {
        assertFalse(NativeCommands.isNative("delete_everything"))
        assertNull(NativeCommands.gateId("delete_everything"))
        assertEquals("open", NativeCommands.GATED.keys.first())
    }
}
