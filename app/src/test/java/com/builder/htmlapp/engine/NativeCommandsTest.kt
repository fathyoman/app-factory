package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * والتطبيق مقفول: الأداة الأصلية بتشتغل، وأداة الصفحة بتترفض بصراحة.
 *
 * اللي بيتأكد هنا: التصنيف نفسه (مين جسمه أصلي ومين جسمه في الصفحة)، وكلام الرفض اللي بيوصل
 * لفتحي — مفيش تعليق ومفيش ادعاء تنفيذ. اللي مش هنا: التنفيذ الفعلي على الجهاز.
 */
class NativeCommandsTest {

    @Test
    fun theOnlyPageBodiedToolIsWeb() {
        assertEquals(setOf("web"), NativeCommands.PAGE_BODIED)
        assertTrue(NativeCommands.isPageBody("web"))
        assertTrue(NativeCommands.isPageBody("  WEB "))
        assertFalse(NativeCommands.isPageBody("open"))
    }

    @Test
    fun everyNativeVerbIsNativeAndNothingPageBodiedIs() {
        for (verb in NativeCommands.NATIVE) {
            assertTrue("اتصنّف مش أصلي: " + verb, NativeCommands.isNative(verb))
        }
        assertFalse(NativeCommands.isNative("web"))
        assertFalse(NativeCommands.isNative("delete_everything"))
        assertTrue("open ضاعت من الأصلي", NativeCommands.isNative("open"))
        assertTrue("status ضاعت من الأصلي", NativeCommands.isNative("status"))
    }

    @Test
    fun everyGatedToolHasARealIdFromTheCatalog() {
        val ids = NovaCatalog.all.map { it.id }.toSet()
        for ((verb, id) in NativeCommands.GATED) {
            assertTrue("أمر على البوابة مش أصلي: " + verb, NativeCommands.isNative(verb))
            assertTrue("مُعرِّف مش في الكتالوج: " + id, ids.contains(id))
            assertEquals(id, NativeCommands.gateId(verb))
        }
        assertEquals(NovaCatalog.OPEN_APP, NativeCommands.gateId("open"))
        assertNull(NativeCommands.gateId("status"))
    }

    @Test
    fun aPageToolSaysTheAppMustBeOpenAndNamesItself() {
        val msg = NativeCommands.needsApp("web")
        assertTrue(msg, msg.contains("محتاج التطبيق مفتوح"))
        assertTrue(msg, msg.contains("web"))
        assertTrue(msg, msg.contains("مفيش حاجة اتنفذت"))
        assertTrue("الرسالة مش بتقول إيه اللي شغال", msg.contains("open"))
        assertTrue(msg, msg.contains("status"))
    }
}
