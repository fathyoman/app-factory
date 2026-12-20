package com.builder.htmlapp.engine.tts

import java.io.File

/**
 * Where the voice's files go, and what each one must be.
 *
 * The download itself is [com.builder.htmlapp.engine.ModelDownloader], which already writes a .part,
 * resumes, retries, checks the declared length, verifies size and sha256, and only then renames. This
 * adds the part that is specific to a voice: the folder, the names and the hashes all come from
 * [TtsPins], so nothing else invents a path, and a file whose size or hash does not match the pin is
 * refused before it can be loaded.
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

    /** True only when every file is present with the pinned size (the hash is checked on download). */
    fun installed(baseDir: File, model: TtsPins.TtsModel = TtsPins.default()): Boolean {
        val dir = dirFor(baseDir, model)
        return model.files.all { f -> File(dir, f.name).let { it.isFile && it.length() == f.bytes } }
    }

    /** The files that are missing or the wrong size, for the line the screen shows. */
    fun missing(baseDir: File, model: TtsPins.TtsModel = TtsPins.default()): List<String> {
        val dir = dirFor(baseDir, model)
        return model.files.filter { f -> File(dir, f.name).let { !it.isFile || it.length() != f.bytes } }
            .map { it.name }
    }

    /** One line: what is installed and what is not, named by file. */
    fun report(baseDir: File, model: TtsPins.TtsModel = TtsPins.default()): String {
        val miss = missing(baseDir, model)
        if (miss.isEmpty()) { return model.label + ": الملفات موجودة ومطابقة للحجم (" + model.files.size + "/" + model.files.size + ")." }
        return model.label + ": ناقص أو حجمه غلط " + miss.size + "/" + model.files.size + " (" + miss.joinToString(", ") + ")."
    }
}
