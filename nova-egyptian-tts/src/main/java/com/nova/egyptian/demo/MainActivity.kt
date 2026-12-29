package com.nova.egyptian.demo
import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import com.nova.egyptian.tts.EgyptianTts
import com.nova.egyptian.tts.KemetoneModelInstaller
import java.io.File
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var button: Button
    private lateinit var status: TextView
    private val sentences = listOf(
        "إزيك يا نوفا، عاملة إيه النهارده؟",
        "افتحيلي التطبيق ده، واستني لحد ما يشتغل.",
        "أنا رايح أجيب شوية حاجات من السوق وراجع بسرعة.",
        "الجو حر شوية، فخلينا نشغل المروحة ونقفل الشباك.",
        "لو سمحتي فكّريني بكرة الساعة تسعة الصبح عندي مشوار مهم."
    )
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply {
            text = "اضغط «اتكلم». أول مرة هينزّل الموديل (حوالي 125 ميجابايت)، وبعدها يشتغل من غير إنترنت."
            textSize = 18f; gravity = Gravity.CENTER; setPadding(24, 24, 24, 24)
        }
        button = Button(this).apply { text = "اتكلم"; textSize = 22f; setOnClickListener { runDemo() } }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(24, 24, 24, 24)
            addView(button, LinearLayout.LayoutParams(-1, -2))
            addView(status, LinearLayout.LayoutParams(-1, -2))
        }
        setContentView(ScrollView(this).apply { addView(layout) })
    }
    private fun runDemo() {
        button.isEnabled = false; status.text = "جاري تجهيز الصوت المصري..."
        executor.execute {
            var tts: EgyptianTts? = null
            try {
                val modelDir = File(filesDir, "tts/kemetone")
                KemetoneModelInstaller.install(modelDir)
                tts = EgyptianTts.open(this, modelDir)
                val timings = mutableListOf<Long>()
                sentences.forEachIndexed { i, sentence ->
                    val audio = tts.synthesizeToFile(sentence, File(cacheDir, "egyptian-demo-${i + 1}.wav"))
                    timings += audio.generationMs
                    tts.play(audio.wav, audio.sampleRate)
                    runOnUiThread { status.text = "تم تشغيل الجملة ${i + 1} من 5\nزمن التوليد: ${audio.generationMs} مللي ثانية" }
                }
                runOnUiThread { status.text = "انتهت الجمل الخمس. أزمنة التوليد: " +
                    timings.mapIndexed { i, ms -> "${i + 1}: ${ms}ms" }.joinToString("، ") }
            } catch (e: Exception) {
                runOnUiThread { status.text = "حصل خطأ: ${e.message}" }
            } finally {
                try { tts?.close() } catch (_: Exception) {}
                runOnUiThread { button.isEnabled = true }
            }
        }
    }
    override fun onDestroy() { executor.shutdownNow(); super.onDestroy() }
}
