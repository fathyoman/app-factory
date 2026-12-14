package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The device ladder, one phone state per test.
 *
 * The bug it exists to stop: a tier picked from a single free-RAM reading gave one phone two answers
 * in one day. Every case below is a real state of a phone - a reboot, a heavy app in the background,
 * a new device, a full disk - and each one has to come out as a level, with the reason attached.
 */
class DeviceTierTest {

    private val gib = DeviceFacts.GIB

    /** POCO C85: sold as 8 GB, reports about 7.4; 256 GB of storage; eight cores; Android 15. */
    private fun pocoC85(availRamGb: Double = 3.0, freeStorageGb: Double = 13.0) = DeviceFacts(
        totalRamBytes = (7.4 * gib).toLong(),
        availRamBytes = (availRamGb * gib).toLong(),
        cores = 8,
        sdkInt = 35,
        abi = "arm64-v8a",
        totalStorageBytes = (256.0 * gib).toLong(),
        freeStorageBytes = (freeStorageGb * gib).toLong(),
        lowRamDevice = false,
        model = "POCO C85"
    )

    private fun phone(totalGb: Double, availGb: Double, freeGb: Double, lowRam: Boolean = false) = DeviceFacts(
        totalRamBytes = (totalGb * gib).toLong(),
        availRamBytes = (availGb * gib).toLong(),
        cores = 8,
        sdkInt = 35,
        abi = "arm64-v8a",
        totalStorageBytes = (256.0 * gib).toLong(),
        freeStorageBytes = (freeGb * gib).toLong(),
        lowRamDevice = lowRam
    )

    private fun installed(vararg tiers: String): (GgufPin) -> Boolean {
        val set = tiers.toSet()
        return { p -> p.tier in set }
    }

    /* ------------------------------------------------------------------ the rungs themselves */

    @Test
    fun the_ladder_is_ordered_and_every_rung_has_a_model_that_exists() {
        assertEquals(listOf("t0", "t1", "t2", "t3"), DeviceTier.LEVELS.map { it.id })
        for (i in 1 until DeviceTier.LEVELS.size) {
            val lower = DeviceTier.LEVELS[i - 1]
            val higher = DeviceTier.LEVELS[i]
            assertTrue("a rung must cost more RAM than the one below it", higher.pin.needFreeRamBytes >= lower.pin.needFreeRamBytes)
            assertTrue("a rung must not open a smaller context", higher.openCtx >= lower.openCtx)
            assertTrue("a rung must start at a higher total RAM", higher.minTotalRamBytes > lower.minTotalRamBytes)
        }
        for (level in DeviceTier.LEVELS) {
            assertTrue("every rung names a pinned file", level.pin.bytes > 0L)
            assertTrue("the open context cannot exceed the rung's ceiling", level.openCtx <= level.maxCtx)
        }
    }

    /* ------------------------------------------------------------------ the phone Fa has */

    @Test
    fun the_poco_c85_gets_the_economy_rung_and_the_one_point_seven_brain() {
        val plan = DeviceTier.plan(pocoC85(), installed = installed("1.7b"))
        assertEquals("t1", plan.level.id)
        assertEquals("t1", plan.ceilingLevel.id)
        assertEquals(BrainPins.TIER_MEDIUM, plan.pin.tier)
        assertEquals(BrainPins.TIER_MEDIUM, plan.runningTier())
        assertTrue(plan.installed)
        assertEquals(6, plan.threads)
        assertEquals(2048, plan.openCtx)
        assertEquals(DeviceTier.Sandbox.WASM, plan.sandbox)
        assertNull("the 4B is not an option on 7.4 GB, so nothing is offered as an upgrade", plan.upgrade)
    }

    @Test
    fun the_same_phone_after_a_heavy_app_takes_its_ram_steps_down_and_says_so() {
        val plan = DeviceTier.plan(
            pocoC85(availRamGb = 1.0),
            installed = installed("1.7b", "0.6b"),
            previousPin = BrainPins.TIER_MEDIUM
        )
        assertEquals("t0", plan.level.id)
        assertEquals(BrainPins.TIER_SMALL, plan.pin.tier)
        assertEquals("down", plan.moved)
        assertTrue("the screen has to say why the model got smaller", plan.notes.isNotEmpty())
    }

