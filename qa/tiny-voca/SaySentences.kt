import com.builder.htmlapp.engine.tts.ArzPost
import com.builder.htmlapp.engine.tts.EspeakPhonemizer
import com.builder.htmlapp.engine.tts.TinyVocaEngine
import com.builder.htmlapp.engine.tts.TtsPins
import com.builder.htmlapp.engine.tts.TtsWav
import com.builder.htmlapp.tts.TinyVocaOrt
import java.io.File

/**
 * The five sentences from Fathy's order, through the classes that ship, to WAV files.
 *
 * Each input line is "<sentence>\t<ipa as the pinned fork printed it>"; the shell script produces
 * the IPA with the host build of the fork. Nothing here invents a phoneme: the chain is
 * EspeakPhonemizer (which runs ArzPost on every word) -> TinyVocaEngine -> the pinned graph.
 */
fun main(args: Array<String>) {
    val pairs = File(args[0])
    val outDir = File(args.getOrElse(1) { "/downloads" })
    val voice = args.getOrElse(2) { TtsPins.current().defaultVoice }
    val model = File(System.getenv("MODEL_CACHE") ?: "/tmp/tiny-voca.onnx")
    require(model.isFile) { "no model at $model (set MODEL_CACHE)" }
    val ort = TinyVocaOrt(model)
    var i = 0
    var bad = 0
    for (line in pairs.readLines()) {
        if (!line.contains("\t")) { continue }
        val cols = line.split("\t")
        val text = cols[0]
        val ipa = cols.getOrElse(1) { "" }
        if (ipa.isBlank()) { println("SKIP $text"); bad++; continue }
        i++
        val ph = EspeakPhonemizer { ipa }
        val engine = TinyVocaEngine(TtsPins.current(), ph, TinyVocaEngine.Runner { t, s, v, sp -> ort.run(t, s, v, sp) })
        try {
            val pcm = engine.synthesize(text, voice)
            val bytes = TtsWav.wav(pcm, engine.sampleRate)
            val check = TtsWav.check(bytes, engine.sampleRate)
            if (check.isNotEmpty()) { println("FAIL $i: $check"); bad++; continue }
            File(outDir, "nova-say-$i.wav").writeBytes(bytes)
            println("OK $i: ${pcm.size} samples = ${"%.2f".format(pcm.size / 24000.0)} s, peak ${TtsWav.peak(bytes)}, surface: ${ArzPost.surfaceLine(ipa)}")
        } catch (t: Throwable) {
            println("FAIL $i: $text -> ${t.message}")
            bad++
        }
    }
    ort.close()
    println(if (bad == 0) "PASS: $i sentences" else "FAIL: $bad of $i")
    if (bad != 0) kotlin.system.exitProcess(1)
}
