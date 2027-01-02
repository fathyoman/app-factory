package com.builder.htmlapp.engine.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * «اتقفل» مش «اتطلب منه يقفل».
 *
 * الجسر كان بيرجع للصفحة بمجرد ما يطلب الوقوف، والصفحة تفتح getUserMedia والمسجل لسه مفتوح،
 * فترجع NotReadableError واللوحة تقول «التطبيق مش ماسك». التست ده بيقيس الفرق.
 */
class MicOwnerWaitTest {

    private val lines = ArrayList<String>()

    @Before
    fun reset() {
        MicOwner.reset()
        MicOwner.log = { lines.add(it) }
    }

    /** بيمسك الميك على خيط بيقفل نفسه بعد [afterMs]، زي خيط القراءة الحقيقي. */
    private fun holdOnAThread(token: String, afterMs: Long): Thread {
        val t = Thread {
            try {
                Thread.sleep(afterMs)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                MicOwner.release(token, "reader-end")
            }
        }
        MicOwner.acquire(token, MicOwner.State.LIVE_SESSION, t, 100)
        t.start()
        return t
    }

    @Test
    fun waitingReturnsTrueOnlyAfterTheReaderThreadEnds() {
        val t = holdOnAThread("live", 120)
        assertTrue("الملكية لسه ماسكة قبل ما الخيط يخلص", !MicOwner.isFree())
        assertTrue(MicOwner.waitForRelease("live", 2000))
        assertTrue("بعد الانتظار لازم تبقى فاضية", MicOwner.isFree())
        assertTrue("الخيط خلص فعلًا", !t.isAlive)
    }

    @Test
    fun aReaderThatNeverEndsIsReportedNotPretended() {
        val stuck = Thread { try { Thread.sleep(5000) } catch (e: InterruptedException) { Thread.currentThread().interrupt() } }
        MicOwner.acquire("live", MicOwner.State.LIVE_SESSION, stuck, 100)
        stuck.start()
        assertTrue("مش المفروض يقول اتقفل وهو شغال", !MicOwner.waitForRelease("live", 150))
        assertTrue("الملكية لازم تفضل ماسكة", !MicOwner.isFree())
        assertEquals("live:LIVE_SESSION", MicOwner.snapshot())
        stuck.interrupt()
    }

    @Test
    fun aThreadThatEndedWithoutReleasingIsFreedAndSaidSo() {
        val t = Thread { }
        MicOwner.acquire("live", MicOwner.State.LIVE_SESSION, t, 100)
        t.start()
        t.join(2000)
        assertTrue(MicOwner.waitForRelease("live", 500))
        assertTrue(MicOwner.isFree())
        assertTrue(
            "لازم يتقال إن الخيط خلص من غير تحرير: " + lines,
            lines.any { it.contains("after-thread-end-without-release") }
        )
    }

    @Test
    fun aHolderWithNoThreadIsReleasedImmediately() {
        MicOwner.acquire("live", MicOwner.State.LIVE_SESSION, null, 100)
        assertTrue(MicOwner.waitForRelease("live", 100))
        assertTrue(MicOwner.isFree())
    }

    @Test
    fun nothingHeldMeansNothingToWaitFor() {
        assertTrue(MicOwner.waitForRelease("live", 100))
    }

    @Test
    fun anotherTokensReleaseIsNotWaitedForOrFreed() {
        MicOwner.acquire("dictation", MicOwner.State.COMMAND_CAPTURE, null, 100)
        assertTrue("مش ملكنا، فمش هنقفلها", !MicOwner.waitForRelease("live", 100))
        assertEquals("dictation:COMMAND_CAPTURE", MicOwner.snapshot())
    }
}
