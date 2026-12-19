package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A dropped download has to resume, and a server that ignores the Range has to be refused.
 *
 * The resume machinery was in ModelDownloader and tested there, but production never passed an
 * opener that sends a Range header: `openAt` defaulted to null, so after a drop the retry opened the
 * whole file again and appended it onto the part — a file that is neither the old bytes nor the new
 * ones, which then failed verification and started over.
 *
 * What a JVM test can state without a network: the header that is sent, the rule for which response
 * may be appended, and that a refused range is an IOException the downloader already handles.
 */
class HttpRangeTest {

    @Test
    fun the_range_header_asks_for_everything_after_the_part() {
        assertEquals("bytes=0-", HttpModelOpener.rangeHeader(0))
        assertEquals("bytes=1-", HttpModelOpener.rangeHeader(1))
        assertEquals("bytes=396705471-", HttpModelOpener.rangeHeader(396_705_471L))
    }

    @Test
    fun only_a_partial_response_may_be_appended() {
        assertTrue("206 is the partial answer a resume needs", HttpModelOpener.isPartial(206))
        assertFalse("200 carries the whole body", HttpModelOpener.isPartial(200))
        assertFalse("416 is a refused range, not a body", HttpModelOpener.isPartial(416))
        assertFalse(HttpModelOpener.isPartial(500))
    }

    @Test
    fun a_refused_range_is_the_exception_the_downloader_catches() {
        val e = ModelDownloader.RangeIgnored()
        assertTrue("the downloader catches RangeIgnored before the generic failure path",
            e is java.io.IOException)
    }

    @Test
    fun a_declared_length_must_be_the_bytes_that_are_missing() {
        assertTrue("the whole file when nothing is on disk", HttpModelOpener.lengthOk(1000, 1000))
        assertTrue("the rest of it on a resume", HttpModelOpener.lengthOk(400, 400))
        assertTrue("a server that states no length is not a liar", HttpModelOpener.lengthOk(-1, 400))
        assertFalse("a short body is refused before it reaches the part", HttpModelOpener.lengthOk(399, 400))
        assertFalse("and a long one too", HttpModelOpener.lengthOk(401, 400))
    }

    @Test
    fun the_production_downloader_passes_a_range_capable_checked_opener() {
        val src = source("app/src/main/java/com/builder/htmlapp/engine/ModelFetch.kt")
        assertTrue("ModelFetch.kt was not found from " + System.getProperty("user.dir"), src != null)
        val start = src!!.substringAfter("fun start(").substringBefore("fun destFor(")
        assertTrue("start() must hand the downloader a Range opener that checks the length: " + start.take(240),
            start.contains("HttpModelOpener.openChecked"))
        assertTrue("and it must reach ModelDownloader.download", start.contains("openAt = ranged"))
    }

    @Test
    fun the_brain_and_the_command_use_one_set_of_range_rules() {
        val brain = source("app/src/main/java/com/builder/htmlapp/localbrain/GgufBrain.kt")
        assertTrue(brain != null)
        val body = brain!!.substringAfter("private fun openRange(url: String, from: Long)")
            .substringBefore("}")
        assertTrue("GgufBrain must delegate to HttpModelOpener.openAt, not keep a second copy: " + body,
            body.contains("HttpModelOpener.openAt"))
    }

    private fun source(rel: String): String? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val f = File(dir, rel)
            if (f.isFile) return f.readText()
            dir = dir.parentFile
        }
        return null
    }
}
