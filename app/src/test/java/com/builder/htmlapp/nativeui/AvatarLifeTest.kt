package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * الحياة اللي بعد الحركة: شكل فم من الصوت، لمسة، لمّة وقت الكلام، ورمش مش منتظم.
 * كلها كود — مفيش أصل جديد ولا بايت زيادة.
 */
class AvatarLifeTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    private fun view(): String = read("app/src/main/java/com/builder/htmlapp/nativeui/MonsterAvatarView.kt")

    @Test
    fun theMouthTakesItsShapeFromTheSound() {
        val shape = read("app/src/main/java/com/builder/htmlapp/nativeui/MouthShape.kt")
        assertTrue("شكل فيه فتحة وعرض وتقوير", shape.contains("data class MouthShape("))
        assertTrue(shape.contains("val open: Float"))
        assertTrue(shape.contains("val wide: Float"))
        assertTrue(shape.contains("val round: Float"))
        assertTrue("تنعيم بين البلوكات", shape.contains("class ShapeTracker"))
        val v = view()
        assertTrue("الوحش بياخد الشكل", v.contains("var mouthShape: MouthShape"))
        assertTrue("الفك بيفتح من الفتحة", v.contains("shape.open"))
        assertTrue("وبيعرض/يتقوّر من الشكل", v.contains("shape.wide * 0.12f - shape.round * 0.08f"))
    }

    @Test
    fun theShapeTrackerKeepsTheMouthClosedInSilence() {
        val t = ShapeTracker()
        repeat(5) { t.push(0f, 0.45f) }
        val quiet = t.push(0f, 0.45f)
        assertEquals(0f, quiet.open, 0.001f)
        assertEquals(0f, quiet.wide, 0.001f)
        repeat(12) { t.push(0.9f, 0.85f) }
        val bright = t.push(0.9f, 0.85f)
        assertTrue("مقطع عريض بيفتح ويعرض", bright.open > 0.5f && bright.wide > 0.1f)
        repeat(12) { t.push(0.9f, 0.10f) }
        val dark = t.push(0.9f, 0.10f)
        assertTrue("مقطع مدوّر بيتقوّر", dark.round > 0.1f)
    }

    @Test
    fun theEgyptianEnginePublishesBrightnessToo() {
        val arz = read("native-tts/NativeArz.java")
        assertTrue(arz.contains("private static byte[] brightness(short[] pcm, int rate)"))
        assertTrue(arz.contains("public static float mouthBright()"))
        val speaker = read("app/src/main/java/com/builder/htmlapp/voice/VoiceSpeaker.kt")
        assertTrue(speaker.contains("fun egyptianJawBrightness()"))
        assertTrue(speaker.contains("arz(\"mouthBright\")"))
        val chat = read("app/src/main/java/com/builder/htmlapp/nativeui/ChatScreen.kt")
        assertTrue("الشات بيبعت الاتنين", chat.contains("voice.egyptianJawBrightness()"))
    }

    @Test
    fun aTapMakesItReactWithoutTouchingTheState() {
        val v = view()
        assertTrue("بيستقبل اللمس", v.contains("override fun onTouchEvent(event: MotionEvent)"))
        assertTrue("حركة لمسة", v.contains("private fun applyTap("))
        assertTrue("قصيرة", v.contains("TAP_MS"))
        assertTrue("ومابتغيّرش الحالة", v.contains("tapAt = System.currentTimeMillis()"))
        assertTrue("وبتشتغل وهي واقفة", v.contains("if (!running) start()"))
        assertTrue("وبتتنادي للـaccessibility", v.contains("override fun performClick()"))
    }

    @Test
    fun theGlowIsDrawnNotBaked() {
        val v = view()
        assertTrue("لمّة مرسومة", v.contains("RadialGradient("))
        assertTrue("وقت الكلام بس", v.contains("state == AvatarState.State.TALKING"))
        assertTrue("وقوّتها من الصوت", v.contains("glowPaint.alpha"))
        assertTrue("وبتتحسب عند المقاس مش كل فريم", v.contains("private fun buildGlow()"))
    }

    @Test
    fun theBlinkIsNotOnAFixedBeat() {
        val v = view()
        assertTrue("عشوائي", v.contains("Random()"))
        assertTrue("بميعاد متغيّر", v.contains("nextBlinkAt = now + 1600 + rnd.nextInt(3600)"))
        assertTrue("مش دورة ثابتة", !v.contains("t % cycle"))
    }
}
