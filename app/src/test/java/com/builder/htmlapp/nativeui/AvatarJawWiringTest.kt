package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * الفك لازم يتحرك بالصوت اللي بيتنطق فعلًا، مش بلوب.
 *
 * الصوت المصري (NativeArz) بيرسم الـAudioTrack بنفسه ومش بيعلن جلسته، فمفيش Visualizer يتعلّق بها.
 * الحل: NativeArz بيحسب مستوى من الـPCM اللي بيتشغّل، والوحش بيقراه — أدق من الفيزر لأنه نفس الصوت.
 */
class AvatarJawWiringTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    @Test
    fun theEgyptianEnginePublishesItsOwnJawLevel() {
        val arz = read("native-tts/NativeArz.java")
        assertTrue("مستوى الفك متاح للوحش", arz.contains("public static float jawLevel()"))
        assertTrue("بيتحسب من الـPCM", arz.contains("private static byte[] levels(short[] pcm, int rate)"))
        assertTrue("وبيتقرا مع راس التشغيل", arz.contains("publishJaw(jawLevels, jawBrightness, jawBlock"))
        assertTrue("مش مع اللي اتكتب", arz.contains("getPlaybackHeadPosition"))
        assertTrue("وبيقفل لما الصوت يخلص", arz.contains("jawLevel = 0f;"))
        assertTrue("وبريق المقطع من نفس البلوكات", arz.contains("private static byte[] brightness(short[] pcm, int rate)"))
        assertTrue("ومتاح للوحش", arz.contains("public static float mouthBright()"))
    }

    @Test
    fun theSpeakerHandsTheEgyptianLevelToTheAvatar() {
        val speaker = read("app/src/main/java/com/builder/htmlapp/voice/VoiceSpeaker.kt")
        assertTrue(speaker.contains("fun egyptianJawLevel()"))
        assertTrue("بينادي NativeArz بالانعكاس زي باقي الملف", speaker.contains("arz(\"jawLevel\")"))
        assertTrue(speaker.contains("fun egyptianSpeaking()"))
        val voice = read("app/src/main/java/com/builder/htmlapp/nativeui/NativeVoice.kt")
        assertTrue(voice.contains("fun egyptianJawLevel()"))
        assertTrue(voice.contains("fun egyptianSpeaking()"))
    }

    @Test
    fun theControllerPicksThePcmSourceForTheEgyptianVoice() {
        val ctl = read("app/src/main/java/com/builder/htmlapp/nativeui/AvatarController.kt")
        assertTrue("مصدر الـPCM", ctl.contains("fun attachPcmJaw(source: () -> Float"))
        assertTrue("ومصدر الجلسة لمحرك أندرويد", ctl.contains("fun attachAudioSession(sessionId: Int)"))
        val chat = read("app/src/main/java/com/builder/htmlapp/nativeui/ChatScreen.kt")
        assertTrue("الشات بيختار", chat.contains("if (voice.egyptianSpeaking()) ctl?.attachPcmJaw"))
        val driver = read("app/src/main/java/com/builder/htmlapp/nativeui/AudioJawDriver.kt")
        assertTrue("والقراءة كل ٣٣ مللي", driver.contains("postDelayed(this, 33L)"))
        assertTrue("وبريق المقطع معاه", ctl.contains("brightness: () -> Float"))
        assertTrue("من نفس البلوك", driver.contains("brightness: () -> Float"))
    }
}
