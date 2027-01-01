package com.builder.htmlapp.nativeui

/**
 * برومبت الشات الأصلي: الشخصية من `assets/persona.json` + صورة نوفا عن نفسها.
 *
 * ليه ملف لوحده: الصفحة بتبني برومبت طويل من عشر حتت (شخصية، خريطة قدرات، حالة لحظية). لو
 * الشاشة الأصلية دخلت ببرومبت فقير، نوفا هتبان أغبى في الشات الأصلي منها في الصفحة — وده
 * أسوأ من إننا نتأخر مرحلة. القص عند حد معروف، والحد نفسه متست.
 */
object NativePrompt {

    /** أقصى حتة بتتاخد من صورة نوفا عن نفسها. أطول من كده بيزاحم كلام صاحبها. */
    const val MAX_SELF_CHARS = 1200

    fun compose(persona: String, self: String, maxSelf: Int = MAX_SELF_CHARS): String {
        val p = persona.trim()
        val s = self.trim()
        if (s.isEmpty()) return p
        val cut = if (maxSelf <= 0) "" else if (s.length <= maxSelf) s else s.substring(0, maxSelf).trimEnd() + "…"
        if (p.isEmpty()) return cut
        return p + "\n\n" + cut
    }
}
