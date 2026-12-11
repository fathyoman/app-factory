package com.builder.htmlapp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.builder.htmlapp.engine.LlamaNative
import com.builder.htmlapp.engine.LocalLlamaClient
import java.io.File

/**
 * Debug-only: loads a small GGUF (Qwen2.5-0.5B-Instruct Q4_K_M, sha256 checked by the CI step) through the
 * real JNI entry points and times load + generation on the emulator. Numbers go to logcat tag NOVA_LLAMA_TEST.
 * The 1.5B default model was killed by the 3 GB emulator running out of memory, so the test uses the small model.
 * Emulator measurement only, never a phone claim. No goAsync(): its ~60 s limit would ANR mid-inference.
 */
class LlamaInferTestReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent) {
        Thread {
            var handle = 0L
            try {
                Log.i(TAG, "LLAMA_TEST_START")
                val model = File(ctx.filesDir, "llama/test-model.gguf")
                Log.i(TAG, "LLAMA_TEST_MODEL_BYTES=" + if (model.isFile) model.length() else -1)
                System.loadLibrary("nova_llama")
                Log.i(TAG, "LLAMA_TEST_LIB_LOADED")
                val t0 = SystemClock.elapsedRealtime()
                handle = LlamaNative.nativeInit(model.absolutePath, 512, 2)
                val loadMs = SystemClock.elapsedRealtime() - t0
                Log.i(TAG, "LLAMA_TEST_LOAD_MS=$loadMs handle_ok=" + (handle != 0L))
                if (handle == 0L) throw IllegalStateException("nativeInit returned 0")
                val prompt = LocalLlamaClient.chatMl("You are a calculator. Reply with the number only.", "What is 2+2?")
                var out: String? = null
                for (i in 1..2) {
                    val t1 = SystemClock.elapsedRealtime()
                    val bytes = LlamaNative.generate(handle, prompt, 32, com.builder.htmlapp.engine.SamplingParams.GREEDY)
                    val genMs = SystemClock.elapsedRealtime() - t1
                    out = if (bytes == null) null else String(bytes, Charsets.UTF_8)
                    Log.i(TAG, "LLAMA_TEST_GEN${i}_MS=$genMs max_tokens=32 out_bytes=" + (bytes?.size ?: -1))
                    Log.i(TAG, "LLAMA_TEST_OUT$i=" + (out ?: "null").replace("\n", " ").take(120))
                }
                // 2+2: the answer must contain a 4. Blank or unrelated output fails.
                if (out != null && out.contains("4")) Log.i(TAG, "LLAMA_TEST_PASS") else Log.e(TAG, "LLAMA_TEST_FAIL: expected a 4, got " + out)
            } catch (t: Throwable) {
                Log.e(TAG, "LLAMA_TEST_ERROR: $t")
            } finally {
                if (handle != 0L) try { LlamaNative.nativeFree(handle) } catch (_: Throwable) {}
                Log.i(TAG, "LLAMA_TEST_DONE")
            }
        }.start()
    }

    companion object { private const val TAG = "NOVA_LLAMA_TEST" }
}
