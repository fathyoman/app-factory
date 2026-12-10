package com.builder.htmlapp.engine

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.util.concurrent.ConcurrentHashMap

/**
 * One writer per download target.
 *
 * Two taps on download used to open two writers on the same .part file: one truncated it while the
 * other hashed it, the loser deleted the path, and the winner's bytes went to an inode nothing could
 * reach. That is how a 4 GB download disappears with nothing to show for it.
 *
 * The guard is two layers because there are two ways to get a second writer: another thread in this
 * process, and another process after a restart. A map covers the first cheaply; an OS file lock on
 * "<target>.lock" covers both, and the OS drops it if the app is killed, so a force-stop cannot leave
 * a download permanently locked.
 */
object DownloadLock {

    private val held = ConcurrentHashMap<String, Boolean>()

    class Held internal constructor(
        private val key: String,
        private val channel: FileChannel,
        private val lock: FileLock
    ) : AutoCloseable {
        override fun close() {
            try { lock.release() } catch (_: Throwable) {}
            try { channel.close() } catch (_: Throwable) {}
            held.remove(key)
        }
    }

    /** The lock, or null when somebody else already holds it. Never blocks: a tap must answer now. */
    fun acquire(dest: File): Held? {
        val key = dest.absolutePath
        if (held.putIfAbsent(key, true) != null) return null
        val lockFile = File(dest.absolutePath + ".lock")
        var channel: FileChannel? = null
        return try {
            lockFile.parentFile?.mkdirs()
            channel = RandomAccessFile(lockFile, "rw").channel
            val l = channel.tryLock()
            if (l == null) {
                try { channel.close() } catch (_: Throwable) {}
                held.remove(key)
                null
            } else {
                Held(key, channel, l)
            }
        } catch (t: Throwable) {
            /* OverlappingFileLockException from a second thread in this process lands here too. */
            try { channel?.close() } catch (_: Throwable) {}
            held.remove(key)
            null
        }
    }
}
