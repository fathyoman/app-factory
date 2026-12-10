package com.builder.htmlapp.engine

/**
 * A screen that is waiting for the person, not for the agent.
 *
 * Nova's prompt tells the model not to type a password and to ask when it needs a decision, but that
 * is a promise, not a check: a model that answers "tap 4" on a two-factor prompt would be driven
 * straight through it. The person is the only one who can pass a code, a captcha or an identity check,
 * so the loop has to stop on its own, whatever the model decided.
 *
 * The check reads the screen text the model is about to see, which is the same text the person would
 * see, after [IntentRouter.normalize] folds the spelling (أ/ا, ة/ه, ى/ي, digits) so one pattern covers
 * the ways the same words are written. A masked field is a checkpoint too: [ScreenDsl] replaces a
 * password or a secret-looking value with [ScreenDsl.MASK] before any model sees it, so a mask on the
 * screen means there is something secret there to fill in.
 *
 * The patterns come from droidpilot's `harness/handoff.py` (MIT), rewritten for Arabic and English
 * screens; no code was copied.
 */
object CheckpointGuard {

    /** What the screen is asking for. The ids are stable so a log line means something later. */
    data class Hit(val kind: String, val why: String)

    private class Rule(val kind: String, val why: String, val pattern: Regex)

    private fun rule(kind: String, why: String, pattern: String) =
        Rule(kind, why, Regex(pattern, RegexOption.IGNORE_CASE))

    private val rules = listOf(
        rule("verification_code", "طلب كود تحقق", "(رمز|كود)\\s*(التحقق|التفعيل|المرور)|verification code|verify code"),
        rule("otp", "طلب كود لمرة واحدة", "\\botp\\b|one[- ]time (code|password)|كود لمره واحده"),
        rule("two_factor", "تحقق بخطوتين", "2fa|two[- ]factor|المصادقه الثنائيه|التحقق بخطوتين"),
        rule("captcha", "كابتشا", "captcha|كابتشا"),
        rule("robot", "تأكيد إنك مش روبوت", "not a robot|لست روبوت|انا مش روبوت|مش روبوت"),
        rule("unusual_activity", "نشاط غير معتاد على الحساب", "unusual activity|نشاط غير معتاد|نشاط مش معتاد"),
        rule("suspicious_login", "دخول مشبوه", "suspicious (activity|login)|دخول مشبوه|تسجيل دخول مشبوه"),
        rule("identity", "تأكيد الهوية", "confirm your identity|verify it'?s you|تاكيد هويتك|اكد هويتك|تاكيد الهويه"),
        rule("account_locked", "الحساب مقفول أو موقوف",
            "account (is )?(locked|suspended|disabled)|الحساب (مقفول|موقوف|معطل)|تم ايقاف حسابك"),
        rule("pin", "طلب رقم سري", "\\bpin\\b|الرقم السري|رمز الدخول"),
        rule("recovery_code", "طلب كود استرداد", "recovery code|رمز الاسترداد|كود الاسترداد"),
        rule("sign_in_again", "طلب تسجيل دخول من جديد", "sign in again|اعد تسجيل الدخول|سجل الدخول من تاني")
    )

    /** The first checkpoint on [screen], or null when the screen is the agent's to work on. */
    fun check(screen: String): Hit? {
        if (screen.isBlank()) return null
        val text = IntentRouter.normalize(screen)
        for (r in rules) {
            if (r.pattern.containsMatchIn(text)) return Hit(r.kind, r.why)
        }
        /* A masked field: a password, a card number, a token. The model never sees the value, and
           the person is the one who types it. */
        if (text.contains(ScreenDsl.MASK)) return Hit("secret_field", "خانة مستترة (باسورد أو سر)")
        return null
    }
}
