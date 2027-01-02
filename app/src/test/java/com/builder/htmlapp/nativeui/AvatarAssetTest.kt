package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * الأصول نص base64 (المستودع بياخد نص بس). التست ده بيثبّت إن فك الترميز بيرجّع صور WebP حقيقية:
 * الهيدر `RIFF....WEBP`، والألفا متسجلة، والمقاس ١٢٨×١٤٤، وعدد الفريمات زي اللي في الحزمة.
 *
 * الحالات الأربعة: idle (بيرمش)، listening، thinking، talking. وطبقات الريج اللي الفك بيتحرك بيها
 * بالصوت الحقيقي (webp بلا فريمات، مقاس ١٩٢×٢٨٨).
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

    private fun assertWebp(b: ByteArray, width: Int, height: Int, frames: Int? = null) {
        assertEquals("RIFF", String(b.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("WEBP", String(b.copyOfRange(8, 12), Charsets.US_ASCII))
        val vp8x = indexOf(b, "VP8X".toByteArray(Charsets.US_ASCII))
        assertTrue("فيه راس VP8X", vp8x > 0)
        assertTrue("قناة ألفا متسجلة", (b[vp8x + 8].toInt() and 0x10) != 0)
        if (frames != null) assertEquals("عدد الفريمات", frames, countOf(b, "ANMF".toByteArray(Charsets.US_ASCII)))
        val (w, h) = canvas(b)
        assertEquals("عرض الصورة", width, w)
        assertEquals("ارتفاع الصورة", height, h)
    }

    /** مقاس اللوحة من راس VP8X: ٣ بايت لكل بُعد، والقيمة ناقص واحد. */
    private fun canvas(b: ByteArray): Pair<Int, Int> {
        val vp8x = indexOf(b, "VP8X".toByteArray(Charsets.US_ASCII))
        assertTrue("فيه راس VP8X", vp8x > 0)
        fun dim(at: Int): Int =
            ((b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or ((b[at + 2].toInt() and 0xFF) shl 16)) + 1
        return dim(vp8x + 12) to dim(vp8x + 15)
    }

    @Test
    fun theIdleAssetBlinksAndBreathes() = assertWebp(bytes("avatar_idle.webp.b64"), 128, 144, 30)

    @Test
    fun theTalkAssetLoopsTheMouth() = assertWebp(bytes("avatar_talk.webp.b64"), 128, 144, 24)

    @Test
    fun theListeningAssetExists() = assertWebp(bytes("avatar_listen.webp.b64"), 128, 144, 18)

    @Test
    fun theThinkingAssetExists() = assertWebp(bytes("avatar_think.webp.b64"), 128, 144, 18)

    @Test
    fun theGreetingPlaysOnce() = assertWebp(bytes("avatar_greet.webp.b64"), 128, 144, 19)

    @Test
    fun theLargerSetIsSharperAndSameLength() {
        assertWebp(bytes("avatar_idle_hd.webp.b64"), 192, 216, 30)
        assertWebp(bytes("avatar_talk_hd.webp.b64"), 192, 216, 24)
        assertWebp(bytes("avatar_listen_hd.webp.b64"), 192, 216, 18)
        assertWebp(bytes("avatar_think_hd.webp.b64"), 192, 216, 18)
        assertWebp(bytes("avatar_greet_hd.webp.b64"), 192, 216, 19)
    }

    @Test
    fun theFourMainStatesStayUnderAMegabyte() {
        val total = listOf("avatar_idle.webp.b64", "avatar_listen.webp.b64",
            "avatar_think.webp.b64", "avatar_talk.webp.b64").sumOf { bytes(it).size.toLong() }
        assertTrue("وزن الحالات الأربعة: $total بايت", total < 1_000_000L)
    }

    @Test
    fun theRigLayersAreTransparentStills() {
        for (name in listOf("avatar_rig_base.webp.b64", "avatar_rig_jaw.webp.b64", "avatar_rig_cavity.webp.b64")) {
            assertWebp(bytes(name), 192, 288)
        }
    }

    @Test
    fun theViewReadsTheBase64Names() {
        val view = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/nativeui/MonsterAvatarView.kt").readText()
        for (name in listOf("avatar_idle", "avatar_talk", "avatar_listen", "avatar_think", "avatar_greet")) {
            assertTrue("الحالة $name", view.contains("\"$name\""))
        }
        assertTrue("نسخة أكبر", view.contains("HD_SUFFIX"))
        assertTrue("واختيارها بالمقاس", view.contains("HD_MIN_WIDTH"))
        assertTrue("طبقات الريج", view.contains("\"avatar/avatar_rig_base.webp.b64\""))
        assertTrue("بيفك base64", view.contains("android.util.Base64.decode("))
        assertTrue("والمصدر من ByteBuffer", view.contains("ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))"))
        assertTrue("الفك بينزل بمقدار الصوت", view.contains("DROP_RATIO * base.height * jawLevel"))
    }


    @Test
    fun theTailIsItsOwnLayer() {
        val b = bytes("avatar_tail.webp.b64")
        assertWebp(b, 192, 288)
        assertEquals("طبقة ثابتة واحدة، الحركة من الكود", 0, countOf(b, "ANMF".toByteArray(Charsets.US_ASCII)))
    }

    @Test
    fun theViewDrawsTheTailPerState() {
        val view = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/nativeui/MonsterAvatarView.kt").readText()
        assertTrue(view.contains("ASSET_TAIL"))
        assertTrue("الديل بيتلف حوالين أصله", view.contains("canvas.rotate(tailAngle()"))
        assertTrue("رجة أسرع في الترحيب", view.contains("GREETING -> 9f * sin"))
        assertTrue("وتمايل بطيء في السكون", view.contains("IDLE -> 3.5f * sin"))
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
            var ok = true
            for (j in needle.indices) if (hay[i + j] != needle[j]) { ok = false; break }
            if (ok) { n++; i += needle.size } else i++
        }
        return n
    }
}
