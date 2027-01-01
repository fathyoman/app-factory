package com.builder.htmlapp.nativeui

/**
 * تأكيد المسح بدوستين: الأولى بتسلّح، والتانية (في وقت قصير) بتنفّذ.
 *
 * ليه مش صندوق حوار: زر «امسح» جنب زر «نزّل» في نفس السطر، ودوسة واحدة على الشاشة اللمس كانت
 * كفاية تمسح ملف موديل بحجم جيجابايت. التسلّح بينتهي لوحده عشان دوسة قديمة ما تبقاش موافقة.
 */
class DeleteConfirm(private val windowMs: Long = 6000L) {

    private var tier: String? = null
    private var at: Long = 0L

    fun armed(tier: String, now: Long): Boolean = this.tier == tier && (now - at) in 0..windowMs

    fun arm(tier: String, now: Long) {
        this.tier = tier
        this.at = now
    }

    fun clear() {
        tier = null
    }

    fun armedTier(now: Long): String? = if (tier != null && (now - at) in 0..windowMs) tier else null
}
