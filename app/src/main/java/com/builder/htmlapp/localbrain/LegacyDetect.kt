package com.builder.htmlapp.localbrain

import java.io.File

/**
 * هوية ملف الموديل القديم، من الملف نفسه. دوال خالصة (java.io) عشان المسار ده يتقاس بتست حقيقي
 * على ملفات على الديسك، مش بالمناداة المباشرة على ماكينة الحالة.
 *
 * الغلطة اللي اتصلحت (٢٧ ديسمبر): الكشف كان بيقارن الملف القديم ببصمة **الجديد**
 * ([BrainModelPin.SHA256])، فكان دايمًا false والميزة كلها كود ميت. الصح بصمة القديم الموثّقة
 * ([BrainModelPin.LEGACY_SHA256]).
 *
 * والتلات حالات مقصودة: **معروف** (بصمة موثّقة) / **مش معروف** (هيدر سليم وبصمة مش في القايمة —
 * مش تالف) / **فشل متحقق** (الفحص نفسه رفض). الهيدر لوحده مش دليل على سلامة الملف بالكامل.
 */
object LegacyDetect {

    /**
     * بيانات الموديل القديم الموثّقة: أسماء وأحجام وبصمات. **بيانات، مش سلوك** — الإنتاج بياخد
     * اللي في [BrainModelPin]، والتست بياخد بياناته. مفيش أي دالة بتتحقن.
     */
    data class Facts(val names: List<String>, val bytes: List<Long>, val hashes: List<String>)

    /** اللي الإنتاج بيستخدمه: نفس القايمة الموثّقة اللي في [BrainModelPin]. */
    val PRODUCTION = Facts(
        names = listOf(BrainModelPin.LEGACY_FILE),
        bytes = listOf(BrainModelPin.LEGACY_BYTES),
        hashes = listOf(BrainModelPin.LEGACY_SHA256)
    )

    /**
     * القرار: الملف + القايمة الموثّقة. نفس الدالة في الإنتاج وفي التست — اللي بيتغيّر البيانات بس.
     * بصمة موثّقة = دليل كافٍ (KNOWN) حتى لو الاسم أو الحجم مختلفين؛ وبعدها مرشّح الاسم+الحجم
     * بيفرّق بين «مش معروف» و«فشل متحقق»، وأي حاجة تانية = مفيش موديل قديم هنا.
     */
    fun identity(file: File, facts: Facts = PRODUCTION): LegacyIdentity {
        if (!file.isFile) return LegacyIdentity.NONE
        val sha = ModelFileCheck.sha256(file)
        if (facts.hashes.any { it.isNotEmpty() && it.equals(sha, ignoreCase = true) }) return LegacyIdentity.KNOWN
        if (!(facts.names.contains(file.name) && facts.bytes.contains(file.length()))) return LegacyIdentity.NONE
        return if (ModelFileCheck.check(file).ok == true) LegacyIdentity.UNKNOWN else LegacyIdentity.FAILED
    }
}
