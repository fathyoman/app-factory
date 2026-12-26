package com.builder.htmlapp.localbrain

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tier pin holds for one job and ends with it. Held too long, the phone runs the tier chosen
 * when a download started while the screen shows the tier the live numbers point at now.
 */
class JobPinTest {

    @Test
    fun the_pin_is_held_for_the_job_and_rechosen_after_it_ends() {
        val pin = JobPin()
        var live = BrainPins.MEDIUM
        assertEquals(BrainPins.MEDIUM.tier, pin.get { live }.tier)
        assertTrue("the job holds its pin", pin.isHeld())

        /* Mid-job the numbers move (a download fills the disk). The job keeps its file. */
        live = BrainPins.SMALL
        assertEquals("a job in hand keeps the pin it started with", BrainPins.MEDIUM.tier, pin.get { live }.tier)

        /* The download finished: the next question is planned from the numbers of that moment. */
        pin.clear()
        assertFalse(pin.isHeld())
        assertEquals("after the job ends the tier is chosen again", BrainPins.SMALL.tier, pin.get { live }.tier)
    }

    @Test
    fun the_owners_own_pick_wins_as_soon_as_he_makes_it() {
        val pin = JobPin()
        var live = BrainPins.MEDIUM
        pin.get { live }
        /* What setTierOverride does when the owner taps a tier: end the job pin. */
        pin.clear()
        live = BrainPins.POWER
        assertEquals("the owner's choice must decide, without a restart", BrainPins.POWER.tier, pin.get { live }.tier)
    }

    @Test
    fun the_three_places_that_end_a_job_are_wired() {
        /* A pin that is never cleared cannot be seen from a unit test of its own behaviour, so the
           call sites are checked where they live. If a file cannot be read the test fails: a test
           that passes because it read nothing is not a pass. */
        val brain = source("app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt")
        val gguf = source("app/src/main/java/com/builder/htmlapp/localbrain/GgufBrain.kt")
        assertTrue("NovaBrain.kt was not found from " + System.getProperty("user.dir"), brain != null)
        assertTrue("GgufBrain.kt was not found from " + System.getProperty("user.dir"), gguf != null)

        /* التنزيل نفسه بقى في خدمة أمامية (v133)، فالبداية في NovaBrain والنهاية في الخدمة:
           الخدمة هي اللي بتعرف امتى خلص أو فشل، وهي اللي بتمسح الدبوس. */
        val service = source("app/src/main/java/com/builder/htmlapp/localbrain/ModelDownloadService.kt")
        assertTrue("ModelDownloadService.kt was not found from " + System.getProperty("user.dir"), service != null)
        val download = brain!!.substringAfter("fun download()").substringBefore("fun booksProbe")
        assertTrue("the download must run in the foreground service: " + download.take(160),
            download.contains("ModelDownloadService.start("))
        assertTrue("a finished or failed download must end the job pin: " + service!!.take(120),
            service.contains("GgufBrain.endJob()"))

        val delete = brain.substringAfter("fun deleteModel()").substringBefore("fun setTier")
        assertTrue("deleting a model ends that job too", delete.contains("GgufBrain.endJob()"))

        val override = gguf!!.substringAfter("fun setTierOverride(").substringBefore("fun isInstalled")
        assertTrue("the owner changing the tier must clear the held pin: " + override,
            override.contains("jobPin.clear()"))
    }

    /** The source of [rel], searched from the working directory upwards. */
    private fun source(rel: String): String? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.isFile) return f.readText()
            dir = dir.parentFile
        }
        return null
    }
}
