package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BrainInstallTest {

    @Test
    fun thePinIsTheFileTheBrainActuallyLoads() {
        assertEquals(LocalBrain.MODEL_NAME, BrainModelPin.FILE)
        assertEquals(ModelFileCheck.KNOWN_MODEL_BYTES, BrainModelPin.BYTES)
        assertTrue(BrainModelPin.url().contains(BrainModelPin.REVISION))
        assertTrue(BrainModelPin.url().startsWith("https://huggingface.co/"))
    }

    @Test
    fun readyNeedsBothTheCheckAndTheExactSize() {
        val ok = ModelFileCheck.Result(true, "", BrainModelPin.BYTES)
        assertTrue(BrainInstaller.inspect(true, BrainModelPin.BYTES, 0, ok, false).ready)
        // right header, wrong size: still not ready
        val short = BrainInstaller.inspect(true, BrainModelPin.BYTES - 1, 0, ok, false)
        assertFalse(short.ready)
        assertEquals(BrainModelState.FAILED, short.state)
        // right size, failed check: not ready either
        val bad = BrainInstaller.inspect(true, BrainModelPin.BYTES, 0, ModelFileCheck.Result(false, "bad header"), false)
        assertEquals(BrainModelState.FAILED, bad.state)
        assertTrue(bad.reason.contains("bad header"))
    }

    @Test
    fun statesCoverTheWholeStory() {
        assertEquals(BrainModelState.NOT_CONFIGURED, BrainInstaller.inspect(false, 0, 0, null, false).state)
        assertEquals(BrainModelState.ABSENT, BrainInstaller.inspect(true, 0, 0, null, false).state)
        assertEquals(BrainModelState.DOWNLOADING, BrainInstaller.inspect(true, 0, 1000, null, true).state)
        assertEquals(BrainModelState.PARTIAL, BrainInstaller.inspect(true, 0, 1000, null, false).state)
        val failed = BrainInstaller.inspect(true, 0, 0, null, false, "التوكن مرفوض")
        assertEquals(BrainModelState.FAILED, failed.state)
        assertTrue(failed.label.contains("التوكن مرفوض"))
    }

    @Test
    fun percentAndResumeFollowTheBytes() {
        val half = BrainInstaller.inspect(true, 0, BrainModelPin.BYTES / 2, null, false)
        assertEquals(50, half.percent)
        assertTrue(half.canResume)
        assertFalse(BrainInstaller.inspect(true, 0, 10, null, false).canResume)
        assertEquals(100, BrainInstaller.inspect(true, BrainModelPin.BYTES, 0, ModelFileCheck.Result(true, "", 0L), false).percent)
    }

    @Test
    fun aTruncatedFileFailsTheRealCheck() {
        val f = File.createTempFile("brain", ".litertlm")
        try {
            f.writeBytes(ByteArray(1024))
            val r = ModelFileCheck.check(f)
            assertFalse(r.ok)
            assertTrue(r.reason.contains("too small"))
        } finally {
            f.delete()
        }
    }

    @Test
    fun aWrongHeaderFailsAtTheRightSize() {
        val f = File.createTempFile("brain", ".litertlm")
        try {
            val bytes = ByteArray((50L * 1024 * 1024).toInt())
            "NOTLITERTLM".toByteArray().copyInto(bytes)
            f.writeBytes(bytes)
            val r = ModelFileCheck.check(f)
            assertFalse(r.ok)
            assertTrue(r.reason.contains("bad header"))
        } finally {
            f.delete()
        }
    }
}
