package com.builder.htmlapp.engine

import android.os.Build
import java.io.File
import java.io.FileOutputStream

/**
 * Keeps [PersonalMemory] on disk so it survives restarts and app updates. On the phone, point it at a
 * file in the app's private files dir (kept across upgrades; Android removes it only on uninstall or
 * when the owner clears app data). The file is always encrypted (AES-256-GCM via [MemoryCrypto]).
 * The key comes from the caller (Android Keystore wiring is a separate step).
 *
 * The write is atomic: the bytes go to a temp file in the same directory, are flushed to the disk,
 * and only then replace the real file. The old file is never deleted before the new one is complete,
 * so a crash or a full disk leaves the last good memory where it was instead of losing both.
 */
object PersonalMemoryStore {
    /** Returns false when the key is wrong, the file is damaged, or writing failed. Never throws. */
    fun save(mem: PersonalMemory, file: File, key: ByteArray): Boolean = try {
        val enc = MemoryCrypto.encrypt(key, mem.serialize().toByteArray(Charsets.UTF_8))
        val target = file.absoluteFile
        target.parentFile?.mkdirs()
        val tmp = File(target.absolutePath + ".tmp")
        /* 1) اكتب وافرش: الفلاش هو اللي بيمنع ملف نصه على القرص بعد انقطاع. */
        FileOutputStream(tmp).use { out ->
            out.write(enc)
            out.flush()
            out.fd.sync()
        }
        /* 2) استبدال ذري. لو فشل، الملف القديم لسه مكانه. */
        replace(tmp, target, enc.size.toLong())
    } catch (e: Exception) {
        try { File(file.absolutePath + ".tmp").delete() } catch (t: Throwable) {}
        false
    }

    /**
     * Rename over the target. `Files.move(ATOMIC_MOVE)` من API 26، وبعدها `renameTo` كخطة تانية
     * للأجهزة الأقدم. بيرجع true بس لو الملف النهائي بقى بالحجم المتوقع.
     */
    private fun replace(tmp: File, target: File, expect: Long): Boolean {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                java.nio.file.Files.move(
                    tmp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
                if (target.exists() && target.length() == expect) return true
            } catch (t: Throwable) {
                /* الخطة التانية تحت. */
            }
        }
        if (!tmp.exists()) return target.exists() && target.length() == expect
        if (!tmp.renameTo(target)) return false
        return target.exists() && target.length() == expect
    }

    /** Loads into [mem]. A missing file is an empty memory (true). A wrong key or damaged file returns false and leaves [mem] unchanged. */
    fun load(mem: PersonalMemory, file: File, key: ByteArray): Boolean {
        if (!file.exists()) return true
        val plain = try { MemoryCrypto.decrypt(key, file.readBytes()) } catch (e: Exception) { null } ?: return false
        mem.load(String(plain, Charsets.UTF_8))
        return true
    }

    /** Backup copy the owner controls: same encrypted format, written to the chosen private file. */
    fun exportTo(mem: PersonalMemory, target: File, key: ByteArray): Boolean = save(mem, target, key)

    /** Restores from a backup file. Entries are re-validated, so a tampered backup cannot add secrets. */
    fun importFrom(mem: PersonalMemory, source: File, key: ByteArray): Boolean {
        if (!source.exists()) return false
        return load(mem, source, key)
    }
}
