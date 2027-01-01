package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * أداة واحدة: حفظ ملف نصي في مجلد التنزيلات.
 *
 * مش من نفس بوابة المخزن: دي بتكتب ملف على الجهاز، ومكانها محدود بمجلد التنزيلات، واسمها بيتنضّف
 * في [NovaFiles]. ومع ذلك نفس القاعدة: مفيش «اتحفظ» غير بعد قراءة راجعة مطابقة.
 */
object NativeFileSkills {

    const val ARG_NAME = "name"
    const val ARG_TEXT = "text"

    fun build(enabled: Boolean, sink: NovaFiles.Sink?): List<ToolSkill> {
        if (!enabled || sink == null) return emptyList()
        return listOf(object : ToolSkill {
            override val id: String = "create_file"

            override val description: String
                get() = "احفظ ملف نصي في مجلد التنزيلات على الموبايل. الوسايط: " +
                    ARG_NAME + " (اسم الملف)، " + ARG_TEXT + " (المحتوى)."

            override fun risk(args: Map<String, String>): Risk = Risk.SAFE

            override fun execute(args: Map<String, String>): Pair<Boolean, String> {
                val text = args[ARG_TEXT] ?: ""
                if (text.isBlank()) return false to "مفيش محتوى أكتبه، فما عملتش ملف."
                return when (val r = NovaFiles.save(sink, args[ARG_NAME], text)) {
                    is NovaFiles.Result.Ok ->
                        true to ("اتحفظ ملف " + r.written.name + " في التنزيلات (" + r.written.bytes + " بايت)، واتقرا تاني زي ما هو.")
                    is NovaFiles.Result.Failed -> false to r.message
                }
            }
        })
    }
}