    @Test
    fun the_same_phone_after_the_app_closes_steps_back_up_to_where_it_was() {
        /* The direction that used to be impossible: a live reading may only have lowered the level. */
        val plan = DeviceTier.plan(
            pocoC85(availRamGb = 3.2),
            installed = installed("1.7b", "0.6b"),
            previousPin = BrainPins.TIER_SMALL
        )
        assertEquals("t1", plan.level.id)
        assertEquals(BrainPins.TIER_MEDIUM, plan.pin.tier)
        assertEquals("up", plan.moved)
    }

    /* ------------------------------------------------------------------ ceilings are physical */

    @Test
    fun a_four_gigabyte_phone_never_gets_the_big_brain_however_free_it_looks() {
        val plan = DeviceTier.plan(phone(3.7, availGb = 2.6, freeGb = 40.0), installed = installed("0.6b", "1.7b", "4b"))
        assertEquals("t0", plan.level.id)
        assertEquals(BrainPins.TIER_SMALL, plan.pin.tier)
    }

    @Test
    fun android_saying_low_ram_device_wins_over_a_big_total() {
        val plan = DeviceTier.plan(phone(7.4, availGb = 3.0, freeGb = 20.0, lowRam = true), installed = installed("1.7b"))
        assertEquals("t0", plan.level.id)
        assertEquals("t0", plan.ceilingLevel.id)
    }

    @Test
    fun a_twelve_gigabyte_phone_reaches_the_mid_rung_and_the_four_b_brain() {
        val plan = DeviceTier.plan(phone(11.4, availGb = 7.2, freeGb = 40.0), installed = installed("4b"))
        assertEquals("t2", plan.level.id)
        assertEquals(BrainPins.TIER_POWER, plan.pin.tier)
        assertTrue(plan.installed)
        assertEquals(DeviceTier.Sandbox.WASM_AND_SHELL, plan.sandbox)
    }

    @Test
    fun a_phone_that_upgraded_before_downloading_runs_what_it_has_and_offers_the_bigger_file() {
        /* The state right after buying a better phone: the rung says 4B, the disk still has 1.7B. */
        val plan = DeviceTier.plan(phone(11.4, availGb = 7.2, freeGb = 40.0), installed = installed("1.7b"))
        assertEquals("t2", plan.level.id)
        assertEquals(BrainPins.TIER_POWER, plan.pin.tier)
        assertFalse(plan.installed)
        assertEquals(BrainPins.TIER_MEDIUM, plan.runningTier())
        assertNotNull(plan.fallback)
        assertEquals(BrainPins.TIER_POWER, plan.upgrade?.tier)
        assertTrue(plan.notes.any { it.contains("4B") })
    }

    /* ------------------------------------------------------------------ storage is what is free */

    @Test
    fun the_shortfall_is_counted_above_the_reserve_floor() {
        val facts = phone(11.4, availGb = 7.2, freeGb = 3.0)
        val usable = 3L * gib - DeviceTier.RESERVE_BYTES
        assertEquals(
            "the 4B's 5,000,000,000 bytes minus what is usable",
            BrainPins.POWER.needDiskBytes() - usable,
            DeviceTier.shortfallBytes(facts, BrainPins.POWER)
        )
        /* Three gigabytes of free space is enough for the 1.7B, so the level is the economy one and
           nothing is missing: a shortfall is not reported when the phone can actually run the rung. */
        val plan = DeviceTier.plan(facts, installed = installed("1.7b"))
        assertEquals("t1", plan.level.id)
        assertNull(plan.upgrade)
        assertFalse("a full disk cannot carry the shell sandbox", plan.sandbox == DeviceTier.Sandbox.WASM_AND_SHELL)
    }

    @Test
    fun a_disk_too_small_for_any_model_keeps_the_light_rung_and_names_what_is_missing() {
        val facts = phone(11.4, availGb = 7.2, freeGb = 1.5)
        val plan = DeviceTier.plan(facts, installed = installed("1.7b"))
        assertEquals("t0", plan.level.id)
        assertTrue("the plan must say what is missing", plan.notes.any { it.contains("ناقص") })
        assertEquals(BrainPins.TIER_SMALL, plan.upgrade?.tier)
        assertTrue(DeviceTier.shortfallBytes(facts, BrainPins.SMALL) > 0L)
    }

