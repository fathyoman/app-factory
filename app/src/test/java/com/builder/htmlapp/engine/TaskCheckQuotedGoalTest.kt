package com.fathyoman.appfactory

import com.builder.htmlapp.engine.TaskCheck
import org.junit.Assert.*
import org.junit.Test

/**
 * G-03: حكم «مش موجود» مايتقالش على اختلاف في الرسم.
 *
 * قبل الإصلاح: مقارنة الهدف المذكور بين علامات تنصيص كانت حرفية (`summary.contains(target)`)،
 * فطلب فيه «القاهرةِ» ونتيجة فيها «القاهرة» كان بيطلع **FAIL** — ادعاء فشل على شغل سليم.
 * بعد الإصلاح: نفس التطبيع المستخدم في باقي الملف (تشكيل · همزة · ى/ي · ة/ه).
 *
 * الحالات اللي **لسه** بتفشل بعد الإصلاح (مقصود): هدف مذكور بين تنصيص ومش موجود بالمرة.
 */
class TaskCheckQuotedGoalTest {

    private fun proof() = listOf(
        TaskCheck.ActionEvidence(action = "tap «بحث»", ran = true, before = "a", after = "b", verified = true)
    )

    @Test
    fun harakatInTheRequestDoNotTurnAFinishedTaskIntoAFailure() {
        val v = TaskCheck.judge(
            task = "ابحث عن «القاهرةِ»",
            result = "خلصت: بحثت عن القاهرة وفتحت النتائج",
            lastScreen = "[0] نتائج القاهرة",
            evidence = proof(),
            goalWord = "القاهره",
            goalAfterAction = true
        )
        assertNotEquals(TaskCheck.Outcome.FAIL, v.outcome)
        assertEquals(TaskCheck.Outcome.PASS, v.outcome)
    }

    @Test
    fun hamzaAndTaMarbutaSpellingDoNotFail() {
        val v = TaskCheck.judge(
            task = "افتح «إعدادات»",
            result = "خلصت: فتحت شاشة الاعدادات",
            lastScreen = "الاعدادات",
            evidence = proof(),
            goalWord = "اعدادات",
            goalAfterAction = true
        )
        assertEquals(TaskCheck.Outcome.PASS, v.outcome)
    }

    @Test
    fun aTargetThatIsReallyMissingIsStillAFailure() {
        val v = TaskCheck.judge(
            task = "افتح «الأسكندرية»",
            result = "خلصت: فتحت القاهرة",
            lastScreen = "القاهرة",
            evidence = proof(),
            goalWord = "الاسكندريه",
            goalAfterAction = true
        )
        assertEquals(TaskCheck.Outcome.FAIL, v.outcome)
    }

    @Test
    fun hasGoalIgnoresHarakat() {
        assertTrue(TaskCheck.hasGoal("[0] نتائج القاهره", "القاهرة"))
        assertTrue(TaskCheck.hasGoal("[0] الإعدادات", "اعدادات"))
        assertFalse(TaskCheck.hasGoal("[0] نتائج", "القاهرة"))
    }

    @Test
    fun theContractIsUnchanged_noEvidenceIsStillInconclusive() {
        val v = TaskCheck.judge(
            task = "ابحث عن «القاهرة»",
            result = "خلصت: بحثت عن القاهرة",
            lastScreen = "[0] نتائج القاهرة",
            evidence = emptyList(),
            goalWord = "القاهره",
            goalAfterAction = true
        )
        assertEquals(TaskCheck.Outcome.INCONCLUSIVE, v.outcome)
    }

    @Test
    fun emptyTargetOrEmptyTextIsNotAMatch() {
        assertFalse(TaskCheck.containsNormalized("", "القاهرة"))
        assertFalse(TaskCheck.containsNormalized("القاهرة", ""))
        assertFalse(TaskCheck.containsNormalized("", ""))
    }
}
