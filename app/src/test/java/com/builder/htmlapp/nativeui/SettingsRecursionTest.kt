package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * حارس على عيب التكرار: مسار الفشل في الإعدادات كان بينادي note() اللي بينادي render()
 * اللي بيرجع لنفس الـcatch — StackOverflow على خيط الواجهة.
 */
class SettingsRecursionTest {

    @Test
    fun theFailurePathDoesNotCallNote() {
        val f = File("app/src/main/java/com/builder/htmlapp/nativeui/SettingsScreen.kt")
        if (!f.exists()) return
        val src = f.readText()
        val catchBlock = src.substringAfter("val snap = try {").substringBefore("if (snap == last)")
        /* note() نفسها مش داخلة في المقطع ده، فبنقيس النداء مش الكلمة. */
        assertTrue("مسار الفشل ممنوع ينادي note()", !catchBlock.contains("note(\""))
        assertTrue("مسار الفشل بيكتب السطر بس", catchBlock.contains("showLine("))
        assertTrue("showLine موجودة", src.contains("private fun showLine("))
    }
}
