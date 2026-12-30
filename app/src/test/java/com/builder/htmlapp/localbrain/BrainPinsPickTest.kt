package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tier picker, and the bug it exists to stop.
 *
 * On the phone the pick was made from a free-RAM reading alone, so the same device chose the light
 * tier at 15:41 and the strong one at 19:55. The strong tier's file was not on disk, so the state
 * went ABSENT with 0 bytes and no smaller tier was tried: the brain simply disappeared. Every case
 * below is a phone state, not a preference.
 */
class BrainPinsPickTest {

    private val fourB = BrainPins.byTier("4b")!!
    private val oneSeven = BrainPins.byTier("1.7b")!!
    private val jais = BrainPins.byTier("jais3-0.9b")!!
    private val small = BrainPins.byTier("0.6b")!!

    private val plentyRam = 7_000_000_000L
    private val plentyDisk = 50_000_000_000L
    private val tightRam = 900_000_000L

    private fun installed(vararg tiers: String): (GgufPin) -> Boolean {
        val set = tiers.toSet()
        return { p -> p.tier in set }
    }

    /** The regression: RAM alone wanted the 4B, its file is absent, the light tier is on disk. */
    @Test
    fun never_picks_a_tier_whose_file_is_missing() {
        val c = BrainPins.pick(null, plentyRam, plentyDisk, installed("0.6b"))
        assertEquals("0.6b", c.pin.tier)
        assertTrue(c.installed)
        assertEquals(BrainPins.REASON_INSTALLED_FALLBACK, c.reason)
        assertEquals("4b", c.wanted?.tier)
    }

    /** And the same phone state must give the same tier when the RAM reading moves. */
    @Test
    fun the_pick_does_not_flip_with_free_ram() {
        val atNoon = BrainPins.pick(null, plentyRam, plentyDisk, installed("0.6b"))
        val atNight = BrainPins.pick(null, tightRam, plentyDisk, installed("0.6b"))
        assertEquals(atNoon.pin.tier, atNight.pin.tier)
        assertEquals("0.6b", atNight.pin.tier)
    }

    /** With everything on disk, the strongest tier that fits RAM and storage wins, as before. */
    @Test
    fun the_strongest_installed_tier_wins_when_it_fits() {
        val c = BrainPins.pick(null, plentyRam, plentyDisk, installed("0.6b", "1.7b", "4b"))
        assertEquals("4b", c.pin.tier)
        assertEquals(BrainPins.REASON_INSTALLED, c.reason)
        assertNull(c.wanted)
    }

    /** Installed but too big for free RAM: it runs, paging from the file, and the line says slow. */
    @Test
    fun installed_but_short_of_ram_is_flagged_slow() {
        val c = BrainPins.pick(null, 1_000_000_000L, plentyDisk, installed("4b"))
        assertEquals("4b", c.pin.tier)
        assertEquals(BrainPins.REASON_INSTALLED_SLOW, c.reason)
    }

    /** Falls back to the largest tier that is actually installed, not the smallest of all. */
    @Test
    fun falls_back_to_the_largest_installed_tier() {
        val c = BrainPins.pick(null, plentyRam, plentyDisk, installed("0.6b", "1.7b"))
        assertEquals("1.7b", c.pin.tier)
        assertEquals("4b", c.wanted?.tier)
    }

    /** A tier the owner pinned is not overruled by RAM, and the status says if its file is missing. */
    /**
     * The stored choice is honoured only while it can actually run. What was here before: a pinned
     * tier whose file was not on disk was returned as the answer anyway, and the engine then failed at
     * the first question with a model that was never there.
     */
    @Test
    fun a_pinned_tier_whose_file_is_not_here_runs_what_is_here_and_says_which_one_it_did_not_run() {
        val c = BrainPins.pick("1.7b", tightRam, plentyDisk, installed("0.6b"))
        assertEquals("0.6b", c.pin.tier)
        assertEquals(BrainPins.REASON_INSTALLED_FALLBACK, c.reason)
        assertEquals("the tier it did not run is carried so the screen can name it", "1.7b", c.wanted?.tier)
        assertTrue(c.installed)
    }

    /** The same rule for memory: a complete file this phone cannot hold is not a tier to pin. */
    @Test
    fun a_pinned_tier_that_is_here_but_does_not_fit_this_phone_runs_the_one_that_fits() {
        val c = BrainPins.pick("1.7b", tightRam, plentyDisk, installed("1.7b", "0.6b"))
        assertEquals("0.6b", c.pin.tier)
        assertEquals(BrainPins.REASON_INSTALLED_SLOW, c.reason)
        assertEquals("1.7b", c.wanted?.tier)
    }

    /** And when it is here and fits, the owner's choice is the answer and nothing else runs. */
    @Test
    fun a_pinned_tier_that_is_here_and_fits_is_the_answer() {
        val c = BrainPins.pick("0.6b", tightRam, plentyDisk, installed("0.6b"))
        assertEquals("0.6b", c.pin.tier)
        assertEquals(BrainPins.REASON_PINNED, c.reason)
        assertNull(c.wanted)
        assertTrue(c.installed)
    }

