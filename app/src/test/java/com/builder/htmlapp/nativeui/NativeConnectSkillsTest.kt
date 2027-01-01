package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** وصل نوفا بالموبايل: مراحل + نتيجة مقروءة، ومفيش «اتوصل» من غير قراءة. */
class NativeConnectSkillsTest {

    private class Fake(
        var a11y: Boolean = true,
        var result: NativeConnectSkills.Result = NativeConnectSkills.Result(
            stages = listOf("بدأت سلسلة الربط", "الكود اتقرا", "اتربط"),
            paired = true,
            connected = true,
            why = ""
        )
    ) : NativeConnectSkills.Link {
        var runs = 0
        override fun accessibilityOn() = a11y
        override fun run(timeoutMs: Long): NativeConnectSkills.Result {
            runs++
            return result
        }
    }

    private val now = 8_000_000L

    @Before
    fun clean() = PendingActions.clear()

    @After
    fun tidy() = PendingActions.clear()

    private fun run(f: Fake): Pair<Boolean, String> =
        NativeConnectSkills.build(true, f) { now }.single().execute(emptyMap())

    @Test
    fun theToolIsOffWithoutTheLink() {
        assertEquals(0, NativeConnectSkills.build(true, null) { now }.size)
        assertEquals(0, NativeConnectSkills.build(false, Fake()) { now }.size)
        assertEquals(listOf("connect_phone"), NativeConnectSkills.build(true, Fake()) { now }.map { it.id })
    }

    @Test
    fun withoutAccessibilityNothingIsStartedAndItSaysHowToTurnItOn() {
        val f = Fake(a11y = false)
        val (ok, text) = run(f)
        assertTrue(!ok)
        assertTrue(text.contains("إمكانية الوصول"))
        assertEquals(0, f.runs)
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun connectingWaitsForTheCardAndThenReportsTheRealState() {
        val f = Fake()
        val (ok, text) = run(f)
        /* الكارت معناه «مستني موافقة» — مش نجاح. */
        assertTrue(!ok)
        assertTrue(text.contains("مستني موافقتك"))
        assertEquals(0, f.runs)

        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("المراحل"))
        assertTrue(said.contains("اتربط"))
        assertTrue(said.contains("متوصلة"))
        assertEquals(1, f.runs)
    }

    @Test
    fun pairedButNotConnectedIsSaidExactlyLikeThat() {
        val f = Fake(
            result = NativeConnectSkills.Result(listOf("اتربط"), paired = true, connected = false, why = "المنفذ اتقفل")
        )
        run(f)
        val (_, said) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(said.contains("اتّربط"))
        assertTrue(said.contains("المنفذ اتقفل"))
        assertTrue(!said.contains("متوصلة بالموبايل"))
    }

    @Test
    fun aRunThatNeverPairsSaysSo() {
        val f = Fake(result = NativeConnectSkills.Result(emptyList(), paired = false, connected = false, why = "مفيش كود"))
        run(f)
        val (_, said) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(said.contains("ماحصلش ربط"))
        assertTrue(said.contains("مفيش كود"))
    }
}