    @Test
    fun the_reserve_floor_is_never_counted_as_usable_space() {
        val facts = phone(7.4, availGb = 3.0, freeGb = 0.8)
        assertEquals(0L, DeviceTier.usableStorage(facts))
        val facts2 = phone(7.4, availGb = 3.0, freeGb = 3.0)
        assertEquals(2L * 1024 * 1024 * 1024, DeviceTier.usableStorage(facts2))
    }

    /* ------------------------------------------------------------------ pressure and unknown reads */

    @Test
    fun memory_pressure_lowers_the_level_and_a_critical_signal_closes_the_model() {
        val low = DeviceTier.plan(pocoC85(), pressure = DeviceTier.Pressure.LOW, installed = installed("1.7b", "0.6b"))
        assertEquals("t0", low.level.id)
        assertTrue(low.notes.any { it.contains("ضغط") })

        val critical = DeviceTier.plan(pocoC85(), pressure = DeviceTier.Pressure.CRITICAL, installed = installed("1.7b"))
        assertEquals(0L, critical.ramBudgetBytes)
        assertEquals("t0", critical.level.id)
        assertTrue("a model is not kept just because its file is on disk", critical.closed)
        assertNull(critical.upgrade)
    }

    @Test
    fun the_trim_levels_android_sends_map_to_the_three_pressures() {
        assertEquals(DeviceTier.Pressure.NORMAL, DeviceTier.pressureFromTrim(0))
        assertEquals(DeviceTier.Pressure.LOW, DeviceTier.pressureFromTrim(5))
        assertEquals(DeviceTier.Pressure.LOW, DeviceTier.pressureFromTrim(10))
        assertEquals(DeviceTier.Pressure.CRITICAL, DeviceTier.pressureFromTrim(15))
        assertEquals(DeviceTier.Pressure.CRITICAL, DeviceTier.pressureFromTrim(80))
    }

    @Test
    fun an_unreadable_ram_reading_is_unknown_not_zero_and_the_plan_says_so() {
        val facts = DeviceFacts(
            totalRamBytes = (7.4 * gib).toLong(),
            availRamBytes = -1L,
            cores = 8,
            sdkInt = 35,
            abi = "arm64-v8a",
            totalStorageBytes = (256.0 * gib).toLong(),
            freeStorageBytes = (13.0 * gib).toLong(),
            lowRamDevice = false
        )
        assertFalse(facts.ramKnown())
        val plan = DeviceTier.plan(facts, installed = installed("1.7b"))
        assertTrue("it still picks from total RAM rather than giving up", plan.ramBudgetBytes > 0L)
        assertTrue(plan.notes.any { it.contains("الرام") })
    }

    /* ------------------------------------------------------------------ device change */

    @Test
    fun the_fingerprint_ignores_free_memory_and_catches_a_new_phone() {
        val a = pocoC85(availRamGb = 3.0, freeStorageGb = 13.0)
        val b = pocoC85(availRamGb = 0.9, freeStorageGb = 2.0)
        assertEquals("free RAM moving is not a new device", a.fingerprint(), b.fingerprint())
        assertFalse(DeviceTier.deviceChanged(a.fingerprint(), b))

        val bigger = phone(11.4, availGb = 7.0, freeGb = 40.0)
        assertTrue(DeviceTier.deviceChanged(a.fingerprint(), bigger))
        assertFalse("a first launch is not a change", DeviceTier.deviceChanged(null, a))
    }

    @Test
    fun the_plan_is_a_json_object_the_page_can_read() {
        val j = DeviceTier.plan(pocoC85(), installed = installed("1.7b")).json()
        assertTrue(j.startsWith("{"))
        assertTrue(j.endsWith("}"))
        assertTrue(j.contains("\"level\":\"t1\""))
        assertTrue(j.contains("\"runningTier\":\"1.7b\""))
        assertTrue(j.contains("\"sandbox\":\"WASM\""))
        assertTrue("no raw newline may reach a JSON string", !j.contains("\n"))
    }
}
