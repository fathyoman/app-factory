package com.builder.htmlapp.engine.tts

import java.io.File

/**
 * What was checked, so a 27 MB hash is not recomputed on every start.
 *
 * The install gate used to look at the byte count only, so a file that was the right size and the
 * wrong bytes counted as installed and the engine loaded it. Checking the sha256 on every start is the
 * other extreme: hashing 27 MB on the main path costs more than it proves on a phone.
 *
 * The stamp is the middle: after a file has been verified, one line next to it records the size, the
 * modification time and the hash that was verified. A later start trusts the file while size and
 * modification time still match; anything else (no stamp, a file touched or replaced, an install from
 * before this existed) is "in doubt" and gets hashed again, once, and then stamped.
 *
 * The stamp is not a security boundary. It cannot stop someone who can already write into the app's
 * private folder; it stops the case that actually happens: a truncated or half-copied file that kept
 * its size, and a pin whose bytes changed under the same name.
 */
object TtsStamp {

    /** The line that sits beside [dest]. Never inside the file the engine loads. */
    fun stampFor(dest: File): File = File(dest.parentFile, dest.name + ".ok")

    private fun lineFor(dest: File, f: TtsPins.TtsFile, sha: String): String =
        dest.length().toString() + ":" + dest.lastModified().toString() + ":" +
            (if (f.hasHash()) sha else SIZE_ONLY)

    /** Records that [dest] was verified. [sha] is what was measured, not what the pin says. */
    fun write(dest: File, f: TtsPins.TtsFile, sha: String) {
        try {
            stampFor(dest).writeText(lineFor(dest, f, sha))
        } catch (e: Exception) {
            /* A stamp that cannot be written costs one extra hash next time; it never fails an install. */
        }
    }

    /**
     * True when the stamp still describes this exact file: same size, same modification time, and the
     * pinned hash when the pin has one. A file whose bytes were replaced without changing its size
     * still moves its modification time, which is the case this catches.
     */
    fun trusted(dest: File, f: TtsPins.TtsFile): Boolean {
        val stamp = stampFor(dest)
        if (!stamp.isFile || !dest.isFile) return false
        val want = try { stamp.readText().trim() } catch (e: Exception) { return false }
        return want == lineFor(dest, f, if (f.hasHash()) f.sha256 else SIZE_ONLY)
    }

    /**
     * The install gate for one file: present at the pinned size, and either still trusted by its stamp
     * or hashed right now (and then stamped). [hash] is injected so a test can count the work.
     */
    fun check(dest: File, f: TtsPins.TtsFile, hash: (File) -> String = { TtsDownload.sha256(it) }): Boolean {
        if (!dest.isFile || dest.length() != f.bytes) return false
        if (trusted(dest, f)) return true
        /* In doubt: hash it once. A pin with no hash can only be checked by size, and the stamp says so. */
        if (!f.hasHash()) { write(dest, f, SIZE_ONLY); return true }
        val got = try { hash(dest) } catch (e: Exception) { return false }
        if (!got.equals(f.sha256, ignoreCase = true)) return false
        write(dest, f, got)
        return true
    }

    const val SIZE_ONLY = "size-only"
}
