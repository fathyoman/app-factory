package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * أدوات الشاشة: القراءة مابتغيّرش حاجة، والدوس والكتابة بيمروا من الكارت،
 * والكتابة بتتأكد بقراءة الحقل تاني.
 */
class NativeScreenSkillsTest {

    private class Fake(
        var up: Boolean = true,
        var screen: String? = "1. إعدادات\n2. واي فاي",
        var ver: Long = 1L,
        var tapOk: Boolean = true,
        var versionAfterTap: Long? = 2L,
        var typed: String? = null,
        var readBack: String? = null,
        var scrollOk: Boolean = true,
        var backOk: Boolean = true
    ) : NativeScreenSkills.Screen {
        val typedFields = ArrayList<String>()
        var taps = ArrayList<Int>()
        override fun available() = up
        override fun read() = screen
        override fun version() = ver
        override fun tap(index: Int, version: Long): Boolean {
            taps.add(index)
            versionAfterTap?.let { ver = it }
            return tapOk
        }
        override fun typeInto(field: String, value: String): String? {
            typed = value
            typedFields.add(field)
            return if (readBack == null) null else readBack
        }
        override fun fields() = "[]"
        override fun scroll() = scrollOk
        override fun back() = backOk
    }

    private val now = 1_000_000L

    @Before
    fun clean() = PendingActions.clear()

    @After
    fun tidy() = PendingActions.clear()

    private fun run(s: Fake, id: String, args: Map<String, String>): Pair<Boolean, String> =
        NativeScreenSkills.build(true, s) { now }.first { it.id == id }.execute(args)

    @Test
    fun theToolsAreOffWithoutTheService() {
        assertEquals(0, NativeScreenSkills.build(true, null) { now }.size)
        assertEquals(0, NativeScreenSkills.build(false, Fake()) { now }.size)
        assertEquals(
            listOf("inspect_screen", "screen_tap", "screen_type", "screen_fill", "screen_scroll", "screen_back"),
            NativeScreenSkills.build(true, Fake()) { now }.map { it.id }
        )
    }

    @Test
    fun readingTheScreenChangesNothingAndNeedsNoCard() {
        val s = Fake()
        val (ok, text) = run(s, "inspect_screen", emptyMap())
        assertTrue(ok)
        assertTrue(text.contains("واي فاي"))
        assertEquals(0, PendingActions.pending(now).size)
    }

    @Test
    fun aClosedServiceSaysHowToOpenIt() {
        val s = Fake(up = false)
        val (ok, text) = run(s, "inspect_screen", emptyMap())
        assertTrue(!ok)
        assertTrue(text.contains("إمكانية الوصول"))
    }

    @Test
    fun aTapAsksFirstAndDoesNotTouchTheScreen() {
        val s = Fake()
        val (asked, prompt) = run(s, "screen_tap", mapOf("index" to "2"))
        assertTrue(!asked)
        assertTrue(prompt.contains("مستني موافقتك"))
        assertTrue("ماينفعش تدوس قبل الموافقة", s.taps.isEmpty())
    }

    @Test
    fun approvingTheTapPressesAndConfirmsTheScreenChanged() {
        val s = Fake()
        run(s, "screen_tap", mapOf("index" to "2"))
        val (ok, text) = PendingActions.approve(PendingActions.pending(now).first().id, now)!!
        assertTrue(ok)
        assertEquals(listOf(2), s.taps)
        assertTrue(text.contains("الشاشة اتغيّرت"))
    }

    @Test
    fun aTapThatChangesNothingIsSaidPlainlyNotDressedAsSuccess() {
        val s = Fake(versionAfterTap = null)
        run(s, "screen_tap", mapOf("index" to "1"))
        val (ok, text) = PendingActions.approve(PendingActions.pending(now).first().id, now)!!
        assertTrue(ok)
        assertTrue(text.contains("ماغيّرتش"))
    }

    @Test
    fun aRefusedTapIsAFailure() {
        val s = Fake(tapOk = false)
        run(s, "screen_tap", mapOf("index" to "1"))
        val (ok, text) = PendingActions.approve(PendingActions.pending(now).first().id, now)!!
        assertTrue(!ok)
        assertTrue(text.contains("رفضت الدوسة"))
    }

