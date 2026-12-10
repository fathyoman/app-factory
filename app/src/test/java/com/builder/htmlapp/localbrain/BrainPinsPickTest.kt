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
    @Test
    fun a_pinned_tier_is_not_overridden_by_ram() {
        val c = BrainPins.pick("1.7b", tightRam, plentyDisk, installed("0.6b"))
        assertEquals("1.7b", c.pin.tier)
        assertEquals(BrainPins.REASON_PINNED, c.reason)
        assertFalse(c.installed)
        assertNull(c.wanted)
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
        assertEquals("4b", BrainPins.chooseForDevice("4b", tightRam, plentyDisk).tier)
    }

    /** The pins themselves: the picker can only be as honest as the sizes it compares against. */
    @Test
    fun pins_are_ordered_and_sized() {
        assertEquals(listOf("4b", "1.7b", "0.6b"), BrainPins.ALL.map { it.tier })
        assertTrue(fourB.bytes > oneSeven.bytes && oneSeven.bytes > small.bytes)
        assertTrue(fourB.needFreeRamBytes > oneSeven.needFreeRamBytes)
        assertTrue(oneSeven.needFreeRamBytes > small.needFreeRamBytes)
    }
}
