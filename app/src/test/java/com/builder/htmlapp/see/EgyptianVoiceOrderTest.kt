package com.builder.htmlapp.see

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * صوت «شوف معايا» (٢٤ ديسمبر).
 *
 * الترتيب المطلوب: المصري tiny-voca (NativeArz) → نبرة نيتف Piper (NativeTts) → النظام.
 * ولو رجع لـPiper، الكلام لازم يقول Piper مش «مصري» — الوعد مايتقالش وهو مش حاصل.
 *
 * اللي بيتقاس: ترتيب النداء والنصوص في المصدر (الخدمة مش بتتنفّذ في تست JVM).
 * اللي مابيتقاسش: الصوت نفسه — ده على جهاز.
 *
 * النداء بقى بثلاث وسائط (النص + Runnable بيتنادى لما الصوت يخلص)، فالتست بيدوّر على الشكل ده.
 */
class EgyptianVoiceOrderTest {

    private val src: String by lazy {
        val f = listOf(
            File("src/main/java/com/builder/htmlapp/see/SeeWithMeService.kt"),
            File("app/src/main/java/com/builder/htmlapp/see/SeeWithMeService.kt")
        ).firstOrNull { it.exists() }
        requireNotNull(f) { "مش لاقي مصدر SeeWithMeService.kt" }
        f.readText()
    }

    private fun at(s: String): Int = src.indexOf(s).also { assertTrue("مش لاقي: $s", it >= 0) }

    @Test fun theEgyptianEngineIsTriedFirst() {
        val arz = at("callStatic(\"com.builder.htmlapp.NativeArz\", text, onDone)")
        val piper = at("callStatic(\"com.builder.htmlapp.NativeTts\", text, onDone)")
        assertTrue("المصري مش قبل Piper ($arz vs $piper)", arz < piper)
    }

    @Test fun theSystemVoiceIsTheLastResort() {
        val piper = at("callStatic(\"com.builder.htmlapp.NativeTts\", text, onDone)")
        val sys = at("note(\"مفيش محرك نيتف جاهز — بنطق بصوت النظام\")")
        assertTrue("النظامي مش آخر واحد", piper < sys)
    }

    @Test fun piperIsNeverCalledEgyptian() {
        assertTrue("بيقول مصري وهو بينطق Piper", src.contains("note(\"المصري مش جاهز — بنطق بنبرة نيتف (Piper)\")"))
        assertTrue("فيه مكان بيسمّي Piper مصري", !src.contains("الصوت المصري مش جاهز دلوقتي"))
    }

    @Test fun theEngineEntryPointIsTheStaticOne() {
        assertTrue("مش بيدوّر على speakText", src.contains("it.name == \"speakText\""))
    }
}
