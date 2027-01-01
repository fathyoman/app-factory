package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * حارس على الافتراضي: الأدوات لازم توصل للموديل من غير ما حد يفتح مفتاح.
 * على ١٤٧٠ كان المفتاح مقفول، فالموديل شاف ١١ أداة من ٩٠ — ده اللي فا شافه بعينه.
 */
class NativeToolDefaultsTest {

    @Test
    fun theToolSwitchesDefaultToOn() {
        val f = File("app/src/main/java/com/builder/htmlapp/nativeui/NativeUiFlag.kt")
        if (!f.exists()) return
        val src = f.readText()
        /* الافتراضي في getBoolean بيبقى true للاتنين */
        assertTrue("store لازم يبقى مفتوح افتراضيًا", src.contains("getBoolean(KEY_STORE, true)"))
        assertTrue("tool loop لازم يبقى مفتوح افتراضيًا", src.contains("getBoolean(KEY_TOOL_LOOP, true)"))
        assertTrue("مفيش افتراضي مقفول فاضل", !src.contains("getBoolean(KEY_STORE, false)"))
    }
}
