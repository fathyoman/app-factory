package com.builder.htmlapp.access

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The register is the answer the owner reads instead of "not available", so two things are pinned
 * here: every row says what it needs and what to do about it, and the state matrix turns the right
 * sentence for each live combination of bridge, Shizuku, root and accessibility.
 */
class CapabilityRegistryTest {

    private fun live(
        sdk: Int = 34,
        paired: Boolean = false,
        bridge: Boolean = false,
        shizuku: Boolean = false,
        root: Boolean = false,
        a11y: Boolean = false
    ) = CapabilityRegistry.DeviceState(sdk, paired, bridge, shizuku, root, a11y)

    @Test
    fun everyRowSaysWhatItNeedsAndWhatToDo() {
        val entries = CapabilityRegistry.all()
        assertTrue("the register should cover the whole inventory", entries.size >= 35)
        assertEquals("ids must be unique", entries.size, entries.map { it.id }.toSet().size)
        for (e in entries) {
            assertTrue("${e.id} needs an Arabic name", e.title.any { it in '\u0600'..'\u06FF' })
            assertTrue("${e.id} needs an Arabic step", e.step.any { it in '\u0600'..'\u06FF' })
            assertTrue("${e.id} needs a risk", e.risk in setOf("read", "change", "destructive"))
            if (e.need == CapabilityRegistry.Need.SHELL && e.wired) {
                assertTrue("${e.id} is wired, so it must name its command shape", e.command.isNotBlank())
            }
        }
    }

    @Test
    fun self_management_capabilities_are_discoverable_and_have_real_requirements() {
        val ram = CapabilityRegistry.byId("ram_report")!!
        val cleanup = CapabilityRegistry.byId("ram_cleanup")!!
        val selfTest = CapabilityRegistry.byId("nova_self_test")!!
        val selfLog = CapabilityRegistry.byId("nova_self_log")!!
        val theme = CapabilityRegistry.byId("nova_theme")!!
        assertEquals(CapabilityRegistry.Need.SHELL, ram.need)
        assertEquals("dumpsys meminfo", ram.command)
        assertEquals("read", ram.risk)
        assertEquals(CapabilityRegistry.Need.SHELL, cleanup.need)
        assertEquals("am force-stop", cleanup.command)
        assertEquals("change", cleanup.risk)
        assertEquals(CapabilityRegistry.State.READY, CapabilityRegistry.state(theme, live()))
        assertEquals(CapabilityRegistry.Need.NONE, selfLog.need)
        assertEquals(CapabilityRegistry.Need.SHELL, selfTest.need)
    }

    @Test
    fun aShellCapabilityIsReadyWhenAnyDoorIsLive() {
        val entry = CapabilityRegistry.byId("grant_permission")!!
        assertEquals(CapabilityRegistry.State.NEEDS_SETUP, CapabilityRegistry.state(entry, live()))
        assertEquals(CapabilityRegistry.State.READY, CapabilityRegistry.state(entry, live(bridge = true)))
        assertEquals(CapabilityRegistry.State.READY, CapabilityRegistry.state(entry, live(shizuku = true)))
        assertEquals(
            "a rooted phone needs no rebuild",
            CapabilityRegistry.State.READY,
            CapabilityRegistry.state(entry, live(root = true))
        )
    }

    @Test
    fun androidTenSaysItNeedsAComputerInsteadOfConnectIt() {
        val entry = CapabilityRegistry.byId("grant_permission")!!
        assertEquals(
            CapabilityRegistry.State.NEEDS_COMPUTER,
            CapabilityRegistry.state(entry, live(sdk = 29))
        )
        // Once it has been paired with a computer, the message goes back to the ordinary one.
        assertEquals(
            CapabilityRegistry.State.NEEDS_SETUP,
            CapabilityRegistry.state(entry, live(sdk = 29, paired = true))
        )
    }

    @Test
    fun aRootCapabilitySaysRootAndNothingElse() {
        val entry = CapabilityRegistry.byId("read_wifi_passwords")!!
        assertEquals(CapabilityRegistry.State.NEEDS_ROOT, CapabilityRegistry.state(entry, live()))
        assertEquals(
            "a rooted phone with the capability still unwired is honest about that",
            CapabilityRegistry.State.NEEDS_WIRING,
            CapabilityRegistry.state(entry, live(root = true))
        )
        assertTrue(entry.step.contains("روت"))
    }

    @Test
    fun anUnwiredCapabilityIsNotReportedAsReady() {
        val entry = CapabilityRegistry.byId("tap_type_adb")!!
        assertEquals(CapabilityRegistry.State.NEEDS_WIRING, CapabilityRegistry.state(entry, live(bridge = true)))
    }

    @Test
    fun accessibilityCapabilitiesFollowTheService() {
        val entry = CapabilityRegistry.byId("read_screen")!!
        assertEquals(CapabilityRegistry.State.NEEDS_SETUP, CapabilityRegistry.state(entry, live()))
        assertEquals(CapabilityRegistry.State.READY, CapabilityRegistry.state(entry, live(a11y = true)))
    }

    @Test
    fun theSummaryCountsEveryRowExactlyOnce() {
        val counts = CapabilityRegistry.summary(live(bridge = true, a11y = true))
        assertEquals(CapabilityRegistry.all().size, counts.values.sum())
        assertTrue(counts["ready"]!! > 0)
        assertTrue(counts["needs_root"]!! > 0)
        assertFalse(counts.containsKey("missing"))
    }

    @Test
    fun everyShellCapabilityListsTheSameThreeDoors() {
        for (e in CapabilityRegistry.all().filter { it.need == CapabilityRegistry.Need.SHELL }) {
            assertEquals(listOf("wireless_debugging", "shizuku", "root"), CapabilityRegistry.doors(e))
        }
    }
}
