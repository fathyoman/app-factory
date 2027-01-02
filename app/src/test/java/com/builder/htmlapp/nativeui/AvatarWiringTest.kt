package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * الوحش لازم يتوصل بنفس الـcallbacks اللي الشات بينطق بيهم، ويقف في الخلفية، وله مفتاح.
 */
class AvatarWiringTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    private val dir = "app/src/main/java/com/builder/htmlapp/nativeui/"

    @Test
    fun theAvatarIsWiredToTheSameSpeechCallbacks() {
        val chat = read(dir + "ChatScreen.kt")
        assertTrue("بيتحرك مع بداية الكلام", chat.contains("ctl?.speechStarted()"))
        assertTrue("وبيقفل لما الكلام يخلص", chat.contains("ctl?.speechDone()"))
        assertTrue("وبيقف في الخلفية", chat.contains("avatarCtl?.background()"))
        assertTrue("وبيرجع لما الشاشة تبان", chat.contains("avatarCtl?.foreground()"))
        assertTrue("وبيتنضف مع الشاشة", chat.contains("avatarCtl?.release()"))
        assertTrue("وبيسمع مع المايك", chat.contains("avatarCtl?.listeningStarted()"))
        assertTrue("وبيفكر وهو مستني الرد", chat.contains("avatarCtl?.thinkingStarted()"))
        assertTrue("وبيحرك الفك بالصوت الحقيقي لما الجلسة متاحة", chat.contains("ctl?.attachAudioSession("))
        assertTrue("وللصوت المصري من الـPCM", chat.contains("ctl?.attachPcmJaw"))
        assertTrue("وبيرحّب مرة واحدة لما الشات يفتح", chat.contains("avatarCtl?.greet()"))
    }

    @Test
    fun theStripSitsAboveTheInputBarAtTheRequestedSize() {
        val chat = read(dir + "ChatScreen.kt")
        assertTrue("المقاس ٨٤×٩٤ من الكلاس", chat.contains("MonsterAvatarView.WIDTH_DP"))
        assertTrue(chat.contains("MonsterAvatarView.HEIGHT_DP"))
        val stripAt = chat.indexOf("val strip = LinearLayout(act)")
        val barAt = chat.indexOf("root.addView(bar")
        assertTrue("الشريط بيتضاف قبل شريط الكتابة", stripAt in 0 until barAt)
        val view = read(dir + "MonsterAvatarView.kt")
        assertTrue("خلفية شفافة", view.contains("setBackgroundColor(0x00000000)"))
        assertTrue("الفك بيتحرك بالصوت", view.contains("var jawLevel: Float"))
    }

    @Test
    fun theToggleIsInSettingsAndItIsSaved() {
        val settings = read(dir + "SettingsScreen.kt")
        assertTrue("المفتاح في الإعدادات", settings.contains("الوحش فوق مربع الكتابة"))
        assertTrue(settings.contains("AvatarPreference(act).enabled = !avatarOn"))
        val pref = read(dir + "AvatarPreference.kt")
        assertTrue("ومحفوظ", pref.contains("getBoolean(KEY, true)"))
        assertTrue("بافتراضي شغال", pref.contains("const val KEY = \"avatar_enabled\""))
    }
}