    @Test
    fun typingAsksFirstThenVerifiesTheField() {
        val s = Fake(readBack = "مرحبا")
        val (asked, prompt) = run(s, "screen_type", mapOf("field" to "com.x:id/name", "value" to "مرحبا"))
        assertTrue(!asked)
        assertTrue(prompt.contains("مستني موافقتك"))
        assertEquals(null, s.typed)
        val (ok, text) = PendingActions.approve(PendingActions.pending(now).first().id, now)!!
        assertTrue(ok)
        assertTrue(text.contains("اتقرا تاني زي ما هو"))
    }

    @Test
    fun aFieldThatReadsBackDifferentIsAFailure() {
        val s = Fake(readBack = "حاجة تانية")
        run(s, "screen_type", mapOf("field" to "f", "value" to "مرحبا"))
        val (ok, text) = PendingActions.approve(PendingActions.pending(now).first().id, now)!!
        assertTrue(!ok)
        assertTrue(text.contains("مش اللي كتبته"))
    }

    @Test
    fun aFieldThatCannotBeReadBackIsNotCalledSuccess() {
        val s = Fake(readBack = null)
        run(s, "screen_type", mapOf("field" to "f", "value" to "مرحبا"))
        val (ok, text) = PendingActions.approve(PendingActions.pending(now).first().id, now)!!
        assertTrue("الكتابة غير متأكدة ماتعتبرش نجاح", !ok)
        assertTrue(text.contains("مقدرتش أتأكد"))
    }

    @Test
    fun aBadIndexIsRefusedBeforeAnyCard() {
        val s = Fake()
        val (ok, _) = run(s, "screen_tap", mapOf("index" to "صفر"))
        assertTrue(!ok)
        assertEquals(0, PendingActions.pending(now).size)
    }

    @Test
    fun fillingAFormTypesEveryFieldAndVerifiesEachOne() {
        val s = Fake(readBack = "مرحبا")
        val (asked, prompt) = run(s, "screen_fill", mapOf("fields" to "com.x:id/a=مرحبا\ncom.x:id/b=مرحبا"))
        assertTrue(!asked)
        assertTrue(prompt.contains("مستني موافقتك"))
        assertTrue(s.typedFields.isEmpty())
        val (ok, text) = PendingActions.approve(PendingActions.pending(now).first().id, now)!!
        assertTrue(ok)
        assertEquals(listOf("com.x:id/a", "com.x:id/b"), s.typedFields)
        assertTrue(text.contains("اتأكد 2 حقل"))
    }

    @Test
    fun aFieldThatFailsStopsTheFillAndNamesIt() {
        val s = Fake(readBack = "حاجة تانية")
        run(s, "screen_fill", mapOf("fields" to "a=مرحبا\nb=مرحبا"))
        val (ok, text) = PendingActions.approve(PendingActions.pending(now).first().id, now)!!
        assertTrue(!ok)
        assertTrue(text.contains("الحقل a"))
        assertEquals("لازم يقف عند أول حقل فاشل", 1, s.typedFields.size)
    }

    @Test
    fun aFieldLineWithoutAnEqualsIsIgnoredAndEmptyInputIsRefused() {
        val s = Fake(readBack = "x")
        val (ok, text) = run(s, "screen_fill", mapOf("fields" to "مفيش علامة يساوي"))
        assertTrue(!ok)
        assertTrue(text.contains("مفيش حقول"))
        assertEquals(0, PendingActions.pending(now).size)
    }

    @Test
    fun scrollingAsksFirstThenScrolls() {
        val s = Fake()
        run(s, "screen_scroll", emptyMap())
        assertTrue(PendingActions.pending(now).isNotEmpty())
        val (ok, text) = PendingActions.approve(PendingActions.pending(now).first().id, now)!!
        assertTrue(ok)
        assertTrue(text.contains("اتمرّرت"))
    }

    @Test
    fun aRefusedScrollIsAFailure() {
        val s = Fake(scrollOk = false)
        run(s, "screen_scroll", emptyMap())
        val (ok, text) = PendingActions.approve(PendingActions.pending(now).first().id, now)!!
        assertTrue(!ok)
        assertTrue(text.contains("رفضت التمرير"))
    }

    @Test
    fun goingBackAsksFirstThenGoesBack() {
        val s = Fake()
        run(s, "screen_back", emptyMap())
        val (ok, text) = PendingActions.approve(PendingActions.pending(now).first().id, now)!!
        assertTrue(ok)
        assertTrue(text.contains("رجعت"))
    }
}
