package com.builder.htmlapp.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The result shape is the contract between the service process and every caller, so it is pinned here:
 * a command that ran and failed, a command that never started, and a command that hit its deadline
 * have to stay three different answers.
 */
class NovaExecOutputTest {

    @Test
    fun formatThenParseKeepsExitAndText() {
        val raw = ExecOutput.format(0, false, "2000\n")
        val parsed = ExecOutput.parse(raw)
        assertEquals(0, parsed.exit)
        assertFalse(parsed.timedOut)
        assertEquals("2000\n", parsed.text)
        assertTrue(parsed.ok)
    }

    @Test
    fun aNonZeroExitIsAFailureThatStillRan() {
        val parsed = ExecOutput.parse(ExecOutput.format(1, false, "pm: no such package\n"))
        assertFalse(parsed.ok)
        assertEquals(1, parsed.exit)
        assertFalse(parsed.launchFailed)
        assertFalse(parsed.cancelled)
    }

    @Test
    fun aDeadlineIsReportedSeparatelyFromTheExitCode() {
        val parsed = ExecOutput.parse(ExecOutput.format(-1, true, "still printing"))
        assertFalse(parsed.ok)
        assertTrue(parsed.timedOut)
        assertFalse(parsed.launchFailed)
    }

    @Test
    fun aLaunchFailureIsNotACommandThatRan() {
        val parsed = ExecOutput.parse(ExecOutput.format(ExecOutput.LAUNCH_FAILED, false, "launch failed: x"))
        assertTrue(parsed.launchFailed)
        assertFalse(parsed.ok)
    }

    @Test
    fun cancelHasItsOwnExitCode() {
        val parsed = ExecOutput.parse(ExecOutput.format(ExecOutput.CANCELLED_EXIT, false, "cancelled"))
        assertTrue(parsed.cancelled)
        assertFalse(parsed.ok)
    }

    @Test
    fun outputThatLooksLikeAHeaderStaysInTheBody() {
        val raw = ExecOutput.format(3, false, "exit=0\ntimeout=0\nnot a header\n")
        val parsed = ExecOutput.parse(raw)
        assertEquals(3, parsed.exit)
        assertFalse(parsed.timedOut)
        assertEquals("exit=0\ntimeout=0\nnot a header\n", parsed.text)
    }

    @Test
    fun aPayloadThatIsNotThisShapeKeepsEveryCharacter() {
        val parsed = ExecOutput.parse("completely unexpected")
        assertEquals(ExecOutput.LAUNCH_FAILED, parsed.exit)
        assertEquals("completely unexpected", parsed.text)
    }

    @Test
    fun anEmptyOutputIsStillAParseableResult() {
        val parsed = ExecOutput.parse(ExecOutput.format(0, false, ""))
        assertTrue(parsed.ok)
        assertEquals("", parsed.text)
    }
}
