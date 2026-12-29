package com.nova.egyptian.tts

import android.content.Context
import java.io.File
import java.util.zip.ZipInputStream

/** Builds the model-matched Cairene G2P front end using the bundled arz eSpeak voice. */
object EgyptianPhonemizerFactory {
    @JvmStatic
    fun create(context: Context): EgyptianPhonemizer {
        check(ArzPhon.available()) { "libarzphon.so unavailable: ${ArzPhon.why()}" }
        val dataDir = File(context.filesDir, "tts/nova-egyptian-arz/espeak-ng-data")
        val dict = File(dataDir, "arz_dict")
        if (!dict.isFile) unpackData(context, dataDir)
        check(dict.isFile) { "Egyptian eSpeak data missing; build the module assets first" }

        val g2p = KemetoneG2P(object : KemetoneG2P.Phonemizer {
            override fun phonemize(text: String): String {
                return ArzPhon.phonemize(text, dataDir.absolutePath)
                    ?: throw IllegalStateException("Egyptian arz phonemizer failed: ${ArzPhon.why()}")
            }
        })
        fun asset(path: String): String = context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
        g2p.addLexicon("ق", asset("kemetone/lexicons/ق.tsv"))
        g2p.addLexicon("ث", asset("kemetone/lexicons/ث.tsv"))
        g2p.addLexicon("ذ", asset("kemetone/lexicons/ذ.tsv"))
        g2p.addLexicon("ظ", asset("kemetone/lexicons/ظ.tsv"))
        return EgyptianPhonemizer { text -> g2p.phonemize(text) }
    }

    private fun unpackData(context: Context, destinationDir: File) {
        val tmp = File(destinationDir.parentFile, destinationDir.name + ".tmp")
        tmp.deleteRecursively()
        check(tmp.mkdirs()) { "Cannot create Egyptian voice data directory" }
        context.assets.open("arz-esp.zip").use { raw ->
            ZipInputStream(raw).use { zip ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val out = File(tmp, entry.name)
                    check(out.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) { "Invalid asset path" }
                    if (entry.isDirectory) out.mkdirs() else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { sink ->
                            while (true) {
                                val n = zip.read(buffer)
                                if (n <= 0) break
                                sink.write(buffer, 0, n)
                            }
                        }
                    }
                }
            }
        }
        val extracted = File(tmp, "espeak-ng-data")
        check(File(extracted, "arz_dict").isFile) { "Bundled arz_dict is missing" }
        destinationDir.deleteRecursively()
        destinationDir.parentFile?.mkdirs()
        check(extracted.renameTo(destinationDir)) { "Cannot install Egyptian eSpeak data" }
        tmp.deleteRecursively()
    }
}
