package com.builder.htmlapp.nativeui

/**
 * نتيجة أداة Labs زي ما الشات لازم يشوفها: نجحت ولا لأ، والنص زي ما هو.
 *
 * قبل كده كان `String` بس، والشات كان بيخمّن الفشل من الكلام:
 * `out.contains("مش") && out.contains("مقدر")`. فنص زي «مفيش روت» أو «الشيزوكو مش شغال» كان
 * بيتقري نجاح، والرفض كان بيتقري نجاح برضه — والمستخدم يشوف «تم» وحاجة ماحصلتش.
 */
data class LabResult(val ok: Boolean, val text: String)
