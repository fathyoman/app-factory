package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * التركيب مش المنطق: الشاشة الأصلية لازم تفضل ورا مفتاح مقفول، ومتسجّلة في المانيفست، ومحدش
 * بيوصلها من غير المفتاح. لو حد شال الشرط ده في يوم، التست بيقع قبل ما يوصل لفتحي.
 */
class NativeChatWiringTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    @Test
    fun theNativeScreenSitsBehindAClosedFlag() {
        val main = read("app/src/main/java/com/builder/htmlapp/MainActivity.java")
        assertTrue(
            "MainActivity must check NativeUiFlag before it creates the WebView",
            main.contains("NativeUiFlag.chatEnabled(this)")
        )
        assertTrue(
            "the flag must open the one native shell, not a screen of its own",
            main.contains("com.builder.htmlapp.nativeui.NativeShellActivity.class")
        )
        val flag = read("app/src/main/java/com/builder/htmlapp/nativeui/NativeUiFlag.kt")
        /* الافتراضي اتقلب في ٢ يناير: الشل بقى الواجهة اللي بتفتح، والصفحة بقت هي البديل اللي
           بيتفتح من جواه. التست بيثبّت الافتراضي الحالي — مش إنه مقفول للأبد. */
        assertTrue("the flag must default to on", flag.contains("getBoolean(KEY_CHAT, true)"))
    }

    /** الرجوع من الإعدادات/الحالة لازم يرجّع للشات، مش يقفل التطبيق. */
    @Test
    fun theShellHandlesBack() {
        val shell = read("app/src/main/java/com/builder/htmlapp/nativeui/NativeShellActivity.kt")
        assertTrue("the shell must override onBackPressed", shell.contains("override fun onBackPressed()"))
        assertTrue("back from another screen must land on the chat", shell.contains("showChat()"))
    }

    /** sink السمع عام: لازم يتفكّ لما الشاشة تموت، مش بس لما تتخبى. */
    @Test
    fun shutdownDetachesTheAsrSink() {
        val voice = read("app/src/main/java/com/builder/htmlapp/nativeui/NativeVoice.kt")
        val shut = voice.substring(voice.indexOf("fun shutdown()"))
        assertTrue(
            "shutdown must detach the ASR sink before it dies with the screen",
            shut.substring(0, shut.indexOf("}") + 1).contains("attach(null)")
        )
    }

    /** الشغل في الخلفية مايمسكش Activity: ده تسريب بيعيش عمر العملية. */
    @Test
    fun backgroundWorkHoldsNoActivity() {
        for (f in listOf("NativeAgent.kt", "NativeToolRunner.kt")) {
            val src = read("app/src/main/java/com/builder/htmlapp/nativeui/" + f)
            assertTrue(f + " must not take an Activity", !src.contains("Activity"))
        }
    }

    /** الدوران بيعيد إنشاء النشاط: من غير configChanges الدور الشغال بيضيع والمستخدم يشوف شات فاضي. */
    @Test
    fun theShellSurvivesRotation() {
        val manifest = read("app/src/main/AndroidManifest.xml")
        val at = manifest.indexOf("android:name=\".nativeui.NativeShellActivity\"")
        assertTrue("the shell must be declared", at >= 0)
        val tag = manifest.substring(at, manifest.indexOf("/>", at))
        assertTrue("the shell must declare configChanges", tag.contains("configChanges"))
        assertTrue("orientation must be covered", tag.contains("orientation"))
    }

    /** «شير لنوفا» وquicktalk مايضيعوش لما الشل هو اللي بيفتح. */
    @Test
    fun shareAndQuickTalkReachTheShell() {
        val main = read("app/src/main/java/com/builder/htmlapp/MainActivity.java")
        assertTrue("MainActivity must forward its intent to the shell", main.contains("shell.putExtras(getIntent())"))
        val shell = read("app/src/main/java/com/builder/htmlapp/nativeui/NativeShellActivity.kt")
        assertTrue("the shell must handle an incoming share", shell.contains("Intent.EXTRA_TEXT"))
        assertTrue("the shell must handle quicktalk", shell.contains("getBooleanExtra(\"quicktalk\", false)"))
        val manifest = read("app/src/main/AndroidManifest.xml")
        assertTrue("the shell must be singleTop so onNewIntent fires", manifest.contains("launchMode=\"singleTop\""))
    }

    @Test
    fun theShellIsDeclaredAndHostsTheScreens() {
        val manifest = read("app/src/main/AndroidManifest.xml")
        assertTrue(
            "NativeShellActivity must be declared in the manifest",
            manifest.contains("android:name=\".nativeui.NativeShellActivity\"")
        )
        val shell = read("app/src/main/java/com/builder/htmlapp/nativeui/NativeShellActivity.kt")
        assertTrue("the shell must host the chat screen", shell.contains("ChatScreen("))
        assertTrue("the shell must host the settings screen", shell.contains("SettingsScreen("))
        assertTrue("the shell must host the status screen", shell.contains("StatusScreen("))
        assertTrue(
            "the shell needs a launcher entry of its own: Fa opens it with a finger, not adb",
            manifest.contains("android:name=\".nativeui.NewUiAlias\"")
        )
    }

    /**
     * النطق بيتنادى من مكان واحد بيقرا المفتاح. قبل كده مسار الأداة كان بينطق من غير ما يبص
     * على «نوفا تنطق: لأ».
     */
    @Test
    fun everySpeakGoesThroughTheFlag() {
        val chat = read("app/src/main/java/com/builder/htmlapp/nativeui/ChatScreen.kt")
        val calls = Regex("voice\\.speak\\(").findAll(chat).count()
        assertEquals("voice.speak must be called once, inside speakIfEnabled", 1, calls)

        /* اللي بنقيسه السلوك مش شكل السطر: النطق مسموح لو النداء الوحيد جوّه دالة فيها الحماية،
           وإما محكوم في نفس السطر أو المفتاح بيتفحص قبله بخروج مبكر. الاتنين بيمنعوا النطق
           والمفتاح مقفول، وده اللي يهم. */
        val body = helperBody(chat, "speakIfEnabled")
        assertTrue("speakIfEnabled is missing from ChatScreen", body != null)
        val b = body!!
        assertTrue("the only voice.speak call must sit inside speakIfEnabled", b.contains("voice.speak("))
        val sameLine = b.contains("if (NativeUiFlag.speakEnabled(act)) voice.speak(text)")
        val earlyReturnAt = b.indexOf("if (!NativeUiFlag.speakEnabled(act)) return")
        val callAt = b.indexOf("voice.speak(")
        val earlyReturn = earlyReturnAt >= 0 && callAt > earlyReturnAt
        assertTrue("النطق لازم يبقى محكوم بـNativeUiFlag.speakEnabled: " + b, sameLine || earlyReturn)
    }

    /** جسم دالة من المصدر بأقواس متوازنة: من أول `{` بعد اسمها لآخر `}` بتاعها. */
    private fun helperBody(src: String, name: String): String? {
        val at = src.indexOf("fun " + name + "(")
        if (at < 0) return null
        val open = src.indexOf('{', at)
        if (open < 0) return null
        var depth = 0
        for (i in open until src.length) {
            when (src[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return src.substring(open + 1, i)
                }
            }
        }
        return null
    }

    /**
     * الصفحة بتفضل المصدر الوحيد للواجهة القديمة: الشاشات الأصلية مابتعدّلش عليها ومابتفتحهاش.
     *
     * فيه استثناء واحد، ومكتوب بالاسم هنا: [PAGE_EXCEPTION]. `SkillsHandoff` بيفتح الصفحة مرة
     * واحدة في WebView بحجم ١×١ مش باين، عشان ينقل مفاتيح المهارات اللي عايشة جواها قبل ما فا
     * يشوف أي حاجة — ده تحميل للأصل في WebView، مش الشل بيرجع للصفحة.
     *
     * الاستثناء ملف واحد وثابت واحد بالحرف، مش تصريح عام للصفحة: أي إشارة تانية في أي ملف
     * (وكمان إشارة تانية في نفس الملف) بتوقّع التست، و[theExceptionListHasExactlyOneEntry]
     * بيمنع إن حد يزوّد استثناء تاني بهدوء.
     */
    @Test
    fun theNativeScreensNeverWriteThePage() {
        val dir = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/nativeui")
        val files = dir.listFiles() ?: throw AssertionError("nativeui package is missing")
        assertTrue("the nativeui package has no sources", files.isNotEmpty())
        for (f in files) {
            if (!f.isFile) continue
            var text = f.readText()
            val allowed = pageExceptions().firstOrNull { it.file == f.name }
            if (allowed != null) {
                assertTrue(
                    f.name + " must still load the page through its one allowed constant",
                    text.contains(allowed.constant)
                )
                /* الاستثناء بيتشال من النص وبعدها نفس المنع بيتطبّق: إشارة تانية في نفس الملف بتقع. */
                text = text.replace(allowed.constant, "")
            }
            assertTrue(
                f.name + " must not touch the web page",
                !text.contains("index.html") && !text.contains("app.html")
            )
        }
    }

    @Test
    fun theExceptionListHasExactlyOneEntry() {
        val list = pageExceptions()
        assertEquals("استثناء واحد بالظبط، ومش أي حاجة تانية", 1, list.size)
        assertEquals("SkillsHandoff.kt", list[0].file)
        assertEquals(PAGE_EXCEPTION.constant, list[0].constant)
    }

    /** استثناء بالاسم: ملف واحد، وثابت واحد. مش «الصفحة مسموحة» بشكل عام. */
    private data class PageException(val file: String, val constant: String)

    private fun pageExceptions(): List<PageException> = listOf(PAGE_EXCEPTION)

    private companion object {
        /** الأصل اللي بيتحمّل في الـWebView المخفي: نفس المسار اللي التطبيق بيفتحه. */
        val PAGE_EXCEPTION = PageException(
            file = "SkillsHandoff.kt",
            constant = "const val PAGE = \"file:///android_asset/www/index.html\""
        )
    }
}
