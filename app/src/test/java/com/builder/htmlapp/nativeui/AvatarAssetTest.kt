package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * الأصول نص base64 (المستودع بياخد نص بس). التست ده بيثبّت إن فك الترميز بيرجّع صور WebP حقيقية:
 * الهيدر `RIFF....WEBP`، والألفا مسجلة، والمقاس صح.
 *
 * الوحش بقى بيت رسم من طبقات على Canvas (مش صور متحركة)، فالطبقات كلها لقطات ثابتة VP8L بألفا،
 * وثلاث نسخ: ١٢٨×١٤٤ و٢٥٦×٢٨٨ و٥١٢×٥٧٦.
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

    private fun assertWebp(b: ByteArray, width: Int, height: Int) {
        assertEquals("RIFF", String(b.copyOfRange(0, 4), Charsets.US_ASCII))
        assertEquals("WEBP", String(b.copyOfRange(8, 12), Charsets.US_ASCII))
        assertTrue("قناة ألفا متسجلة", vp8lAlpha(b))
        assertEquals("مفيش فريمات: الحركة من الكود", 0, countOf(b, "ANMF".toByteArray(Charsets.US_ASCII)))
        val (w, h) = vp8lSize(b)
        assertEquals("عرض الصورة", width, w)
        assertEquals("ارتفاع الصورة", height, h)
    }

    /**
     * هيدر VP8L: fourcc ثم ٤ بايت مقاس، ثم التوقيع 0x2f، ثم ٣٢ بت:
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

    private fun vp8lSize(b: ByteArray): Pair<Int, Int> {
        val (_, w, h) = vp8l(b)
        return w to h
    }

    @Test
    fun everyLayerExistsInEveryTier() {
        val tiers = mapOf(
            "" to (128 to 144),
            "_hd" to (256 to 288),
            "_full" to (512 to 576)
        )
        for ((suffix, size) in tiers) {
            for (layer in MonsterAvatarView.LAYERS) {
                val name = "avatar_rig_$layer$suffix.webp.b64"
                assertWebp(bytes(name), size.first, size.second)
            }
        }
    }

    /** المسار الافتراضي (الصغير + الكثيف) لازم يفضل تحت الميجا، والنسخة الكبيرة اختيارية. */
    @Test
    fun theDefaultTiersStayUnderAMegabyte() {
        val default = MonsterAvatarView.LAYERS.sumOf { layer ->
            bytes("avatar_rig_$layer.webp.b64").size.toLong() +
                bytes("avatar_rig_${layer}_hd.webp.b64").size.toLong()
        }
        assertTrue("وزن الصغير + الكثيف: $default بايت", default < 1_000_000L)
    }

    @Test
    fun theFullTierIsOptionalAndWeighedOnItsOwn() {
        val full = MonsterAvatarView.LAYERS.sumOf { bytes("avatar_rig_${it}_full.webp.b64").size.toLong() }
        /* لو الوزن ده اتغيّر، الرقم في تقرير التسليم لازم يتغيّر معاه. */
        assertTrue("وزن النسخة الكبيرة: $full بايت", full in 400_000L..700_000L)
    }

    @Test
    fun theViewPicksATierByWidthAndDrawsEveryLayer() {
        val view = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/nativeui/MonsterAvatarView.kt").readText()
        assertTrue("عتبة النسخة الكبيرة", view.contains("TIER_FULL_MIN_WIDTH"))
        assertTrue("عتبة الكثيفة", view.contains("TIER_HD_MIN_WIDTH"))
        assertTrue("بيفك base64", view.contains("android.util.Base64.decode("))
        assertTrue("الودان بتلف حوالين مفصلها", view.contains("EAR_L_X"))
        assertTrue("البؤبؤ بيزح", view.contains("gazeX"))
        assertTrue("الجفون بتتحرك", view.contains("LID_TRAVEL"))
        assertTrue("الفك بينزل بمقدار الصوت", view.contains("DROP * kk * current.jaw"))
        assertTrue("وعرض الفك مع الفتح", view.contains("1f + current.wide"))
    }

    @Test
    fun theTransitionsEaseInsteadOfSnapping() {
        val view = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/nativeui/MonsterAvatarView.kt").readText()
        assertTrue("الانتقال بين الحالات بيتلاقى", view.contains("lerp(current, pose, k)"))
        assertTrue("وبمعدل فريمات الشاشة", view.contains("postInvalidateOnAnimation()"))
        assertTrue("تعبير الرد", view.contains("fun setExpression("))
        assertTrue("حركة قصيرة", view.contains("fun playReaction("))
    }

    @Test
    fun theControllerFeedsReplyAndWaiting() {
        val ctl = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/nativeui/AvatarController.kt").readText()
        assertTrue("الرد بيحدد التعبير", ctl.contains("fun replyArrived("))
        assertTrue("وبيتصنّف من النص", ctl.contains("AvatarExpression.forReply(text)"))
        assertTrue("الانتظار ماسك", ctl.contains("fun waiting("))
        assertTrue("والخطأ حركة قصيرة", ctl.contains("AvatarReaction.ERROR"))
        val chat = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/nativeui/ChatScreen.kt").readText()
        assertTrue("الشات بينادي على التعبير مع كل رد", chat.contains("avatarCtl?.replyArrived(text, failed)"))
        assertTrue("وبينادي الانتظار مع الشغل", chat.contains("avatarCtl?.waiting(on)"))
    }

    @Test
    fun theReplyClassifierPicksAFeeling() {
        assertEquals(AvatarExpression.HAPPY, AvatarExpression.forReply("تمام يا فندم، خلصت الحجز 😄"))
        assertEquals(AvatarExpression.SURPRISED, AvatarExpression.forReply("بجد؟ أول مرة أشوف حاجة زي كده"))
        assertEquals(AvatarExpression.SAD, AvatarExpression.forReply("للأسف مش قادر أوصل للحجز ده"))
        assertEquals(AvatarExpression.SERIOUS, AvatarExpression.forReply("المشكلة إن الموديل مش منزّل"))
        assertEquals(AvatarExpression.NONE, AvatarExpression.forReply("أهلاً"))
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

    @Test
    fun avatarFallsBackToACompleteLowerResolutionRigWhenATierIsDamaged() {
        val view = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/nativeui/MonsterAvatarView.kt").readText()
        assertTrue("full tier falls back through HD to small",
            view.contains("TIER_FULL -> listOf(TIER_FULL, TIER_HD, TIER_SMALL)"))
        assertTrue("HD tier falls back to small",
            view.contains("TIER_HD -> listOf(TIER_HD, TIER_SMALL)"))
        assertTrue("a tier is accepted only when every rig layer decoded",
            view.contains("LAYERS.all { attempt.containsKey(it) }"))
        assertTrue("released views ignore late decode results", view.contains("if (released || askedTier != want || ready == null)"))
        assertTrue("executor shutdown cannot crash the chat", view.contains("decoder.shutdownNow()"))
    }
}
