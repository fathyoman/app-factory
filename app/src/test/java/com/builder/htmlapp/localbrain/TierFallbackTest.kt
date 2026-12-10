package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tier reported and the tier loaded have to be the same tier, and the one that is true is the one
 * whose file is on disk. Three answers in order: the held pin if its file is there, else the strongest
 * complete file on disk, else the smallest file that is there at all.
 */
class TierFallbackTest {

    private val all = BrainPins.ALL.map { it.tier }.toSet()

    private fun resolve(held: GgufPin = BrainPins.MEDIUM, onDisk: Set<String> = emptySet(), certain: Set<String> = onDisk) =
        TierFallback.resolve(held, exists = { it.tier in onDisk }, certain = { it.tier in certain })

    @Test
    fun the_held_pin_with_its_file_on_disk_is_the_answer_and_nothing_else_runs() {
        val r = resolve(held = BrainPins.MEDIUM, onDisk = all)
        assertEquals(BrainPins.TIER_MEDIUM, r.pin.tier)
        assertEquals(TierFallback.Step.END_JOB, r.step)
        assertTrue("the first answer worked, so the log is empty", r.log.isEmpty())
        assertFalse(r.changed(BrainPins.MEDIUM))
    }

    @Test
    fun a_held_number_with_no_file_behind_it_gives_way_to_the_file_on_disk() {
        val r = resolve(held = BrainPins.MEDIUM, onDisk = setOf(BrainPins.TIER_SMALL))
        assertEquals(BrainPins.TIER_SMALL, r.pin.tier)
        assertEquals(TierFallback.Step.READ_FROM_DISK, r.step)
        assertTrue(r.changed(BrainPins.MEDIUM))
        assertEquals(
            "the answer that failed is in the log, then the one running",
            listOf("end-job failed: no file for 1.7b", "read-from-disk running"),
            r.log
        )
    }

    @Test
    fun the_strongest_complete_file_wins_over_a_bigger_incomplete_one() {
        val r = resolve(
            held = BrainPins.SMALL,
            onDisk = setOf(BrainPins.TIER_POWER, BrainPins.TIER_MEDIUM),
            certain = setOf(BrainPins.TIER_MEDIUM)
        )
        assertEquals("a half-downloaded 4b is not a tier", BrainPins.TIER_MEDIUM, r.pin.tier)
        assertEquals(TierFallback.Step.READ_FROM_DISK, r.step)
    }

    @Test
    fun when_nothing_is_complete_the_smallest_file_that_is_there_is_used() {
        /* The held tier is the medium one and its file is gone; a 4b file and a 0.6b file are there
           and neither is complete, so the smallest of the two is the answer. */
        val r = resolve(held = BrainPins.MEDIUM, onDisk = setOf(BrainPins.TIER_POWER, BrainPins.TIER_SMALL), certain = emptySet())
        assertEquals("the light tier is the one most likely to load", BrainPins.TIER_SMALL, r.pin.tier)
        assertEquals(TierFallback.Step.SMALLEST_PRESENT, r.step)
        assertEquals(
            listOf(
                "end-job failed: no file for 1.7b",
                "read-from-disk failed: no tier has a complete file",
                "smallest-present running"
            ),
            r.log
        )
    }

    @Test
    fun with_nothing_on_disk_it_keeps_the_held_pin_and_says_so_instead_of_looping() {
        val r = resolve(held = BrainPins.MEDIUM)
        assertEquals(BrainPins.TIER_MEDIUM, r.pin.tier)
        assertEquals(TierFallback.Step.SMALLEST_PRESENT, r.step)
        assertEquals(3, r.log.size)
        assertEquals("smallest-present failed: no model file on disk", r.log.last())
    }
}
