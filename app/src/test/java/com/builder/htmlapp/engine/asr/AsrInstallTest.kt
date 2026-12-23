package com.builder.htmlapp.engine.asr

import com.builder.htmlapp.engine.asr.AsrFiles
import com.builder.htmlapp.engine.asr.AsrInstaller
import com.builder.htmlapp.engine.asr.AsrState
import com.builder.htmlapp.engine.asr.HashAlgo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrInstallTest {

    private val pins = AsrFiles.files

    private fun allVerified() = pins.map { it.name }.toSet()

    private fun disk(partials: Map<String, Long> = emptyMap(), finals: Map<String, Long> = emptyMap()) =
        pins.associate { it.name to ((finals[it.name] ?: 0L) to (partials[it.name] ?: 0L)) }

    @Test fun manifestIsTheInt8SetOnly() {
        assertEquals(5, pins.size)
        assertTrue(pins.none { it.name == AsrFiles.FP32_ENCODER })
        assertFalse(AsrFiles.allowed(AsrFiles.FP32_ENCODER))
        assertTrue(AsrFiles.allowed("encoder.int8.onnx"))
        assertEquals(71_830_395L, AsrFiles.totalBytes)
    }

    @Test fun theThreeOnnxFilesAreSha256AndTheTwoJsonFilesAreGitSha1() {
        val sha256 = pins.filter { it.algo == HashAlgo.SHA256 }.map { it.name }
        val sha1 = pins.filter { it.algo == HashAlgo.GIT_SHA1 }.map { it.name }
        assertEquals(listOf("encoder.int8.onnx", "decoder.onnx", "joiner.onnx"), sha256)
        assertEquals(listOf("tokenizer_bpe1024.json", "config.json"), sha1)
        assertTrue(pins.filter { it.algo == HashAlgo.SHA256 }.all { it.hash.length == 64 })
        assertTrue(pins.filter { it.algo == HashAlgo.GIT_SHA1 }.all { it.hash.length == 40 })
    }

    @Test fun urlsArePinnedToTheRevision() {
        val u = AsrFiles.url(pins.first())
        assertEquals(
            "https://huggingface.co/oddadmix/Nawah-ASR-60M-Max-Arabic-ONNX/resolve/1fefe017350e857c7d2449f9c9b4547a0e49f72c/encoder.int8.onnx",
            u
        )
        assertTrue(pins.all { AsrFiles.url(it).contains(AsrFiles.REVISION) })
    }

    @Test fun nothingConfiguredIsShownNotGuessed() {
        val s = AsrInstaller.inspect(false, pins, emptyMap(), emptySet(), false)
        assertEquals(AsrState.NOT_CONFIGURED, s.state)
        assertFalse(s.ready)
    }

    @Test fun readyOnlyWhenEveryFileVerifies() {
        val s = AsrInstaller.inspect(true, pins, disk(finals = pins.associate { it.name to it.bytes }), allVerified(), false)
        assertEquals(AsrState.READY, s.state)
        assertTrue(s.ready)
        assertEquals(100, s.percent)
        assertNull(s.nextFile)

        val missingOne = allVerified() - "config.json"
        val partial = AsrInstaller.inspect(true, pins, disk(finals = pins.associate { it.name to it.bytes }), missingOne, false)
        assertEquals(AsrState.FAILED, partial.state) // bytes present but unverified is not ready
        assertFalse(partial.ready)
        assertEquals("config.json", partial.nextFile?.name)
    }

    @Test fun nextFileFollowsThePinOrder() {
        val onlyEncoder = setOf("encoder.int8.onnx")
        val s = AsrInstaller.inspect(true, pins, disk(finals = mapOf("encoder.int8.onnx" to pins[0].bytes)), onlyEncoder, false)
        assertEquals("decoder.onnx", s.nextFile?.name)
    }

    @Test fun percentCountsAllFiveFiles() {
        val s = AsrInstaller.inspect(true, pins, disk(partials = mapOf("encoder.int8.onnx" to 30_000_000L)), emptySet(), false)
        assertEquals(AsrState.PARTIAL, s.state)
        assertEquals(41, s.percent)
        assertTrue(s.canResume)
        assertTrue(AsrInstaller.logLine(s).contains("41"))
    }

    @Test fun resumeIsPerFileAndRefusesTinyPartials() {
        assertEquals(0L, AsrInstaller.resumeFrom(0L, 61_802_504L))
        assertEquals(0L, AsrInstaller.resumeFrom(1024L, 61_802_504L))
        assertEquals(10_000_000L, AsrInstaller.resumeFrom(10_000_000L, 61_802_504L))
        assertEquals(0L, AsrInstaller.resumeFrom(61_802_504L, 61_802_504L))
        // a small file can never reach the 64 KB floor, so it always restarts: harmless at 9 KB
        assertEquals(0L, AsrInstaller.resumeFrom(9_000L, 9_689L))
    }

    @Test fun failureKeepsPartialsForTheNextTry() {
        val s = AsrInstaller.inspect(
            true, pins,
            disk(partials = mapOf("encoder.int8.onnx" to 20_000_000L)),
            emptySet(), false, "HTTP 503"
        )
        assertEquals(AsrState.FAILED, s.state)
        assertEquals("HTTP 503", s.reason)
        assertTrue(s.canResume)
        assertTrue(AsrInstaller.logLine(s).contains("فشل"))
    }

    @Test fun audioStillSendsInEveryStateThatIsNotReady() {
        val cases = listOf(
            AsrInstaller.inspect(false, pins, emptyMap(), emptySet(), false),
            AsrInstaller.inspect(true, pins, emptyMap(), emptySet(), false),
            AsrInstaller.inspect(true, pins, disk(partials = mapOf("encoder.int8.onnx" to 20_000_000L)), emptySet(), false),
            AsrInstaller.inspect(true, pins, emptyMap(), emptySet(), true),
            AsrInstaller.inspect(true, pins, emptyMap(), emptySet(), false, "boom")
        )
        for (c in cases) {
            assertFalse(c.ready)
            assertTrue(AsrInstaller.logLine(c).isNotEmpty())
        }
    }

    @Test
    fun the_line_does_not_claim_the_voice_leaves_when_it_does_not() {
        val s = AsrInstall(AsrState.ABSENT, listOf(FileState("m.onnx", 71830395L, 0L, 0L, false)), "")
        assertFalse("dictation says the audio leaves: " + AsrInstaller.logLine(s), AsrInstaller.logLine(s).contains("الصوت بيتبعت"))
        assertTrue(AsrInstaller.logLine(s).contains("مفيش صوت"))
        assertTrue("the share path must say it sends", AsrInstaller.logLine(s, audioLeaves = true).contains("الصوت بيتبعت"))
    }
}
