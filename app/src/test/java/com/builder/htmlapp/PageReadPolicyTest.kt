package com.builder.htmlapp

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * قراية صفحة من أي موقع: الحد الأمني اللي بيتغيّر هنا، والقفل اللي لازم يفضل.
 *
 * [MainActivity.fetchUrl] بيقف على قايمة مضيفين مقفولة (واجهات وموديلات) — وده اللي خلّى «افتح
 * الصفحة دي» ترد «مضيف ممنوع» على أي موقع عادي. الجسر الجديد `readPage` بيفتح القراية لأي مضيف،
 * وفي المقابل لازم:
 *   · يعدي على البوابة بفعل `read_page` (سؤال أول مرة لكل مضيف) — مش قراية سرية.
 *   · يفضل قراية بس: https، GET، من غير هيدر أو جسم من الصفحة.
 *   · `fetchUrl` وقايمته ما يتلمسوش: التوسيع حصل في جسر منفصل، مش بتخفيف القفل القديم.
 *
 * زي [RemotePolicyTest]، المصدر هو العقد: تعديل بيفتح الباب بيفشل هنا قبل ما ينزل.
 */
class PageReadPolicyTest {

    private fun source(): String {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/java/com/builder/htmlapp/MainActivity.java").isFile }
        requireNotNull(root) { "repo root not found from " + File("").absolutePath }
        return File(root, "app/src/main/java/com/builder/htmlapp/MainActivity.java").readText()
    }

    /**
     * الكود من غير تعليقات.
     *
     * السبب: تست «fetchUrl ما اتوسّعش» كان بيقرا منطقة فيها تعليق بيشرح الجسر الجديد وبيسمّي
     * `read_page` جواه، فكان بيفشل على شرح مش على كود. الشرط الصح إننا نمنع نداء حقيقي، والتعليق
     * مش نداء. وبنشيلهم هنا في التست مش من الملف المحمي — الملف المحمي ما يتلمسش عشان تعليق.
     */
    private fun stripComments(text: String): String =
        text.replace(Regex("/\\*[\\s\\S]*?\\*/"), " ").replace(Regex("//[^\\n]*"), " ")

    private fun readPage(): String {
        val text = source()
        val start = text.indexOf("public int readPage(")
        require(start > 0) { "readPage is missing: opening any page has no bridge" }
        val end = text.indexOf("@JavascriptInterface", start)
        return text.substring(start, if (end > start) end else minOf(text.length, start + 4000))
    }

    @Test
    fun readPageGoesThroughTheGate() {
        val region = readPage()
        assertTrue("readPage does not consult the gate", region.contains("NovaGate.invoke(\"read_page\""))
        assertTrue("the gate question never reaches the page", region.contains("gatePush("))
    }

    @Test
    fun readPageIsHttpsAndReadOnly() {
        val region = readPage()
        assertTrue("readPage accepts a non-https url", region.contains("startsWith(\"https://\")"))
        assertFalse("readPage must not post a body", region.contains("setRequestMethod"))
        assertFalse("readPage must not take headers from the page", region.contains("setRequestProperty"))
    }

    @Test
    fun theOldFetchBridgeKeepsItsOwnList() {
        val code = stripComments(source())
        val start = code.indexOf("public int fetchUrl(")
        val end = code.indexOf("public int readPage(", start)
        assertTrue("fetchUrl is missing", start > 0)
        val region = code.substring(start, if (end > start) end else minOf(code.length, start + 4000))
        assertTrue("fetchUrl lost its allowlist", region.contains("remoteAllowed(hostOf(url))"))
        assertFalse("fetchUrl was widened to any host", region.contains("read_page"))
    }

    @Test
    fun theGateAsksTheFirstTimeForANewHost() {
        /* المسار مش مضمون في كل تشغيل، فبنقرا الملف من مكانه الحقيقي. */
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/java/com/builder/htmlapp/engine/NovaActions.kt").isFile }
        requireNotNull(root) { "repo root not found" }
        val kt = File(root, "app/src/main/java/com/builder/htmlapp/engine/NovaActions.kt").readText()
        assertTrue("the read_page action is missing", kt.contains("READ_PAGE"))
        assertTrue("read_page does not ask on a new host", kt.contains("askUnlessRule = true"))
        assertTrue("the ask-first rule is not enforced", kt.contains("action.askUnlessRule && decision.rule < 0"))
    }
}
