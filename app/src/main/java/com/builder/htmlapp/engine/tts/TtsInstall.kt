package com.builder.htmlapp.engine.tts

import java.io.File

/**
 * Where the voice's files go, and what each one must be.
 *
 * The download itself is [TtsDownload]: it writes a `.part`, resumes from it when the opener can ask
 * for a range, verifies size and sha256, and only then renames. This adds the part that is specific to
 * a voice: the folder, the names and the hashes all come from [TtsPins], so nothing else invents a
 * path, and a file whose size or hash does not match the pin is refused before it can be loaded.
 *
 * Nothing here downloads by itself: [plan] states the work and the caller runs it, one step at a time,
 * so a half-installed voice can never look installed.
 */
object TtsInstall {

    /** One file to fetch: the pin, where it goes, and the URL pinned to the model's commit. */
    data class Step(val file: TtsPins.TtsFile, val dest: File, val url: String)

    /** The folder this model owns, under the app's private files dir. */
    fun dirFor(baseDir: File, model: TtsPins.TtsModel = TtsPins.default()): File =
        File(baseDir, model.dir)

    /** Every file the model needs, in the order it is fetched. */
    fun plan(baseDir: File, model: TtsPins.TtsModel = TtsPins.default()): List<Step> {
        val dir = dirFor(baseDir, model)
        return model.files.map { Step(it, File(dir, it.name), it.url(model)) }
    }

    /**
     * True only when every file is present, at the pinned size, and verified.
     *
     * The size alone was the whole gate, so a file of the right length and the wrong bytes counted as
     * installed and the engine loaded it. [TtsStamp] keeps that from turning into a hash of 27 MB on
     * every start: a file is trusted while its stamp still matches its size and modification time, and
     * anything in doubt is hashed once here and then stamped. [hash] is injected so a test can count it.
     */
    /* @JvmOverloads عشان NativeArz.java (جسر الصوت) بينادي installed(baseDir, model) من غير
       الـhash — من غيرها الكوتلن بيولّد التوقيع الكامل بس، وجافا ما بتلاقيش الدالة. */
    @JvmOverloads
    fun installed(
        baseDir: File,
        model: TtsPins.TtsModel = TtsPins.default(),
        hash: (File) -> String = { TtsDownload.sha256(it) }
    ): Boolean {
        val dir = dirFor(baseDir, model)
        return model.files.all { f -> TtsStamp.check(File(dir, f.name), f, hash) }
    }

    /** The files that are missing or the wrong size, for the line the screen shows. */
    fun missing(baseDir: File, model: TtsPins.TtsModel = TtsPins.default()): List<String> {
        val dir = dirFor(baseDir, model)
        return model.files.filter { f -> File(dir, f.name).let { !it.isFile || it.length() != f.bytes } }
            .map { it.name }
    }

    /**
     * One line: what is installed and what is not, named by file.
     *
     * The count used to read "2/2" in both cases, so a voice with both files missing looked the same
     * as a voice with both files present. The numbers stay, but the words say which case it is.
     */
    fun report(baseDir: File, model: TtsPins.TtsModel = TtsPins.default()): String {
        val total = model.files.size
        val miss = missing(baseDir, model)
        if (miss.isEmpty()) { return model.label + ": كل الملفات موجودة ومطابقة للحجم (" + total + " من " + total + ")." }
        val head = if (miss.size == total) {
            "مفيش ولا ملف من " + total + " موجود"
        } else {
            "ناقص " + miss.size + " من " + total
        }
        return model.label + ": " + head + " (" + miss.joinToString(", ") + ")."
    }
}
