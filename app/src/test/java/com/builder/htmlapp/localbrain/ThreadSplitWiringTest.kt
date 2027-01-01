package com.builder.htmlapp.localbrain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The decode thread count and the prompt-pass thread count are two numbers now, and a phone that runs
 * both at six is slower than one that decodes at four and prompts at six. This test holds the wiring
 * that makes the split reachable, and the read-back that proves the engine took it:
 *
 *  - llama_jni.c must fill the two context fields from two different arguments;
 *  - it must ask llama.cpp what it kept, instead of reporting what it asked for;
 *  - every decode must run under the performance-core pin, because ggml builds its worker pool inside
 *    the decode call and a new thread inherits the affinity of the thread that creates it;
 *  - Kotlin must carry both numbers from the tier down to the JNI entry point.
 *
 * What a JVM test cannot do is measure. The numbers come from the device: the read-back writes one
 * NOVA_LLAMA line ("engine threads decode=... batch=... (asked .../...)") that a run on the phone is
 * checked against.
 */
class ThreadSplitWiringTest {
    private val jni = source("app/src/main/cpp-llama/llama_jni.c")
        ?: throw AssertionError("llama_jni.c not found")
    private val engine = source("app/src/main/java/com/builder/htmlapp/engine/JniLlamaEngine.kt")
        ?: throw AssertionError("JniLlamaEngine.kt not found")
    private val gguf = source("app/src/main/java/com/builder/htmlapp/localbrain/GgufEngine.kt")
        ?: throw AssertionError("GgufEngine.kt not found")
    private val brain = source("app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt")
        ?: throw AssertionError("NovaBrain.kt not found")

    @Test fun `decode and prompt threads are two different arguments`() {
        assertTrue("nativeInit must take both counts",
            jni.contains("jint threads_decode, jint threads_batch"))
        assertTrue("the decode count goes to n_threads",
            jni.contains("cp.n_threads = threads_decode;"))
        assertTrue("the prompt count goes to n_threads_batch",
            jni.contains("cp.n_threads_batch = threads_batch;"))
        assertFalse("one value for both is what made the decode pay the prompt count",
            jni.contains("cp.n_threads_batch = threads_decode") ||
                jni.contains("cp.n_threads_batch = threads;"))
    }

    @Test fun `the engine is asked what it kept`() {
        assertTrue("read the decode count back from the context", jni.contains("llama_n_threads(ctx)"))
        assertTrue("read the prompt count back from the context", jni.contains("llama_n_threads_batch(ctx)"))
        assertTrue("the read-back must be reachable from Kotlin", jni.contains("nativeThreadReport"))
        assertTrue("Kotlin must declare the entry point",
            engine.contains("external fun nativeThreadReport("))
        assertTrue("a mismatch must be visible in the log",
            jni.contains("engine kept different thread counts"))
        assertTrue("Kotlin must log what the engine reports",
            engine.contains("engine threads decode="))
    }

    @Test fun `every decode runs under the performance core pin`() {
        assertTrue("pin through sched_setaffinity", jni.contains("sched_setaffinity"))
        assertTrue("read the mask the phone already allows first", jni.contains("sched_getaffinity"))
        assertTrue("never widen the mask the cgroup allows", jni.contains("CPU_AND(&want, &want, &allowed)"))
        assertTrue("decodes go through the pinned wrapper", jni.contains("nova_decode_pinned(h->ctx"))
        assertFalse("no decode may bypass the wrapper",
            jni.contains("if (llama_decode(h->ctx, llama_batch_get_one(toks + i, cnt)) != 0)"))
        assertTrue("the thread gets its old mask back", jni.contains("nova_unpin(&saved)"))
        assertTrue("topology comes from the kernel",
            jni.contains("cpu_capacity") && jni.contains("cpuinfo_max_freq"))
        assertTrue("a single core is not a cluster", jni.contains("if (count < 2 || count >= seen) return 0;"))
    }

    @Test fun `both counts travel from the tier to the JNI entry point`() {
        assertTrue("the decode count is four",
            gguf.contains("const val DECODE_THREADS = 4"))
        assertTrue("and it is held under the prompt count",
            gguf.contains("fun decodeThreadsFor(batch: Int)"))
        assertTrue("the engine is built with both",
            gguf.contains("JniLlamaEngine(file, ctx, decodeThreads, verify, th)"))
        assertTrue("the bridge carries both",
            engine.contains("fun init(path: String, nCtx: Int, threads: Int, threadsBatch: Int): Long"))
        assertTrue("the entry point carries both",
            engine.contains("nativeInit(modelPath: String, nCtx: Int, threads: Int, threadsBatch: Int)"))
        assertTrue("a cached engine is keyed on both, or a stale count is handed back",
            engine.contains("\"|\" + threads + \"|\" + threadsBatch"))
    }

    @Test fun `the report shows the count the speed follows`() {
        assertTrue("the diagnostics keep the prompt count", brain.contains("out.put(\"threads\", batchThreads)"))
        assertTrue("and add the decode count", brain.contains("out.put(\"threadsDecode\""))
    }

    private fun source(rel: String): String? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val file = File(dir, rel)
            if (file.isFile) return file.readText()
            dir = dir.parentFile
        }
        return null
    }
}
