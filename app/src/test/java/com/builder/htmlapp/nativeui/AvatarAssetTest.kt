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
 * بالصوت الحقيقي (webp بلا فريمات، مقاس ١٩٢×٢٨٨). المتحرك بيطلع بVP8X، واللقطة الثابتة بVP8L
 * وبس (من غير VP8X)، والاتنين بيسجلوا الألفا.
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
        if (frames == null) {
            // لقطة ثابتة: مفيش راس VP8X، والألفا مسجلة في هيدر VP8L نفسه
            assertTrue("قناة ألفا متسجلة", vp8lAlpha(b))
        } else {
            val vp8x = indexOf(b, "VP8X".toByteArray(Charsets.US_ASCII))
            assertTrue("فيه راس VP8X", vp8x > 0)
            assertTrue("قناة ألفا متسجلة", (b[vp8x + 8].toInt() and 0x10) != 0)
            assertEquals("عدد الفريمات", frames, countOf(b, "ANMF".toByteArray(Charsets.US_ASCII)))
        }
        val (w, h) = canvas(b)
        assertEquals("عرض الصورة", width, w)
        assertEquals("ارتفاع الصورة", height, h)
    }

    /**
     * هيدر VP8L للقطة الثابتة: fourcc ثم ٤ بايت مقاس، ثم التوقيع 0x2f، ثم ٣٢ بت:
     * ١٤ بت عرض و١٤ بت طول (ناقص واحد) وبت ألفا و٣ بت إصدار.
     */
    private fun vp8l(b: ByteArray): Triple<Boolean, Int, Int> {
        val at = indexOf(b, "VP8L".toByteArray(Charsets.US_ASCII))
        assertTrue("فيه راس VP8L", at > 0)
        assertTrue("توقيع VP8L", (b[at + 8].toInt() and 0xFF) == 0x2F)
        val v = (b[at + 9].toInt() and 0xFF) or
            ((b[at + 10].toInt() and 0xFF) shl 8) or
            ((b[at + 11].toInt() and 0xFF) shl 16) or
            ((b[at + 12].toInt() and 0xFF) shl 24)
        return Triple(((v ushr 28) and 1) == 1, (v and 0x3FFF) + 1, ((v ushr 14) and 0x3FFF) + 1)
    }

    private fun vp8lAlpha(b: ByteArray): Boolean = vp8l(b).first

    /** مقاس اللوحة من راس VP8X (٣ بايت لكل بُعد ناقص واحد)، أو من VP8L للقطات الثابتة. */
    private fun canvas(b: ByteArray): Pair<Int, Int> {
        val vp8x = indexOf(b, "VP8X".toByteArray(Charsets.US_ASCII))
        if (vp8x > 0) {
            fun dim(at: Int): Int =
                ((b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or ((b[at + 2].toInt() and 0xFF) shl 16)) + 1
            return dim(vp8x + 12) to dim(vp8x + 15)
        }
        val (_, w, h) = vp8l(b)
        return w to h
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

    /** الودان والعيون طبقات ثابتة لوحدها: الحركة من الكود، والطبقة نفسها صورة واحدة. */
    @Test
    fun theEarsAndEyesAreTheirOwnLayers() {
        for (name in listOf("avatar_rig_ear_l.webp.b64", "avatar_rig_ear_r.webp.b64",
                "avatar_rig_pupil_l.webp.b64", "avatar_rig_pupil_r.webp.b64")) {
            val b = bytes(name)
            assertWebp(b, 192, 288)
            assertEquals("طبقة ثابتة واحدة: $name", 0, countOf(b, "ANMF".toByteArray(Charsets.US_ASCII)))
        }
    }

    /** الريج بقى له ميل وهزة رأس مع الصوت، وودان بتتحرك، وعرض فك، وزحزحة عين. */
    @Test
    fun theRigMovesWithTheAudio() {
        val view = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/nativeui/MonsterAvatarView.kt").readText()
        for (name in listOf("RIG_EAR_L", "RIG_EAR_R", "RIG_PUPIL_L", "RIG_PUPIL_R")) {
            assertTrue("طبقة $name", view.contains(name))
        }
        assertTrue("ميل الراس مع الصوت", view.contains("jawLevel * 2.2f"))
        assertTrue("هزة الراس مع الصوت", view.contains("jawLevel * 1.6f"))
        assertTrue("عرض الفك مع الفتح", view.contains("JAW_WIDTH * jawLevel"))
        assertTrue("زحزحة العين", view.contains("GAZE_PX"))
        assertTrue("الودان بتلف حوالين مفصلها", view.contains("EAR_PIVOT_X_L"))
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
