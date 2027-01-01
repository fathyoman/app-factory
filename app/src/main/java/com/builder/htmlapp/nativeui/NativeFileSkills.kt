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

    /** أقصى عدد حروف بنرجّعها من ملف: الباقي بيتقص وبيتقال إنه اتقص. */
    const val READ_CAP = 20_000

    fun ids(enabled: Boolean, sink: NovaFiles.Sink?, reader: NovaFiles.Reader?): List<String> =
        build(enabled, sink, reader).map { it.id }

    /**
     * [reader] هو اللي بيقرا الملفات الموجودة في التنزيلات (MediaStore). من غيره، قراءة ملف
     * اتكتب في جلسة قديمة مستحيلة — واللي بيحصل ساعتها إن الأداة تقول «مفيش ملف» وهي غلطانة.
     */
    fun build(enabled: Boolean, sink: NovaFiles.Sink?, reader: NovaFiles.Reader?): List<ToolSkill> {
        if (!enabled || sink == null) return emptyList()
        return listOf(createTool(sink), readTool(sink, reader))
    }

    private fun createTool(sink: NovaFiles.Sink): ToolSkill = object : ToolSkill {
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
    }

    /** قراءة ملف نصي من التنزيلات. القراءة بس، فمفيش كارت. */
    private fun readTool(sink: NovaFiles.Sink, reader: NovaFiles.Reader?): ToolSkill = object : ToolSkill {
        override val id: String = "read_file"

        override val description: String
            get() = "اقرا ملف نصي من مجلد التنزيلات. الوسيط " + ARG_NAME + " (اسم الملف)."

        override fun risk(args: Map<String, String>): Risk = Risk.SAFE

        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            val raw = args[ARG_NAME]?.trim().orEmpty()
            if (raw.isEmpty()) return false to "محتاج اسم الملف."
            val name = NovaFiles.safeName(raw)
            /* الملفات اللي في التنزيلات فعلاً بتتقرا من MediaStore؛ readBack بترجع بس الملفات
               اللي اتكتبت في نفس الجلسة، فبتتحاول كخط تاني. */
            val bytes = reader?.readExisting(name) ?: sink.readBack(name)
                ?: return false to ("مفيش ملف باسم «" + name + "» في التنزيلات.")
            if (bytes.isEmpty()) return true to ("الملف " + name + " فاضي.")
            /* صفر بايت في أول كيلو = مش نص. مابنحاولش نفسّره كنص ونقول إنه اتقرا. */
            if (bytes.take(1024).any { it == 0.toByte() }) {
                return false to ("الملف " + name + " مش ملف نصي، فما قرأتوش.")
            }
            val text = String(bytes, Charsets.UTF_8)
            if (text.length > READ_CAP) {
                return true to ("الملف " + name + " (" + bytes.size + " بايت) — أول " + READ_CAP +
                    " حرف منه:" + "\n" + text.substring(0, READ_CAP) + "\n…(اتقص)")
            }
            return true to ("الملف " + name + " (" + bytes.size + " بايت):" + "\n" + text)
        }
    }
}
