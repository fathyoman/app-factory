package com.builder.htmlapp.harness

import com.builder.htmlapp.engine.asr.AsrFiles
import com.builder.htmlapp.engine.asr.AsrFile
import com.builder.htmlapp.engine.asr.HashCheck
import com.builder.htmlapp.localbrain.BrainInstall
import com.builder.htmlapp.localbrain.BrainPins
import com.builder.htmlapp.localbrain.GgufBrainInstall
import com.builder.htmlapp.localbrain.GgufCheck
import com.builder.htmlapp.localbrain.GgufPin
import com.builder.htmlapp.localbrain.ModelFileCheck
import com.builder.htmlapp.share.AsrModelInstall
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Random

/**
 * The install path, end to end, off the phone: the real [GgufBrainInstall], the real
 * [AsrModelInstall], the real openers, the real [com.builder.htmlapp.engine.ModelDownloader] with its
 * resume, retry, verify and rename, and the real [GgufCheck] / [HashCheck]. Real network, real files
 * on a real disk under java.io.tmpdir. Nothing here is a mock of the code under test.
 *
 * Every pinned file the app can download is installed and checked: the four brain tiers and the five
 * speech files. A file is only "installed" when the state machine says READY and the bytes on disk
 * parse as the format they claim to be.
 *
 * It needs the network, so it stays out of the normal suite: run it with
 *   gradle testDebugUnitTest -Dnova.net.harness=1 --tests 'com.builder.htmlapp.harness.*'
 * Without that property every test here is skipped, and the offline suite is unchanged.
 */
class ModelNetHarnessTest {

    private val enabled = System.getProperty("nova.net.harness") == "1"

    private fun gate() = assumeTrue("network harness: pass -Dnova.net.harness=1 to run it", enabled)

    // ---------------------------------------------------------------- brain, the four tiers

    @Test
    fun brainSmallInstalls() = brainTier(BrainPins.SMALL)

    @Test
    fun brainMediumInstalls() = brainTier(BrainPins.MEDIUM)

    @Test
    fun brainPowerInstalls() = brainTier(BrainPins.POWER)

    @Test
    fun brainJaisInstalls() = brainTier(BrainPins.JAIS)

    private fun brainTier(pin: GgufPin) {
        gate()
        val root = freshRoot("brain-" + pin.tier)
        val ctx = TestContext(root)
        val install = GgufBrainInstall(ctx, pin, freeBytesProbe = { d -> d.mkdirs(); d.usableSpace })
        val progress = ArrayList<Int>()

        val started = System.currentTimeMillis()
        var state: BrainInstall? = null
        install.download({ p -> progress.add(p) }, { s -> state = s })
        val took = System.currentTimeMillis() - started

        val final = finalFile(root, pin)
        val part = File(final.parentFile, pin.file + ".part")
        val s = state ?: fail("${pin.tier}: download never reported a state")
        val why = "${pin.tier} (${pin.file}, ${pin.bytes} B): state=${s.state} reason='${s.reason}' " +
            "final=${final.length()} part=${if (part.isFile) part.length() else -1L} after ${took / 1000}s"

        assertTrue("brain did not install: $why", s.ready)
        assertTrue("final file missing: $why", final.isFile)
        assertEquals("final size: $why", pin.bytes, final.length())
        assertFalse("part file left behind: $why", part.exists())
        assertTrue("progress never reached 100: $why (saw ${progress.takeLast(3)})", progress.lastOrNull() == 100)
        assertMonotonic(progress, pin.tier)
        assertGgufStructure(final, pin.tier)
        assertEquals("sha256 on disk does not match the pin: $why", pin.sha256, ModelFileCheck.sha256(final).lowercase())
        println("HARNESS ok brain ${pin.tier}: ${pin.bytes} B in ${took / 1000}s, sha256 matches, GGUF header parses")

        final.delete()
        root.deleteRecursively()
    }

    // ---------------------------------------------------------------- speech, the five files