    /** Nothing on disk at all: offer the tier that would run, so the download screen has a target. */
    @Test
    fun nothing_installed_offers_the_wanted_tier() {
        val c = BrainPins.pick(null, plentyRam, plentyDisk, installed())
        assertEquals("4b", c.pin.tier)
        assertEquals(BrainPins.REASON_NOTHING_INSTALLED, c.reason)
        assertFalse(c.installed)
        assertNull(c.wanted)
    }

    /** Storage too small for the strong tiers: the light one, even with RAM to spare. */
    @Test
    fun storage_decides_when_ram_does_not() {
        val c = BrainPins.pick(null, plentyRam, 800_000_000L, installed("0.6b"))
        assertEquals("0.6b", c.pin.tier)
        assertEquals(BrainPins.REASON_INSTALLED, c.reason)
    }

    /** The old three-argument call is unchanged when nothing knows what is on disk. */
    @Test
    fun the_old_picker_still_answers_the_same() {
        assertEquals("4b", BrainPins.chooseForDevice(null, plentyRam, plentyDisk).tier)
        assertEquals("1.7b", BrainPins.chooseForDevice(null, 3_000_000_000L, plentyDisk).tier)
        assertEquals("0.6b", BrainPins.chooseForDevice(null, 3_000_000_000L, 800_000_000L).tier)
        assertEquals("0.6b", BrainPins.chooseForDevice(null, tightRam, plentyDisk).tier)
        /* The stored choice cannot outrank the phone: a 4b that cannot fit 900 MB of free RAM is
           not the tier this picker returns, whatever is stored. */
        assertEquals("0.6b", BrainPins.chooseForDevice("4b", tightRam, plentyDisk).tier)
    }

    /** The pins themselves: the picker can only be as honest as the sizes it compares against. */
    @Test
    fun pins_are_ordered_and_sized() {
        /* ٣١ ديسمبر: Jais 3 بعد الخفيف — جسره اتّبنى ومااتجربش على تليفون، فمش هو الاختيار التلقائي. */
        assertEquals(listOf("4b", "1.7b", "0.6b", "jais3-0.9b"), BrainPins.ALL.map { it.tier })
        assertTrue(fourB.bytes > oneSeven.bytes && oneSeven.bytes > jais.bytes && jais.bytes > small.bytes)
        assertTrue(fourB.needFreeRamBytes > oneSeven.needFreeRamBytes)
        assertTrue(oneSeven.needFreeRamBytes > jais.needFreeRamBytes)
        assertTrue(jais.needFreeRamBytes > small.needFreeRamBytes)
    }

    /* ---------- the owner's choice, which is not the same question as "what runs" ---------- */

    /** A chosen 1.7B stays chosen while the installed 0.6B keeps answering. */
    @Test
    fun a_chosen_medium_tier_stays_the_choice() {
        assertEquals("1.7b", BrainPins.byTier("1.7b")?.tier)
        val running = BrainPins.pick("1.7b", tightRam, plentyDisk, installed("0.6b"))
        assertEquals("0.6b", running.pin.tier)
        assertEquals("1.7b", running.wanted?.tier)
        assertEquals("1.7b", BrainPins.downloadTarget("1.7b", running.pin).tier)
    }

    /** And a chosen 4B is not replaced by the running 0.6B when the download starts. */
    @Test
    fun a_chosen_power_tier_stays_the_download_target() {
        val running = BrainPins.pick("4b", tightRam, plentyDisk, installed("0.6b"))
        assertEquals("0.6b", running.pin.tier)
        assertEquals("4b", BrainPins.downloadTarget("4b", running.pin).tier)
        /* nothing chosen means the automatic pick stands */
        assertEquals("0.6b", BrainPins.downloadTarget(null, running.pin).tier)
        assertEquals("0.6b", BrainPins.downloadTarget("", running.pin).tier)
        /* an unknown tier is not a pin and must not become a download target */
        assertEquals("0.6b", BrainPins.downloadTarget("7b", running.pin).tier)
    }

    /** The three RAM verdicts, which the screen now says in words instead of one "slower" for all. */
    @Test
    fun the_ram_verdict_separates_slower_from_never() {
        val twoGb = 2_000_000_000L
        val fourGbPhone = 4_000_000_000L
        assertEquals(BrainPins.RAM_FITS, BrainPins.ramVerdict(small, twoGb, fourGbPhone))
        assertEquals(BrainPins.RAM_SHORT, BrainPins.ramVerdict(oneSeven, twoGb, fourGbPhone))
        /* 6 GB asked of a 4 GB phone: not slower, not this phone at all */
        assertEquals(BrainPins.RAM_NEVER, BrainPins.ramVerdict(fourB, twoGb, fourGbPhone))
        /* the same 4B on a phone that could hold it, with nothing free right now */
        assertEquals(BrainPins.RAM_SHORT, BrainPins.ramVerdict(fourB, twoGb, 8_000_000_000L))
        /* a reading of zero is unknown, not "never" */
        assertEquals(BrainPins.RAM_SHORT, BrainPins.ramVerdict(fourB, twoGb, 0L))
    }
}
