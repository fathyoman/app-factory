package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** الموسيقى: التشغيل بكارت والدليل من المشغّل، والوقف من غير كارت. */
class NativeMusicSkillsTest {

    private class Fake(
        var result: NativeMusicSkills.Played = NativeMusicSkills.Played.Playing("أغنية", "فنان"),
        var stopOk: Boolean = true
    ) : NativeMusicSkills.Music {
        val asked = ArrayList<String>()
        var stops = 0
        var playing: String? = null
        override fun play(query: String): NativeMusicSkills.Played {
            asked.add(query)
            playing = if (result is NativeMusicSkills.Played.Playing) (result as NativeMusicSkills.Played.Playing).title else null
            return result
        }
        override fun stop(): Boolean {
            stops++
            if (stopOk) playing = null
            return stopOk
        }
        override fun current(): String? = playing
    }

    private val now = 5_000_000L

    @Before
    fun clean() = PendingActions.clear()

    @After
    fun tidy() = PendingActions.clear()

    private fun run(m: Fake, id: String, args: Map<String, String>): Pair<Boolean, String> =
        NativeMusicSkills.build(true, m) { now }.first { it.id == id }.execute(args)

    @Test
    fun theToolsAreOffWithoutThePlayer() {
        assertEquals(0, NativeMusicSkills.build(true, null) { now }.size)
        assertEquals(0, NativeMusicSkills.build(false, Fake()) { now }.size)
        assertEquals(
            listOf("play_music", "stop_music"),
            NativeMusicSkills.build(true, Fake()) { now }.map { it.id }
        )
    }

    @Test
    fun playingWaitsForTheCardThenReportsWhatIsPlaying() {
        val m = Fake()
        val (ok, text) = run(m, "play_music", mapOf("query" to "فيروز"))
        /* الكارت معناه «مستني موافقة» — مش نجاح. */
        assertTrue(!ok)
        assertTrue(text.contains("مستني موافقتك"))
        assertTrue(m.asked.isEmpty())

        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("بشغّل"))
        assertTrue(said.contains("أغنية"))
        assertEquals(listOf("فيروز"), m.asked)
    }

    @Test
    fun aMissingPermissionIsNamedAndNothingIsPlayed() {
        val m = Fake(result = NativeMusicSkills.Played.NoPermission)
        run(m, "play_music", mapOf("query" to "فيروز"))
        val (ran, said) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(!ran)
        assertTrue(said.contains("إذن الصوت مقفول"))
        assertTrue(m.playing == null)
    }

    @Test
    fun aSongThatIsNotFoundSaysSoWithTheQuery() {
        val m = Fake(result = NativeMusicSkills.Played.NotFound)
        run(m, "play_music", mapOf("query" to "حاجة-مش-موجودة"))
        val (ran, said) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(!ran)
        assertTrue(said.contains("مفيش أغنية"))
        assertTrue(said.contains("حاجة-مش-موجودة"))
    }

    @Test
    fun aFailedPlayerIsNotReportedAsPlaying() {
        val m = Fake(result = NativeMusicSkills.Played.Failed)
        run(m, "play_music", mapOf("query" to "فيروز"))
        val (ran, said) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(!ran)
        assertTrue(said.contains("ما اشتغلش"))
    }

    @Test
    fun anEmptyQueryIsRefusedBeforeAnyCard() {
        val m = Fake()
        assertTrue(!run(m, "play_music", mapOf("query" to " ")).first)
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun stoppingNeedsNoCardAndSaysNothingWasPlayingWhenIdle() {
        val m = Fake()
        val (ok, said) = run(m, "stop_music", emptyMap())
        assertTrue(ok)
        assertTrue(said.contains("مفيش حاجة شغالة"))
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun stoppingWhilePlayingSaysWhatWasStopped() {
        val m = Fake()
        run(m, "play_music", mapOf("query" to "فيروز"))
        PendingActions.approve(PendingActions.pending(now).single().id, now)
        val (ok, said) = run(m, "stop_music", emptyMap())
        assertTrue(ok)
        assertTrue(said.contains("وقفت"))
        assertTrue(m.playing == null)
    }

    @Test
    fun aPlayerThatKeepsPlayingIsNotReportedAsStopped() {
        val m = Fake(stopOk = false)
        m.playing = "أغنية"
        val (ok, said) = run(m, "stop_music", emptyMap())
        assertTrue(!ok)
        assertTrue(said.contains("لسه شغال"))
    }
}