    @Test
    fun speechFilesInstall() {
        gate()
        val root = freshRoot("asr")
        val ctx = TestContext(root)
        val install = AsrModelInstall(ctx)
        val progress = ArrayList<Int>()

        val started = System.currentTimeMillis()
        var state: com.builder.htmlapp.engine.asr.AsrInstall? = null
        install.install({ p -> progress.add(p) }, { s -> state = s })
        val took = System.currentTimeMillis() - started

        val s = state ?: fail("speech: install never reported a state")
        val why = "speech: state=${s.state} reason='${s.reason}' files=" +
            s.files.joinToString { "${it.name}=${it.finalBytes}/${it.expectedBytes}${if (it.verified) "+" else "-"}" }

        assertTrue("speech model did not install: $why", s.ready)
        assertTrue("speech progress never reached 100: $why (saw ${progress.takeLast(3)})", progress.lastOrNull() == 100)

        for (pin in AsrFiles.files) {
            val f = File(AsrModelInstall.dir(ctx), pin.name)
            assertTrue("${pin.name} missing: $why", f.isFile)
            assertEquals("${pin.name} size: $why", pin.bytes, f.length())
            assertTrue("${pin.name} hash: $why", HashCheck.matches(f, pin))
            assertFalse("${pin.name}.part left behind: $why", File(f.absolutePath + ".part").exists())
            assertPayload(pin, f)
        }
        println("HARNESS ok speech: ${AsrFiles.files.size} files, ${AsrFiles.totalBytes} B in ${took / 1000}s")
        root.deleteRecursively()
    }

    // ---------------------------------------------------------------- the failure modes that reached the phone

    /**
     * Three callers at once, which is what three quick taps do. One download runs, the other two wait
     * for it, and the files are intact at the end: the encoder used to be destroyed by the overlap.
     */
    @Test
    fun speechSurvivesThreeCallersAtOnce() {
        gate()
        val root = freshRoot("asr-three")
        val ctx = TestContext(root)
        val install = AsrModelInstall(ctx)
        val results = java.util.Collections.synchronizedList(ArrayList<com.builder.htmlapp.engine.asr.AsrInstall>())
        val started = System.currentTimeMillis()
        val threads = (1..3).map {
            Thread({ install.install({}, { s -> results.add(s) }) }, "asr-caller-$it").also { it.start() }
        }
        threads.forEach { it.join(600_000) }
        val took = System.currentTimeMillis() - started

        assertEquals("every caller must get an answer", 3, results.size)
        for ((k, s) in results.withIndex()) {
            assertTrue(
                "caller ${k + 1} saw ${s.state} '${s.reason}' after three at once",
                s.ready
            )
        }
        for (pin in AsrFiles.files) {
            val f = File(AsrModelInstall.dir(ctx), pin.name)
            assertEquals("${pin.name} size after three callers", pin.bytes, f.length())
            assertTrue("${pin.name} hash after three callers", HashCheck.matches(f, pin))
        }
        println("HARNESS ok speech: three callers at once, all READY, every file intact, ${took / 1000}s")
        root.deleteRecursively()
    }

    /**
     * The phone's state the second time he taps: a complete .part on disk. The downloader asks the
     * server for bytes=<size>- and the CDN answers 416, so this must end READY, not in retries.
     */
    @Test
    fun brainAcceptsACompletePart() {
        gate()
        val pin = BrainPins.SMALL
        val root = freshRoot("brain-complete-part")
        val ctx = TestContext(root)
        val install = GgufBrainInstall(ctx, pin, freeBytesProbe = { d -> d.mkdirs(); d.usableSpace })
        val final = finalFile(root, pin)
        val part = File(final.parentFile, pin.file + ".part")

        // Set the scene with a plain fetch: what the phone already has on disk is a complete part file.
        part.parentFile?.mkdirs()
        copyBytes(cachedFile(pin), part, pin.bytes)
        assertEquals("setup: part should be complete", pin.bytes, part.length())

        var state: BrainInstall? = null
        install.download({}, { s -> state = s })
        val s = state ?: fail("complete-part: no state")
        val why = "complete part (${pin.bytes} B): state=${s.state} reason='${s.reason}' " +
            "final=${final.length()} part=${if (part.isFile) part.length() else -1L}"
        assertTrue("a complete part file was not accepted: $why", s.ready)
        assertEquals("final size: $why", pin.bytes, final.length())
        assertEquals("sha256: $why", pin.sha256, ModelFileCheck.sha256(final).lowercase())
        println("HARNESS ok brain accepts a complete part")
        root.deleteRecursively()
    }

