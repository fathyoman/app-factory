package com.builder.htmlapp.access

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * Every bridge method must sit behind the trusted-caller gate. The gate is one predicate -
 * `TrustedCaller.ok()`, which MainActivity answers with `isTrustedCaller()` - and this test is what
 * stops a bridge from growing a method that nobody remembered to guard.
 *
 * It reads source text, not bytecode: the app cannot be built or run in a plain JVM, so the source
 * is the only thing that can be checked here. What it proves is narrow and worth stating plainly:
 * every `@JavascriptInterface` method has a guard call inside its own body region. What it cannot
 * prove is that the guard is the first statement, or that the predicate behind it is the right one.
 *
 * The 17:53 finding that started this: NovaBridge, NovaBrain, NovaTheme and NovaTg had 48
 * `@JavascriptInterface` methods and not one of them asked who was calling. This test fails on that
 * tree - see [everyBridgeClassIsGuarded] and the run recorded in the commit message.
 *
 * The real fix is a structural one: a wrapper that makes an unguarded bridge method impossible to
 * write. This test is the stopgap until someone builds that.
 */
class BridgeGuardTest {

    /**
     * The repo root, not the module. Gradle runs a unit test with its working directory at the module
     * (app/), and the module carries its own src/main/java, so "a src/main/java lives here" proves
     * nothing: the old rule answered app/ and every scan then opened app/app/src/main/java and failed
     * with FileNotFoundException. The root is the directory that holds the module and the Gradle
     * settings file.
     */
    private fun repoRoot(): File {
        val start = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        var d: File? = start
        while (d != null) {
            if (File(d, "app/src/main/java").isDirectory && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        fail("no repo root (a directory holding app/src/main/java and settings.gradle) above " + start.absolutePath)
        throw IllegalStateException()
    }

    /** The four bridge classes, as the page reaches them: NovaBridge, NovaBrain, NovaTheme, NovaTg. */
    private val bridges = listOf(
        "com/builder/htmlapp/access/AccessApi.kt",
        "com/builder/htmlapp/localbrain/NovaBrain.kt",
        "com/builder/htmlapp/theme/NovaThemeBridge.java",
        "com/builder/htmlapp/NovaTelegram.java",
        "com/builder/htmlapp/MainActivity.java"
    )

    private fun guardedToken(file: String) =
        if (file.endsWith("MainActivity.java")) "isTrustedCaller()" else "trusted.ok()"

    /**
     * For every annotation in the file, the text from that annotation up to the next one is the
     * method's own region. A guard anywhere in that region counts; nothing in the next method's body
     * can be borrowed to cover it.
     */
    private fun unguarded(root: File, rel: String, token: String): List<String> {
        val f = File(root, "app/src/main/java/" + rel)
        if (!f.isFile) fail("bridge source missing: " + f.absolutePath)
        val text = f.readText()
        val marks = mutableListOf<Int>()
        var i = text.indexOf("@JavascriptInterface")
        while (i >= 0) {
            marks.add(i)
            i = text.indexOf("@JavascriptInterface", i + 1)
        }
        val bad = mutableListOf<String>()
        for ((n, start) in marks.withIndex()) {
            val end = if (n + 1 < marks.size) marks[n + 1] else text.length
            val region = text.substring(start, end)
            if (!region.contains(token)) {
                val line = text.substring(0, start).count { it == '\n' } + 1
                bad.add(rel + ":" + line)
            }
        }
        return bad
    }

    @Test
    fun everyBridgeMethodIsGuarded() {
        val root = repoRoot()
        val problems = mutableListOf<String>()
        var methods = 0
        for (rel in bridges) {
            val f = File(root, "app/src/main/java/" + rel)
            methods += f.readText().split("@JavascriptInterface").size - 1
            problems += unguarded(root, rel, guardedToken(rel))
        }
        assertTrue("no bridge methods found - the scan read nothing", methods > 0)
        if (problems.isNotEmpty()) {
            fail(
                "bridge methods with no trusted-caller check (" + problems.size + " of " + methods + "): " +
                    problems.joinToString(", ")
            )
        }
    }

    /**
     * The one method the 17:53 read named by hand. It clears the blocked-remote counter, and it had
     * no check while its siblings did.
     */
    @Test
    fun clearBlockedRemoteChecksTheCaller() {
        val text = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/MainActivity.java").readText()
        val at = text.indexOf("public void clearBlockedRemote()")
        assertTrue("clearBlockedRemote is gone - update this test with it", at >= 0)
        val body = text.substring(at, minOf(text.length, at + 400))
        val guard = body.indexOf("isTrustedCaller()")
        val firstStatement = body.indexOf("blockedRemoteCount.set(0)")
        assertTrue("clearBlockedRemote has no isTrustedCaller() check", guard >= 0)
        assertTrue("clearBlockedRemote checks the caller after it has already cleared", guard < firstStatement)
    }

    /**
     * A bridge class cannot be constructed without a gate: no no-argument constructor survives that
     * would leave the field unset. NovaTelegram keeps a one-argument attach() for its non-page
     * callers, so it is the one that must default to DENY.
     */
    @Test
    fun aBridgeWithNoGateFailsClosed() {
        val kt = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/access/TrustedCaller.kt").readText()
        assertTrue("TrustedCaller.DENY is missing", kt.contains("val DENY"))
        val tg = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/NovaTelegram.java").readText()
        assertTrue(
            "NovaTelegram's default gate is not DENY",
            Regex("TrustedCaller\\s+trusted\\s*=\\s*TrustedCaller\\.DENY").containsMatchIn(tg)
        )
    }

    /**
     * The gate must ask one question: is this our own page?
     *
     * The 10 December shape was `isLocalPage() && (allowRemote || !remoteContentSeen)`. One image from
     * the internet set remoteContentSeen, every bridge went dark with it, and nothing on the screen
     * said why: the assistant was closed by a picture. 8d7b327 blocked remote content instead and made
     * the gate ask about the page alone. This test is what stops the old condition from being written
     * back, and it keeps the flag itself from returning.
     */
    @Test
    fun theGateAsksAboutThePageAndNothingElse() {
        val text = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/MainActivity.java").readText()
        val at = text.indexOf("private boolean isTrustedCaller()")
        assertTrue("isTrustedCaller is gone - update this test with it", at >= 0)
        val body = blockFrom(text, at)
        assertFalse(
            "isTrustedCaller must not read allowRemote: a page allowed to load remote content is still not trusted",
            body.contains("allowRemote")
        )
        assertFalse(
            "isTrustedCaller must not read remoteContentSeen: one remote request must never close the bridges",
            body.contains("remoteContentSeen")
        )
        assertFalse(
            "remoteContentSeen must not exist at all: a flag nobody reads is how the old condition comes back",
            text.contains("remoteContentSeen")
        )
    }

    /** The method that starts at [from]: from its opening brace to the brace that closes it. */
    private fun blockFrom(text: String, from: Int): String {
        val open = text.indexOf('{', from)
        if (open < 0) return ""
        var depth = 0
        for (i in open until text.length) {
            if (text[i] == '{') depth++
            if (text[i] == '}') {
                depth--
                if (depth == 0) return text.substring(open, i + 1)
            }
        }
        return text.substring(open)
    }
}
