package com.builder.htmlapp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.builder.htmlapp.engine.LlamaNative
import com.builder.htmlapp.localbrain.Qwen3Prompt
import java.io.File

/**
 * Debug-only real-JNI inference test for the exact Qwen3-0.6B Q4 model pinned by BrainPins.SMALL.
 * This deliberately tests the production model and its Qwen3 chat format, not the unrelated
 * Qwen2.5-0.5B fixture previously used by the emulator script.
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
                handle = LlamaNative.nativeInit(model.absolutePath, 2048, 4, 6)
                val loadMs = SystemClock.elapsedRealtime() - t0
                Log.i(TAG, "LLAMA_TEST_LOAD_MS=$loadMs handle_ok=" + (handle != 0L))
                if (handle == 0L) throw IllegalStateException("nativeInit returned 0")

                val prompts = listOf(
                    Qwen3Prompt.build("You are a precise calculator. Reply with the number only.", "What is 2+2?"),
                    Qwen3Prompt.build("You are a precise calculator. Reply with the number only.", "What is 5+3?")
                )
                val expected = listOf("4", "8")
                val timings = mutableListOf<Long>()
                val outputs = mutableListOf<String>()
                for (i in prompts.indices) {
                    val t1 = SystemClock.elapsedRealtime()
                    val bytes = LlamaNative.generate(handle, prompts[i], 48, com.builder.htmlapp.engine.SamplingParams.GREEDY)
                    timings += SystemClock.elapsedRealtime() - t1
                    val out = if (bytes == null) "" else String(bytes, Charsets.UTF_8)
                    outputs += out
                    Log.i(TAG, "LLAMA_TEST_GEN${i + 1}_MS=${timings.last()} max_tokens=48 out_bytes=" + (bytes?.size ?: -1))
                    Log.i(TAG, "LLAMA_TEST_OUT${i + 1}=" + out.replace("\n", " ").take(160))
                }
                val passed = outputs.indices.all { Qwen3Prompt.clean(outputs[it]).trim().startsWith(expected[it]) }
                if (passed) Log.i(TAG, "LLAMA_TEST_PASS") else Log.e(TAG, "LLAMA_TEST_FAIL: expected 4 then 8, got " + outputs.joinToString(" | "))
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
