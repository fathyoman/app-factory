package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * المكتبة في الشل: زر، ورجوع، وقارئ مباشر من غير جسر.
 *
 * العيوب اللي بيمنعها: زر مش موجود في الهيدر فالشاشة مالهاش طريق؛ وزر بيفضل مقفول بعد أول دوسة
 * زي ما حصل مع «الحزم»؛ ورجوع من كتاب بيقفل الشاشة كلها بدل ما يرجّع للقايمة؛ والشاشة بتقرا من
 * جسر الجافاسكريبت اللي مش موجود في مسار الشل، فتفضل فاضية.
 */
class LibraryWiringTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    private val shell = "app/src/main/java/com/builder/htmlapp/nativeui/NativeShellActivity.kt"
    private val screen = "app/src/main/java/com/builder/htmlapp/nativeui/LibraryScreen.kt"

    @Test
    fun theShellHasALibraryTabThatStaysUsable() {
        val src = read(shell)
        assertTrue("زر المكتبة لازم يكون في الهيدر", src.contains("libraryBtn.text = \"المكتبة\""))
        assertTrue("ودوسة الزر تفتح الشاشة", src.contains("libraryBtn.setOnClickListener { showLibrary() }"))
        assertTrue("والشاشة بتتبني من مكان واحد", src.contains("private fun showLibrary()"))
        assertTrue("وزر مايقفلش على نفسه", src.contains("libraryBtn.isEnabled = next !== library"))
        assertTrue("وبتتفك مع الشل", src.contains("library?.destroy()"))
    }

    @Test
    fun backFromABookGoesToTheListBeforeLeaving() {
        val src = read(shell)
        val back = src.substringAfter("override fun onBackPressed()").substringBefore("override fun onRequestPermissionsResult")
        assertTrue("الشاشة بتاخد الرجوع الأول", back.contains("cur.onBack()"))
        val screenSrc = read(screen)
        val onBack = screenSrc.substringAfter("override fun onBack(): Boolean").substringBefore("private fun addNote(")
        assertTrue("جوه كتاب الرجوع للقايمة", onBack.contains("cur = null") && onBack.contains("refresh()"))
        assertTrue("ومن القايمة الشاشة بتسيب الشل", onBack.contains("return false"))
    }

    @Test
    fun theScreenReadsTheReaderDirectly() {
        val src = read(screen)
        assertTrue("قراية مباشرة من القارئ", src.contains("SufiReader.booksJson(act)"))
        assertTrue("ومن نفس المصدر للبحث جوه الكتاب", src.contains("SufiReader.findJson(act, id, query, limit)"))
        assertTrue("حالة الحزمة بتتقرا عشان الشاشة تفرّق بين «بتتجهز» و«مفيش»", src.contains("SufiPackInstaller.statusJson(act)"))
        assertFalse("مفيش جسر جافاسكريبت في مسار الشل", src.contains("Android.sufi"))
    }

    @Test
    fun theScreenKeepsThePagesSizeAndTheSearchLimit() {
        val src = read(screen)
        assertTrue("نفس حجم صفحة الكتاب ١٢", src.contains("const val PAGE = 12"))
        assertTrue("ونفس حد نتائج البحث ٤٠", src.contains("const val FIND = 40"))
        assertTrue("والتظليل من التطبيع المقيس", src.contains("BookText.spans("))
    }

    @Test
    fun thePageStaysTheFallback() {
        val main = read("app/src/main/java/com/builder/htmlapp/MainActivity.java")
        assertTrue("الصفحة لسه بتفتح زي ما هي", main.contains("file:///android_asset/www/index.html"))
        assertFalse("والمفتاح مقلوبش من هنا", read(screen).contains("NativeUiFlag"))
    }
}
