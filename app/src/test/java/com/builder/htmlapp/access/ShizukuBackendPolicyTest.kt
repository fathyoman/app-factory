package com.builder.htmlapp.access

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The second backend must not be able to run anything the first one could not.
 *
 * [ShizukuBackend] builds its command with [capabilityCommand] and then asks [AccessPolicy] before it
 * runs it, exactly like [AdbShellBackend]. Two things are checked here: that every capability still
 * produces a command the allowlist accepts (otherwise that capability would silently stop working on
 * the Shizuku path), and that a command the page invents through SHELL is still refused.
 */
class ShizukuBackendPolicyTest {

    private val args = mapOf(
        "pkg" to "com.example.app",
        "perm" to "android.permission.CAMERA",
        "op" to "SYSTEM_ALERT_WINDOW",
        "mode" to "allow",
        "ns" to "system",
        "key" to "screen_off_timeout",
        "value" to "600000",
        "what" to "wifi",
        "state" to "enable",
        "cmd" to "id",
    )

    @Test
    fun everyCapabilityBuildsACommandTheAllowlistAccepts() {
        for (capability in Capability.values()) {
            // START_ACTIVITY is the one capability whose argument is a component, not a package: the
            // allowlist requires "pkg/.Activity", and a bare package is refused on both doors.
            val arguments = if (capability == Capability.START_ACTIVITY) args + ("pkg" to "com.example.app/.MainActivity") else args
            val command = capabilityCommand(capability, arguments)
            assertTrue("$capability produced a command the bridge would refuse: $command", AccessPolicy.allowed(command))
        }
    }

    @Test
    fun aShellCommandThePageInventsIsStillRefused() {
        val invented = capabilityCommand(Capability.SHELL, mapOf("cmd" to "rm -rf /data/local/tmp/x"))
        assertEquals("rm -rf /data/local/tmp/x", invented)
        assertFalse(AccessPolicy.allowed(invented))
    }

    @Test
    fun aCapabilityWithMissingArgumentsCannotRunAtAll() {
        // Half a command is not a command: the allowlist refuses it, so neither door can run it.
        // Two capabilities take no package on purpose (a full package dump and the app list).
        val needsNoPackage = setOf(Capability.DUMP_PACKAGE, Capability.LIST_PACKAGES)
        for (capability in Capability.values()) {
            if (capability in needsNoPackage) continue
            val command = capabilityCommand(capability, emptyMap())
            assertFalse("$capability with no arguments was allowed: $command", AccessPolicy.allowed(command))
        }
    }

    @Test
    fun theBackendsAreDistinctDoors() {
        assertEquals("adb-shell", AdbShellBackend.name)
        assertEquals("shizuku", ShizukuBackend.name)
    }
}
