package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * الصوت بيتأكد بقراءة المستوى بعد الكتابة، واللينك بيرفض أي مخطّط مش http/https.
 */
class NativeSystemSkillsTest {

    private class Fake(
        var cur: Int? = 4,
        var max: Int? = 15,
        var after: Int? = null,
        var linkOk: Boolean = true
    ) : NativeSystemSkills.Sys {
        val set = ArrayList<Int>()
        val opened = ArrayList<String>()
        override fun volume() = cur
        override fun maxVolume() = max
        override fun setVolume(level: Int): Int? {
            set.add(level)
            cur = level
            return after ?: level
        }
        override fun openLink(url: String): Boolean {
            opened.add(url)
            return linkOk
        }
    }

    private val now = 4_000_000L

    @Before
    fun clean() = PendingActions.clear()

    @After
    fun tidy() = PendingActions.clear()

    private fun run(s: Fake, id: String, args: Map<String, String>): Pair<Boolean, String> =
        NativeSystemSkills.build(true, s) { now }.first { it.id == id }.execute(args)

    @Test
    fun theToolsAreOffWithoutTheSystem() {
        assertEquals(0, NativeSystemSkills.build(false, Fake()) { now }.size)
        assertEquals(0, NativeSystemSkills.build(true, null) { now }.size)
        assertEquals(
            listOf("set_volume", "open_link"),
            NativeSystemSkills.build(true, Fake()) { now }.map { it.id }
        )
    }

    @Test
    fun theVolumeIsSetOnlyAfterTheCardAndConfirmedByReadingBack() {
        val s = Fake()
        val (ok, text) = run(s, "set_volume", mapOf("level" to "7"))
        /* الكارت معناه «مستني موافقة» — مش نجاح. */
        assertTrue(!ok)
        assertTrue(text.contains("مستني موافقتك"))
        assertTrue(s.set.isEmpty())

        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("7 من 15"))
        assertEquals(listOf(7), s.set)
    }

    @Test
    fun aReadBackThatDoesNotMatchIsAFailureWithTheRealNumber() {
        val s = Fake(after = 3)
        run(s, "set_volume", mapOf("level" to "9"))
        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(!ran)
        assertTrue(said.contains("3") && said.contains("9"))
    }

    @Test
    fun aLevelAboveTheMaxIsClampedAndSaidSo() {
        val s = Fake(max = 10)
        val (ok, text) = run(s, "set_volume", mapOf("level" to "50"))
        assertTrue(!ok)
        assertTrue(text.contains("10"))
        assertTrue(text.contains("أعلى حاجة"))
        PendingActions.approve(PendingActions.pending(now).single().id, now)
        assertEquals(listOf(10), s.set)
    }

    @Test
    fun aMissingOrNegativeLevelIsRefused() {
        val s = Fake()
        assertTrue(!run(s, "set_volume", emptyMap()).first)
        assertTrue(!run(s, "set_volume", mapOf("level" to "كبير")).first)
        assertTrue(!run(s, "set_volume", mapOf("level" to "-1")).first)
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun anUnreadableVolumeStopsBeforeAnyChange() {
        val s = Fake(max = null)
        val (ok, text) = run(s, "set_volume", mapOf("level" to "3"))
        assertTrue(!ok)
        assertTrue(text.contains("مش قادر أقرا"))
        assertTrue(s.set.isEmpty())
    }

    @Test
    fun onlyHttpAndHttpsLinksAreAccepted() {
        assertEquals("https://example.com/a", NativeSystemSkills.safeUrl("https://example.com/a"))
        assertEquals("http://example.com", NativeSystemSkills.safeUrl(" http://example.com "))
        assertNull(NativeSystemSkills.safeUrl("intent://x"))
        assertNull(NativeSystemSkills.safeUrl("file:///etc/passwd"))
        assertNull(NativeSystemSkills.safeUrl("content://x/y"))
        assertNull(NativeSystemSkills.safeUrl("example.com"))
        assertNull(NativeSystemSkills.safeUrl("https://a b.com"))
        assertNull(NativeSystemSkills.safeUrl(""))
        assertNull(NativeSystemSkills.safeUrl(null))
    }

    @Test
    fun openingALinkGoesThroughTheCardAndReportsTheUrl() {
        val s = Fake()
        val (ok, _) = run(s, "open_link", mapOf("url" to "https://example.com"))
        assertTrue(!ok)
        assertTrue(s.opened.isEmpty())
        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("https://example.com"))
        assertEquals(listOf("https://example.com"), s.opened)
    }

    @Test
    fun aRefusedLinkIsNotReportedAsOpened() {
        val s = Fake(linkOk = false)
        run(s, "open_link", mapOf("url" to "https://example.com"))
        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(!ran)
        assertTrue(said.contains("ما اتفتحش"))
    }

    @Test
    fun aBadUrlIsRefusedBeforeAnyCard() {
        val s = Fake()
        val (ok, _) = run(s, "open_link", mapOf("url" to "javascript:alert(1)"))
        assertTrue(!ok)
        assertTrue(PendingActions.pending(now).isEmpty())
        assertTrue(s.opened.isEmpty())
    }
}
