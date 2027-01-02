package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * مسار الحلقة: ما تختارش المحلي وهو مش جاهز، وما تقفش مكان ما الصفحة كانت بترد.
 *
 * العيوب اللي بيمنعها: `available` بيبص على المحرك المختار مش على ملف جاهز، فالسؤال العادي
 * بيروح للمحلي وفيه مفيش موديل؛ وفشل المحرك بيسيب فقاعة خطأ بدل ما ينزل على كتب → سحابة → محلي.
 */
class AgentRoutingTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    private val agent = "app/src/main/java/com/builder/htmlapp/nativeui/NativeAgent.kt"
    private val chat = "app/src/main/java/com/builder/htmlapp/nativeui/ChatScreen.kt"

    @Test
    fun availabilityAsksWhetherAModelIsReady() {
        val src = read(agent)
        val body = src.substringAfter("fun available(ctx: android.content.Context): Boolean").substringBefore("/**\n     * التوليد للحلقة")
        assertTrue("بيقرا نفس حالة شاشة المخ", body.contains("NativeModels.snapshot(app)"))
        assertTrue("LiteRT ليه سطره", body.contains("!it.managed && it.ready"))
        assertTrue("والتيّرز ليها سطورها", body.contains("it.managed && it.ready"))
        assertFalse("مش مجرد نوع المحرك", body.contains("kind == EngineKind.GGUF || kind == EngineKind.LITERTLM"))
    }

    @Test
    fun anEngineFailureFallsThroughToTheCascade() {
        val src = read(chat)
        assertTrue(src.contains("if (ChatExtras.engineFailed(answer.kind))"))
        assertTrue("وبينزل على نفس الترتيب", src.contains("startTurn(said)"))
        assertTrue("وبيقول إنه بدّل", src.contains("ChatExtras.engineFellBack()"))
    }

    @Test
    fun aTimeoutKeepsItsOwnMessage() {
        assertFalse("المهلة مش سبب للتبديل", ChatExtras.engineFailed("TIMEOUT"))
        assertTrue(ChatExtras.engineFailed("ENGINE"))
        assertTrue(ChatExtras.engineFailed("MODEL_FILE"))
        assertTrue(ChatExtras.engineFailed("OUT_OF_MEMORY"))
        assertTrue(ChatExtras.engineFellBack().isNotBlank())
    }
}
