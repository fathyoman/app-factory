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
 *
 * ٣٠ ديسمبر ٢٠٢٦ — التجميد: الحكم ده كان بيتحسب من الأول في **كل نداء**: بصمة SHA-256 كاملة على
 * ٩٧٧ ميجا. و`BrainModelInstall.state()` بتتنادى من خيط الصفحة (شاشة المساحة، وأداة المساحة في
 * الشات)، فالصفحة كانت تتجمّد ٧–٢٠ ثانية وفلاش التليفون يتقرا ~١ جيجا كل مرة. الحل من غير ما
 * يتغيّر معنى الدالة:
 *  - [identity] زي ما هي بالحرف (نفس الحساب المتزامن) وبتحفظ حكمها في كاش (مسار+حجم+تاريخ تعديل).
 *  - [identityDeferred] للمسارات اللي بتتنادى من خيط الصفحة: بترد من الكاش، ولو مش موجود بترد
 *    الفحص الرخيص فورًا وتحسب البصمة مرة واحدة على ثريد لوحده، فالحكم بيتحسّن في النداء اللي بعده.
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

    /** مفتاح الحكم: نسخة واحدة من ملف واحد (نفس المسار والحجم وتاريخ التعديل) بنفس القايمة. */
    private data class Key(val path: String, val length: Long, val modified: Long, val facts: String)

    /** كاش صغير عن قصد: ملف موديل قديم واحد (أو اتنين) على الجهاز. */
    private val memory = java.util.concurrent.ConcurrentHashMap<Key, LegacyIdentity>()

    /** الملفات اللي بيتحسب هاشها دلوقت على ثريد لوحدها، عشان ما نفتحش اتنين لنفس الملف. */
    private val hashing = java.util.concurrent.ConcurrentHashMap<Key, Boolean>()

    private const val MAX_ENTRIES = 8

    private fun keyOf(file: File, facts: Facts): Key? = try {
        Key(
            file.absolutePath,
            file.length(),
            file.lastModified(),
            facts.names.joinToString(",") + "|" + facts.bytes.joinToString(",") + "|" + facts.hashes.joinToString(",")
        )
    } catch (_: Throwable) { null }

    private fun remember(key: Key?, verdict: LegacyIdentity): LegacyIdentity {
        if (key != null) {
            if (memory.size >= MAX_ENTRIES) memory.clear()
            memory[key] = verdict
        }
        return verdict
    }

    /**
     * القرار: الملف + القايمة الموثّقة. نفس الدالة في الإنتاج وفي التست — اللي بيتغيّر البيانات بس.
     * بصمة موثّقة = دليل كافٍ (KNOWN) حتى لو الاسم أو الحجم مختلفين؛ وبعدها مرشّح الاسم+الحجم
     * بيفرّق بين «مش معروف» و«فشل متحقق»، وأي حاجة تانية = مفيش موديل قديم هنا.
     *
     * **متزامنة**: بتحسب البصمة لو مش في الكاش. اللي بيتنادى من خيط الصفحة يستخدم
     * [identityDeferred] بدالها.
     */
    fun identity(file: File, facts: Facts = PRODUCTION): LegacyIdentity {
        if (!file.isFile) return LegacyIdentity.NONE
        val key = keyOf(file, facts)
        key?.let { memory[it]?.let { hit -> return hit } }
        return remember(key, hashIdentity(file, facts))
    }

    /**
     * نفس القرار، بس من غير ما تقرا الملف كله على خيط المستدعي.
     *
     * - في الكاش؟ الحكم الحقيقي فورًا.
     * - مش في الكاش؟ الفحص الرخيص (هيدر + اسم/حجم) فورًا، والبصمة بتتحسب مرة واحدة على ثريد
     *   لوحده وبتتحفظ، فالنداء اللي بعده بيرد KNOWN أو FAILED بالحقيقة.
     *
     * الفرق الوحيد اللي بيتشوف: أول قراية لملف قديم موثّق بتقول «مش معروف» بدل «معروف» لحد ما
     * البصمة تخلص. مفيش حذف ولا تنزيل بيتاخد على أساسها.
     */
    fun identityDeferred(file: File, facts: Facts = PRODUCTION): LegacyIdentity {
        if (!file.isFile) return LegacyIdentity.NONE
        val key = keyOf(file, facts)
        key?.let { memory[it]?.let { hit -> return hit } }
        val check = ModelFileCheck.check(file)
        /* البصمة بتتحسب لما **الهيدر** يعدّي، مش لما الفحص الرخيص يطلع «مش معروف»: البصمة
           الموثّقة هي الدليل الأقوى، والملف القديم ممكن يكون اتغيّر اسمه أو حجمه. الشرط القديم
           كان بيخلّي الملف ده يتقري «مفيش موديل قديم» على طول من غير أي هاش — وده يخالف
           التعليق اللي فوق ويكدب على ملف موجود. */
        if (key != null && check.ok) startHash(key, file, facts)
        return cheapIdentity(file, facts, check)
    }

    /**
     * الحكم من غير بصمة: هيدر مرفوض = فشل متحقق (لو الاسم مطابق) أو مفيش موديل؛ هيدر سليم =
     * **مش معروف** — وده معناه «لسه بيتفحص»، مش «مفيش موديل». الفرق مهم: «مفيش موديل» بتخلي
     * الشاشة تقول «الملف مش موجود» وتطلب تنزيل ٢.٣٩ جيجا لملف موجود على الديسك.
     */
    private fun cheapIdentity(
        file: File,
        facts: Facts,
        check: ModelFileCheck.Result = ModelFileCheck.check(file)
    ): LegacyIdentity {
        val named = facts.names.contains(file.name) && facts.bytes.contains(file.length())
        return when {
            check.ok -> LegacyIdentity.UNKNOWN
            named -> LegacyIdentity.FAILED
            else -> LegacyIdentity.NONE
        }
    }

    /** الحساب المتزامن الكامل (بصمة + مرشّح الاسم والحجم). */
    private fun hashIdentity(file: File, facts: Facts): LegacyIdentity {
        val sha = ModelFileCheck.sha256(file)
        if (facts.hashes.any { it.isNotEmpty() && it.equals(sha, ignoreCase = true) }) return LegacyIdentity.KNOWN
        if (!(facts.names.contains(file.name) && facts.bytes.contains(file.length()))) return LegacyIdentity.NONE
        return if (ModelFileCheck.check(file).ok == true) LegacyIdentity.UNKNOWN else LegacyIdentity.FAILED
    }

    /** بصمة واحدة على ثريد لوحدها، وبتتحفظ في الكاش عشان ما تتكررش. */
    private fun startHash(key: Key, file: File, facts: Facts) {
        if (hashing.putIfAbsent(key, true) != null) return
        val t = Thread({
            /* نفس الدالة المتزامنة بالحرف، بس على ثريد لوحدها: مفيش منطقين للحكم، والكاش
               بتاعها هو اللي بيملا نفسه. */
            try { identity(file, facts) } catch (_: Throwable) {
            } finally { hashing.remove(key) }
        }, "nova-legacy-hash")
        t.isDaemon = true
        t.start()
    }
}
