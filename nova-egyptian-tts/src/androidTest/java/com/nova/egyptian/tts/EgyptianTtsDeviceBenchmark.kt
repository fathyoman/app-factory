package com.nova.egyptian.tts

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Run on a real Android phone after building the Arz JNI library. Writes five WAV samples + CSV. */
@RunWith(AndroidJUnit4::class)
class EgyptianTtsDeviceBenchmark {
    @Test fun synthesizeFiveEgyptianSentencesAndRecordTimings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val modelDir = File(context.filesDir, "tts/kemetone")
        KemetoneModelInstaller.install(modelDir)
        val outputDir = File(context.getExternalFilesDir(null), "nova-egyptian-tts-samples")
        check(outputDir.mkdirs() || outputDir.isDirectory)

        val sentences = listOf(
            "إزيك يا نوفا، عاملة إيه النهارده؟",
            "افتحيلي التطبيق ده، واستني لحد ما يشتغل.",
            "أنا رايح أجيب شوية حاجات من السوق وراجع بسرعة.",
            "الجو حر شوية، فخلينا نشغل المروحة ونقفل الشباك.",
            "لو سمحتي فكّريني بكرة الساعة تسعة الصبح عندي مشوار مهم."
        )

        val openStart = System.nanoTime()
        val tts = EgyptianTts.open(context, modelDir)
        val openMs = (System.nanoTime() - openStart) / 1_000_000L
        try {
            val rows = mutableListOf("index,generation_ms,audio_ms,wav_bytes")
            var firstGenerationMs = -1L
            sentences.forEachIndexed { index, sentence ->
                val target = File(outputDir, "egyptian-${index + 1}.wav")
                val result = tts.synthesizeToFile(sentence, target)
                val audioMs = target.length() * 1000L / (result.sampleRate * 2L)
                if (index == 0) firstGenerationMs = result.generationMs
                rows += "${index + 1},${result.generationMs},$audioMs,${target.length()}"
                assertTrue("WAV missing: $target", target.isFile && target.length() > 44)
            }
            File(outputDir, "benchmark.csv").writeText(
                "model_open_ms,$openMs\nfirst_audio_total_ms,${openMs + firstGenerationMs}\nfirst_audio_under_1s,${openMs + firstGenerationMs < 1000}\n" + rows.joinToString("\n") + "\n"
            )
            assertTrue("first warm-up synthesis must finish; inspect benchmark.csv for the <1s target",
                rows.size == 6)
        } finally {
            tts.close()
        }
    }

}
