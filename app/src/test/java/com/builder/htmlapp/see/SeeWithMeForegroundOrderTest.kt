package com.builder.htmlapp.see

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * «شوف معايا» على أندرويد ١٤: إذن المايك بيتفحص **قبل** الفورجراوند بنوع المايك.
 *
 * السبب (٢٤ ديسمبر): startForeground بنوع MICROPHONE من غير RECORD_AUDIO بيرمي
 * SecurityException على targetSdk 34، ومفيش try/catch كان بيقفل العملية قبل ما
 * رسالة الإذن تظهر أصلاً.
 *
 * اللي بيتقاس هنا: ترتيب السطور في المصدر نفسه — لأن الخدمة بتتنفّذ على جهاز ومفيش
 * طريقة نشغّلها في تست JVM. اللي مابيتقاسش: إن النظام فعلًا بيرفض — ده على الجهاز.
 */
class SeeWithMeForegroundOrderTest {

    private val src: String by lazy {
        val p = listOf(
            File("src/main/java/com/builder/htmlapp/see/SeeWithMeService.kt"),
            File("app/src/main/java/com/builder/htmlapp/see/SeeWithMeService.kt")
        ).firstOrNull { it.exists() }
        requireNotNull(p) { "مش لاقي مصدر SeeWithMeService.kt من " + File(".").absolutePath }
        p.readText()
    }

    private fun at(s: String): Int = src.indexOf(s).also { assertTrue("مش لاقي: $s", it >= 0) }

    @Test fun theMicCheckComesBeforeTheForeground() {
        val check = at("if (!hasMic()) {")
        val fg = at("ensureForeground(\"بتقرا الشاشة اللي قدامك\")")
        assertTrue("فحص الإذن لازم يسبق الفورجراوند ($check < $fg)", check < fg)
    }

    @Test fun theForegroundNeverStartsWithTheMicTypeWithoutPermission() {
        val guard = at("Build.VERSION.SDK_INT >= 29 && hasMic()")
        val micType = at("FOREGROUND_SERVICE_TYPE_MICROPHONE")
        assertTrue("نوع المايك مش مربوط بالإذن", guard < micType)
    }

    @Test fun aRefusedMicTypeDoesNotKillTheProcess() {
        assertTrue("مفيش try/catch حوالين startForeground", src.contains("} catch (e: SecurityException) {"))
        assertTrue("مفيش رجوع لبدون نوع", src.contains("startForeground(NOTIF_ID, n)\n            } catch (e2: Throwable)"))
    }

    @Test fun theUserHearsWhyWhenThePermissionIsMissing() {
        assertTrue("مفيش رسالة واضحة", src.contains("مفيش إذن مايك للتطبيق"))
        assertTrue("الخدمة مش بتقف", src.contains("note(\"مفيش إذن مايك — الخدمة وقفت قبل الفورجراوند\")"))
    }
}
