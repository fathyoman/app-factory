package com.builder.htmlapp.share

/**
 * كل نص عربي بيظهر للمستخدم في مكان واحد.
 * (All Arabic text the user sees lives here.)
 */
object ShareStrings {
    const val NOTIF_CHANNEL = "nova_share"
    const val NOTIF_TITLE = "نوفا: زرار المشاركة"
    const val NOTIF_TEXT_IDLE = "الزرار شغّال. دوس عليه تبدأ جلسة، ودوس تاني توقفها."
    const val NOTIF_TEXT_LIVE = "جلسة شغالة: الشاشة بتتبعت لما تتغير، والصوت لما يكون فيه كلام."

    const val SENT_LINK = "اتبعت اللينك ✓"
    const val SENT_SHOT = "اتبعتت صورة الشاشة ✓"
    const val QUEUED = "مفيش نت دلوقتي، اتحفظ وحيتبعت لوحده ✓"
    const val BLOCKED_SENSITIVE = "مش هبعت حاجة: التطبيق ده فيه فلوس أو باسورد."
    const val NO_ACCESSIBILITY = "فعّل خدمة نوفا لإمكانية الوصول الأول."
    const val FAILED = "معرفتش آخد الشاشة. جرّب تاني."

    const val SESSION_ON = "الجلسة بدأت. دوس تاني عشان توقف."
    const val SESSION_OFF = "الجلسة وقفت."
    const val SESSION_NEEDS_10 = "جلسة الشاشة محتاجة أندرويد 10 أو أحدث."
    const val SHOT_NEEDS_11 = "مفيش لينك في الشاشة، ولقطة الشاشة محتاجة أندرويد 11 أو أحدث."
    const val SESSION_NO_CONSENT = "من غير موافقة تسجيل الشاشة مفيش جلسة."

    const val PAUSED_SENSITIVE = "⏸ وقفت مؤقتًا: الشاشة اللي قدامك فيها فلوس أو باسورد."
    const val RESUMED = "▶ رجعت تاني."

    const val MIC_NEEDED = "الجلسة هتشتغل من غير صوت لحد ما تسمح بالميكروفون."
    const val OPUS_MISSING = "الجهاز ده مش بيدعم تسجيل Opus، فالجلسة هتبعت الشاشة بس."
    const val VOICE_SENT = "اتبعتت رسالة صوتية ✓"
    const val VOICE_DISCARDED = "الصوت قصير جدًا، اترمى."
}