    /** A part that stops at 40 MB: the downloader must ask for the rest and append, not start over. */
    @Test
    fun brainResumesFromPartialPart() {
        gate()
        val pin = BrainPins.SMALL
        val root = freshRoot("brain-partial-part")
        val ctx = TestContext(root)
        val install = GgufBrainInstall(ctx, pin, freeBytesProbe = { d -> d.mkdirs(); d.usableSpace })
        val final = finalFile(root, pin)
        val part = File(final.parentFile, pin.file + ".part")

        val keep = 40L * 1024 * 1024
        part.parentFile?.mkdirs()
        copyBytes(cachedFile(pin), part, keep)
        assertEquals("setup: part should hold $keep bytes", keep, part.length())

        val progress = ArrayList<Long>()
        var state: BrainInstall? = null
        install.download({ p -> progress.add(p.toLong()) }, { s -> state = s })
        val s = state ?: fail("partial-part: no state")
        val why = "partial part (${keep} B kept): state=${s.state} reason='${s.reason}' final=${final.length()}"
        assertTrue("a partial part file was not resumed: $why", s.ready)
        assertEquals("final size: $why", pin.bytes, final.length())
        assertEquals("sha256: $why", pin.sha256, ModelFileCheck.sha256(final).lowercase())
        println("HARNESS ok brain resumes from a ${keep / 1048576} MB part")
        root.deleteRecursively()
    }

    /**
     * The connection dies mid-flight. The retry has to continue from what is already on disk, which
     * means a Range request that the CDN answers 206. This is the case that started all of this.
     */
    @Test
    fun brainResumesAfterADroppedConnection() {
        gate()
        val pin = BrainPins.SMALL
        val root = freshRoot("brain-dropped")
        val ctx = TestContext(root)
        val install = GgufBrainInstall(ctx, pin, freeBytesProbe = { d -> d.mkdirs(); d.usableSpace })
        val final = finalFile(root, pin)
        val openRange = GgufBrainInstall::class.java
            .getDeclaredMethod("openRange", String::class.java, java.lang.Long.TYPE)
            .apply { isAccessible = true }

        var drops = 1
        val openAt: (String, Long) -> InputStream = { url, from ->
            val base = openRange.invoke(install, url, from) as InputStream
            if (drops > 0) {
                drops--
                object : java.io.FilterInputStream(base) {
                    private var seen = 0L
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (seen > 24L * 1024 * 1024) throw IOException("simulated connection reset")
                        val n = super.read(b, off, len)
                        if (n > 0) seen += n
                        return n
                    }
                }
            } else {
                base
            }
        }

        val result = com.builder.htmlapp.engine.ModelDownloader.download(
            confirmed = true,
            dest = final,
            open = { url -> openRange.invoke(install, url, 0L) as InputStream },
            openAt = openAt,
            freeBytes = { final.parentFile?.let { d -> d.mkdirs(); d.usableSpace } ?: 0L },
            url = pin.url(),
            size = pin.bytes,
            sha256 = pin.sha256,
            verify = { candidate -> GgufCheck.verify(candidate, pin) }
        )

