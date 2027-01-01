package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * الكاميرا: [take_photo] بتفتحها وترجع فورًا، و[last_photo] بتقرا آخر صورة اتاخدت.
 *
 * ليه اتقسمت نصين: الكاميرا تطبيق تاني ونتيجتها بترجع متأخرة. أداة واحدة تدّعي إن «الصورة
 * اتاخدت» وهي ماشافتهاش = ادعاء كاذب. فالأولى بتقول الحقيقة اللي حصلت (الكاميرا اتفتحت)،
 * والتانية بتقرا الصورة من مكتبة الصور لما تكون موجودة.
 */
object NativePhotoSkills {

    /** صورة واحدة من مكتبة الصور. */
    data class Shot(val name: String, val bytes: Long, val takenAt: Long)

    /** اللي الأدوات محتاجاه من الكاميرا ومكتبة الصور. */
    interface Photos {
        /** true لو تطبيق كاميرا اتفتح فعلًا. */
        fun openCamera(): Boolean

        /** إذن الكاميرا مقفول؟ */
        fun noPermission(): Boolean

        /** إذن مكتبة الصور مقفول؟ (مختلف عن إذن الكاميرا) */
        fun noLibraryPermission(): Boolean = noPermission()

        /** أحدث صورة في المكتبة، أو null لو مفيش. */
        fun last(): Shot?

        /** تنسيق وقت الصورة. */
        fun format(ts: Long): String
    }

    fun build(enabled: Boolean, photos: Photos?, now: () -> Long): List<ToolSkill> {
        if (!enabled || photos == null) return emptyList()
        return listOf(takeTool(photos, now), lastTool(photos))
    }

    fun ids(enabled: Boolean, photos: Photos?): List<String> = build(enabled, photos) { 0L }.map { it.id }

    private fun takeTool(photos: Photos, now: () -> Long) = tool(
        "take_photo",
        "افتح كاميرا الموبايل. مفيش وسايط. بترجع على طول، والصورة بتتقرا بـlast_photo بعد ما المستخدم يصوّر.",
        emptyMap()
    ) { _ ->
        if (photos.noPermission()) {
            return@tool false to "إذن الكاميرا مقفول، فما فتحتش الكاميرا. فا يفتحه من إعدادات التطبيق ← الأذونات ← الكاميرا."
        }
        val card = PendingActions.create("فتح الكاميرا", "أفتح كاميرا الموبايل", now()) {
            if (photos.openCamera()) {
                true to ("فتحت الكاميرا. لما تصوّر، قوللي «إيه آخر صورة» وأنا أقراها بـlast_photo.")
            } else {
                false to "مفيش تطبيق كاميرا اتفتح على الموبايل، فما فتحتش حاجة."
            }
        }
        false to ("مستني موافقتك: أفتح الكاميرا.\n" +
            "دوس «" + card.approveLabel + "» وأنا أفتح، أو «" + card.cancelLabel + "» وأنا ألغي.")
    }

    private fun lastTool(photos: Photos) = tool(
        "last_photo",
        "اقرا آخر صورة اتاخدت على الموبايل: اسمها وحجمها ووقتها. مفيش وسايط.",
        emptyMap()
    ) { _ ->
        if (photos.noLibraryPermission()) {
            return@tool false to "إذن الصور مقفول، فما قدرت أقرا المكتبة. فا يفتحه من إعدادات التطبيق ← الأذونات ← الصور."
        }
        val shot = photos.last()
            ?: return@tool false to "مفيش صور في مكتبة الموبايل، فمفيش حاجة أقراها."
        true to ("آخر صورة: " + shot.name + " — " + shot.bytes + " بايت، " + photos.format(shot.takenAt) + ".")
    }

    private fun tool(
        id: String,
        description: String,
        required: Map<String, String>,
        run: (Map<String, String>) -> Pair<Boolean, String>
    ): ToolSkill = object : ToolSkill {
        override val id: String get() = id
        override val description: String
            get() = if (required.isEmpty()) description
            else description + " الوسايط المطلوبة: " + required.keys.joinToString(", ") + "."
        override fun risk(args: Map<String, String>): Risk = Risk.SAFE
        override fun execute(args: Map<String, String>): Pair<Boolean, String> = run(args)
    }
}
