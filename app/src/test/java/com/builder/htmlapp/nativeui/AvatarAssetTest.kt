package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * الأصول نص base64 (المستودع بياخد نص بس). التست ده بيثبّت إن فك الترميز بيرجّع صورة WebP متحركة
 * حقيقية: الهيدر `RIFF....WEBP`، والألفا متسجلة، وعدد الفريمات زي اللي في الحزمة.
 */
class AvatarAssetTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun bytes(name: String): ByteArray {
        val f = File(repoRoot(), "app/src/main/assets/avatar/$name")
        assertTrue("الأصل موجود: $name", f.isFile)
        return Base64.getMimeDecoder().decode(f.readText(Charsets.UTF_8))
    }

    private fun assertWebp(b: ByteArray, frames: Int) {
        assertEquals("RIFF", String(b.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("WEBP", String(b.copyOfRange(8, 12), Charsets.US_ASCII))
        val vp8x = indexOf(b, "VP8X".toByteArray(Charsets.US_ASCII))
        assertTrue("فيه راس VP8X", vp8x > 0)
        assertTrue("قناة ألفا متسجلة", (b[vp8x + 8].toInt() and 0x10) != 0)
        assertEquals("عدد الفريمات", frames, countOf(b, "ANMF".toByteArray(Charsets.US_ASCII)))
    }

    @Test
    fun theIdleAssetDecodesToAnAnimatedWebp() = assertWebp(bytes("avatar_idle.webp.b64"), 16)

    @Test
    fun theTalkAssetDecodesToAnAnimatedWebp() = assertWebp(bytes("avatar_talk.webp.b64"), 44)

    @Test
    fun theViewReadsTheBase64Names() {
        val view = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/nativeui/MonsterAvatarView.kt").readText()
        assertTrue(view.contains("\"avatar/avatar_idle.webp.b64\""))
        assertTrue(view.contains("\"avatar/avatar_talk.webp.b64\""))
        assertTrue("بيفك base64", view.contains("android.util.Base64.decode("))
        assertTrue("والمصدر من ByteBuffer", view.contains("ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))"))
    }

    private fun indexOf(hay: ByteArray, needle: ByteArray): Int {
        for (i in 0..hay.size - needle.size) {
            var ok = true
            for (j in needle.indices) if (hay[i + j] != needle[j]) { ok = false; break }
            if (ok) return i
        }
        return -1
    }

    private fun countOf(hay: ByteArray, needle: ByteArray): Int {
        var n = 0
        var i = 0
        while (i <= hay.size - needle.size) {
            if (indexOf(hay.copyOfRange(i, hay.size), needle) == 0) { n++; i += needle.size } else i++
        }
        return n
    }
}