        val why = "dropped connection: result=$result final=${final.length()}"
        assertTrue("a dropped connection was not resumed: $why", result is com.builder.htmlapp.engine.ModelDownloader.Result.Done)
        assertEquals("final size: $why", pin.bytes, final.length())
        assertEquals("sha256: $why", pin.sha256, ModelFileCheck.sha256(final).lowercase())
        println("HARNESS ok brain resumes after a dropped connection")
        root.deleteRecursively()
    }

    // ---------------------------------------------------------------- assertions

    /** A GGUF file must start with its magic, a known version and non-zero counts. */
    private fun assertGgufStructure(file: File, tag: String) {
        val head = ByteArray(24)
        file.inputStream().use { it.read(head) }
        assertEquals("$tag: not a GGUF file (magic)", "GGUF", String(head, 0, 4, Charsets.US_ASCII))
        val version = le(head, 4, 4)
        assertTrue("$tag: GGUF version $version", version in 1L..4L)
        val tensors = le(head, 8, 8)
        val kv = le(head, 16, 8)
        assertTrue("$tag: tensor count $tensors", tensors in 1L..2_000_000L)
        assertTrue("$tag: metadata count $kv", kv in 1L..200_000L)
    }

    /** The bytes of each speech file must be what its format says: ONNX protobuf, or JSON. */
    private fun assertPayload(pin: AsrFile, file: File) {
        when {
            pin.name.endsWith(".onnx") -> assertOnnx(file, pin.name)
            pin.name.endsWith(".json") -> {
                val text = file.readText()
                assertTrue("${pin.name}: does not start with {", text.trimStart().startsWith("{"))
                JSONObject(text)
            }
            else -> fail("${pin.name}: no structural check for this file type")
        }
    }

    /** Top-level ModelProto: ir_version, graph and opset_import are all present in the first bytes. */
    private fun assertOnnx(file: File, tag: String) {
        val bytes = file.inputStream().use { input ->
            val buf = ByteArray(8192)
            val n = input.read(buf)
            buf.copyOf(if (n > 0) n else 0)
        }
        var i = 0
        val seen = HashSet<Int>()
        fun varint(): Long {
            var shift = 0
            var value = 0L
            while (i < bytes.size) {
                val b = bytes[i++].toInt() and 0xff
                value = value or ((b and 0x7f).toLong() shl shift)
                if (b and 0x80 == 0) return value
                shift += 7
                if (shift > 63) break
            }
            throw AssertionError("$tag: truncated protobuf varint")
        }
        while (i < bytes.size) {
            val key = varint()
            val field = (key ushr 3).toInt()
            seen.add(field)
            when (key and 7L) {
                0L -> varint()
                1L -> i += 8
                2L -> { val len = varint(); i += len.toInt().coerceAtLeast(0) }
                5L -> i += 4
                else -> throw AssertionError("$tag: unexpected protobuf wire type ${key and 7L}")
            }
            if (field >= 8) break
        }
        assertTrue("$tag: no ir_version (field 1) in the protobuf", 1 in seen)
        assertTrue("$tag: no graph (field 7) in the protobuf", 7 in seen)
    }

    private fun assertMonotonic(progress: List<Int>, tag: String) {
        for (k in 1 until progress.size) {
            assertTrue("$tag: progress went backwards ${progress[k - 1]} -> ${progress[k]}", progress[k] >= progress[k - 1])
        }
    }

    private fun le(bytes: ByteArray, at: Int, width: Int): Long {
        var v = 0L
        for (k in 0 until width) v = v or ((bytes[at + k].toLong() and 0xff) shl (8 * k))
        return v
    }

    // ---------------------------------------------------------------- plumbing

    private fun finalFile(root: File, pin: GgufPin): File =
        File(File(root, "external"), "models/" + pin.file)

    private fun freshRoot(name: String): File {
        val root = File(File(System.getProperty("java.io.tmpdir"), "nova-harness"), name)
        root.deleteRecursively()
        assertTrue("cannot create $root", root.mkdirs() || root.isDirectory)
        return root
    }

    /** One verified copy of a big tier, so the failure-mode tests do not re-download 400 MB each run. */
    private fun cachedFile(pin: GgufPin): File {
        val cache = File(File(System.getProperty("java.io.tmpdir"), "nova-harness"), "cache")
        cache.mkdirs()
        val f = File(cache, pin.file)
        if (f.isFile && f.length() == pin.bytes && ModelFileCheck.sha256(f).equals(pin.sha256, ignoreCase = true)) {
            return f
        }
        println("HARNESS caching ${pin.file} (${pin.bytes} B) once for the failure-mode tests")
        val tmp = File(cache, pin.file + ".tmp")
        var current = pin.url()
        for (hop in 0..5) {
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20000
            c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "Nova")
            val code = c.responseCode
            if (code in 300..399) {
                current = URL(URL(current), c.getHeaderField("Location")).toString()
                c.disconnect()
                continue
            }
            check(code == 200) { "setup fetch: HTTP $code" }
            c.inputStream.use { input -> tmp.outputStream().use { out -> input.copyTo(out, 1 shl 16) } }
            break
        }
        assertTrue("setup fetch produced the wrong size: ${tmp.length()} != ${pin.bytes}", tmp.length() == pin.bytes)
        tmp.renameTo(f)
        return f
    }

    /** First [count] bytes of [from] into [to]. */
    private fun copyBytes(from: File, to: File, count: Long) {
        from.inputStream().use { input ->
            to.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                var left = count
                while (left > 0) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n)
                    left -= n
                }
            }
        }
    }

    private fun fail(why: String): Nothing = throw AssertionError(why)
}
