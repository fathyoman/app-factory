package com.builder.htmlapp.access

import com.builder.htmlapp.shizuku.ExecFailure
import com.builder.htmlapp.shizuku.FailureCode
import com.builder.htmlapp.shizuku.ShizukuExec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The router is what makes Shizuku safe to switch on: a command must never be lost because the
 * Shizuku door was closed, and must never run twice because a door failed halfway.
 */
class DoorRouterTest {

    private class FakeDoor(override val label: String) : Door {
        var probes = 0
        var attempts = 0
        var problem: ExecFailure? = null
        var answer: DoorAttempt = DoorAttempt(CapResult(true, "ran here", ""), false)
        var caps: Set<Capability> = setOf(Capability.SHELL)

        override fun available(): Set<Capability> = caps

        override fun probe(): ExecFailure? {
            probes++
            return problem
        }

        override fun attempt(capability: Capability, args: Map<String, String>): DoorAttempt {
            attempts++
            return answer
        }
    }

    private var now = 1_000L
    private val shizuku = FakeDoor("shizuku")
    private val bridge = FakeDoor("adb-shell").apply { answer = DoorAttempt(CapResult(true, "ran on bridge", ""), false) }
    private val router = DoorRouter(shizuku, bridge) { now }

    private val args = mapOf("cmd" to "id")

    @Test
    fun whenShizukuIsNotRunningTheBridgeRunsTheCommand() {
        shizuku.problem = ExecFailure(FailureCode.SHIZUKU_NOT_RUNNING)
        val result = router.run(Capability.SHELL, args)
        assertTrue(result.ok)
        assertEquals("ran on bridge", result.out)
        assertEquals(0, shizuku.attempts)
        assertEquals(1, bridge.attempts)
        assertEquals("adb-shell", router.name)
    }

    @Test
    fun whenShizukuIsUsableTheCommandGoesThroughIt() {
        val result = router.run(Capability.SHELL, args)
        assertTrue(result.ok)
        assertEquals("ran here", result.out)
        assertEquals(1, shizuku.attempts)
        assertEquals(0, bridge.attempts)
        assertEquals("shizuku", router.name)
    }

    @Test
    fun aMissingGrantFallsBackAndSaysWhatToDo() {
        shizuku.problem = ExecFailure(FailureCode.PERMISSION_DENIED)
        val result = router.run(Capability.SHELL, args)
        assertTrue("the command must still run", result.ok)
        val status = JSONObject(router.status().toString())
        assertEquals("adb-shell", status.getString("door"))
        assertEquals(ShizukuExec.PERMISSION_HINT, status.getString("note"))
    }

    @Test
    fun aCommandThatRanAndFailedIsNotSentToTheOtherDoor() {
        // A real answer from the phone: the package does not exist. Repeating it would be noise at
        // best and a second real action at worst.
        shizuku.answer = DoorAttempt(CapResult(false, "pm: no such package", "مش موجود"), false, "exec_failed")
        val result = router.run(Capability.GRANT_PERMISSION, mapOf("pkg" to "x", "perm" to "y"))
        assertFalse(result.ok)
        assertEquals("pm: no such package", result.out)
        assertEquals(1, shizuku.attempts)
        assertEquals(0, bridge.attempts)
    }

    @Test
    fun aCommandThatNeverRanFallsBackAndRunsExactlyOnce() {
        shizuku.answer = DoorAttempt(CapResult(false, "", "الشيزوكو مش متاحة"), true, FailureCode.NO_TRANSPORT.code)
        val result = router.run(Capability.SHELL, args)
        assertTrue(result.ok)
        assertEquals("ran on bridge", result.out)
        assertEquals("the Shizuku door was tried once", 1, shizuku.attempts)
        assertEquals("the command ran once, on the bridge", 1, bridge.attempts)
    }

    @Test
    fun aBinderThatDiesMidCallIsNotRepeatedAnywhere() {
        // safeToRetry is false for a binder that died during the call: the command may have started.
        shizuku.answer = DoorAttempt(CapResult(false, "", "خدمة التنفيذ مش بترد"), false, FailureCode.DEAD_BINDER.code)
        val result = router.run(Capability.FORCE_STOP, mapOf("pkg" to "com.example.app"))
        assertFalse(result.ok)
        assertEquals(1, shizuku.attempts)
        assertEquals("a command that may have run is never re-sent", 0, bridge.attempts)
    }

    @Test
    fun aDoorThatJustFailedIsSkippedForAWhileThenTriedAgain() {
        shizuku.problem = ExecFailure(FailureCode.SHIZUKU_NOT_RUNNING)
        router.run(Capability.SHELL, args)
        val probesAfterFirst = shizuku.probes

        // A command that provably never ran on Shizuku starts the skip window.
        shizuku.problem = null
        shizuku.answer = DoorAttempt(CapResult(false, "", "لسه مش جاهزة"), true, FailureCode.NO_TRANSPORT.code)
        now += 1_000L
        router.run(Capability.SHELL, args)
        assertEquals(1, shizuku.attempts)
        assertEquals(2, bridge.attempts)

        // Inside the skip window the door is not even asked, so no command waits on a bind.
        now += 5_000L
        router.run(Capability.SHELL, args)
        assertEquals(1, shizuku.attempts)
        assertEquals(3, bridge.attempts)

        // The window ends on its own and Shizuku is tried again.
        now += 120_000L
        router.run(Capability.SHELL, args)
        assertEquals(2, shizuku.attempts)
        assertTrue(shizuku.probes > probesAfterFirst)
    }

    @Test
    fun theStatusNamesTheDoorAndTheReason() {
        shizuku.problem = ExecFailure(FailureCode.SHIZUKU_MISSING)
        val status = JSONObject(router.status().toString())
        assertEquals("adb-shell", status.getString("door"))
        assertTrue(status.getString("why").isNotBlank())
        assertTrue(status.getString("note").contains("الشيزوكو"))
    }

    @Test
    fun aUsableShizukuHasNoNoteToShow() {
        val status = JSONObject(router.status().toString())
        assertEquals("shizuku", status.getString("door"))
        assertFalse(status.has("note"))
    }

    @Test
    fun theCapabilitySetIsTheUnionOfBothDoors() {
        shizuku.caps = setOf(Capability.SHELL)
        bridge.caps = setOf(Capability.GRANT_PERMISSION)
        assertEquals(setOf(Capability.SHELL, Capability.GRANT_PERMISSION), router.available())
    }

    @Test
    fun theBridgeIsTheLastDoorAndNeverAsksToBeRetried() {
        shizuku.problem = ExecFailure(FailureCode.SHIZUKU_NOT_RUNNING)
        bridge.answer = DoorAttempt(CapResult(false, "", "الجسر مش متوصل"), false)
        val result = router.run(Capability.SHELL, args)
        assertFalse(result.ok)
        assertEquals(1, bridge.attempts)
        assertEquals(0, shizuku.attempts)
    }
}
