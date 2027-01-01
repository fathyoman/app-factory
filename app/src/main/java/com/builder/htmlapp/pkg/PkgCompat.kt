package com.builder.htmlapp.pkg

/**
 * محرك التوافق: هل الحزمة دي تتثبت على التطبيق ده دلوقتي؟
 *
 * ليه الملف ده موجود: البيان ([PkgManifests]) بيقول الحزمة عايزة إيه، والتوقيع ([PkgSign])
 * بيقول إنها جاية من صاحب المفتاح. اللي كان ناقص هو السؤال اللي بيتسأل **قبل** أي تنزيل:
 * هل النسخة دي من التطبيق تقبلها؟ الاعتماد اللي فيها موجود؟ صلاحياتها من اللي التطبيق
 * بيعلنه؟ وفيش نسخة أحدث منها متسطّبة بالفعل؟
 *
 * القاعدة اللي الملف بيمشي عليها: **يرفض قبل ما ينزّل بايت**. حزمة مش متوافقة بتترفض بالسبب،
 * ومفيش تنزيل ومفيش كتابة على الجهاز. والرفض بيقول **كل** الأسباب مرة واحدة، مش أول واحد بس —
 * عشان اللي بيبني الحزمة يصلّح مرة واحدة بدل ما يكتشف سبب جديد كل محاولة.
 *
 * اللي الملف ما بيعملهوش: ما بينزّلش، وما بيثبتش، وما بيتحققش من بصمة ملف على القرص
 * ([com.builder.htmlapp.packs.PackTrusted] بيعمل ده). هنا القرار بس، وده اللي بيخليه قابل للقياس
 * على الكمبيوتر من غير أندرويد.
 */
object PkgCompat {

    /**
     * أقصى حجم كلي لحزمة واحدة. ده **سياسة** مش قياس: الحد موجود عشان حزمة غلط أو مضروبة
     * ما تملاش تخزين فا في نص الليل. الحزم الحقيقية (ثيم · مهارات · إعدادات) أقل من ميجا،
     * والكتب والموديلات ليها مسارها بتوقيتها.
     */
    const val MAX_TOTAL_BYTES = 256L * 1024 * 1024

    /** كل اللي المحرك محتاج يعرفه عن الجهاز والحالة الحالية. */
    data class Context(
        /** versionCode للتطبيق الشغال. */
        val platformVersion: Int,
        /** الصلاحيات اللي التطبيق نفسه بيعلنها في المانيفست. */
        val appPermissions: List<String>,
        /** الحزم المثبتة: المعرّف → النسخة. */
        val installed: Map<String, Int>,
    )

    sealed class Decision {
        object Allowed : Decision()
        /** مرفوضة، وكل الأسباب مع بعض. */
        data class Refused(val reasons: List<String>) : Decision()
    }

    /**
     * القرار. `signature` نتيجة التحقق من التوقيع؛ لو مش Ok الحزمة مرفوضة مهما كان باقي حاجة
     * سليمة — توقيع بايظ معناه إن البيان نفسه مش موثوق، فمفيش معنى نكمل نقرا منه.
     */
    fun check(manifest: PkgManifest, signature: PkgSign.Result, ctx: Context): Decision {
        val reasons = ArrayList<String>()

        when (signature) {
            is PkgSign.Result.Bad -> reasons.add("التوقيع: " + signature.why)
            is PkgSign.Result.Ok -> Unit
        }

        if (ctx.platformVersion < manifest.minPlatform) {
            reasons.add(
                "الحزمة محتاجة تطبيق " + manifest.minPlatform + " أو أحدث، واللي عندك " + ctx.platformVersion
            )
        }

        if (!PkgManifests.TYPES.contains(manifest.type)) {
            reasons.add("نوع الحزمة مش مدعوم في النسخة دي: " + manifest.type)
        }

        for (p in manifest.permissions) {
            if (!ctx.appPermissions.contains(p)) {
                reasons.add("الحزمة بتطلب صلاحية التطبيق مش بيعلنها: " + p)
            }
        }

        for (d in manifest.deps) {
            val have = ctx.installed[d.id]
            when {
                have == null -> reasons.add("ناقصها اعتماد: " + d.id + " (نسخة " + d.minVersion + " أو أحدث)")
                have < d.minVersion -> reasons.add(
                    "الاعتماد " + d.id + " نسخته " + have + " والازم " + d.minVersion + " أو أحدث"
                )
            }
        }

        val installedVersion = ctx.installed[manifest.id]
        if (installedVersion != null) {
            if (installedVersion == manifest.version) {
                reasons.add("النسخة " + manifest.version + " متسطّبة بالفعل، مفيش حاجة تتعمل")
            } else if (installedVersion > manifest.version) {
                reasons.add(
                    "النسخة المثبتة " + installedVersion + " أحدث من " + manifest.version + " — الرجوع لورا محتاج طلب صريح"
                )
            }
        }

        var total = 0L
        for (f in manifest.files) total += f.bytes
        if (total > MAX_TOTAL_BYTES) {
            reasons.add("حجم الحزمة " + (total / (1024 * 1024)) + " ميجا، والحد " + (MAX_TOTAL_BYTES / (1024 * 1024)) + " ميجا")
        }

        return if (reasons.isEmpty()) Decision.Allowed else Decision.Refused(reasons)
    }

    /** سطر واحد للمستخدم: «تمام» أو أسباب الرفض. */
    fun describe(d: Decision): String = when (d) {
        is Decision.Allowed -> "الحزمة متوافقة وممكن تتثبت"
        is Decision.Refused -> "الحزمة مرفوضة: " + d.reasons.joinToString(" · ")
    }
}
