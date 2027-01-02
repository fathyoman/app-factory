package com.builder.htmlapp.nativeui

/**
 * حالة الوحش: بيتشاف؟ بيتكلم؟ الأنيميشن شغال؟
 *
 * القواعد (من طلب فا): مقاس صغير فوق شريط الكتابة، الفم بيتحرك مع الكلام بس، بيقف خالص والتطبيق في
 * الخلفية، ومفتاح في الإعدادات بيشيله (والمساحة ترجع). القاعدة هنا خالصة عشان تتقاس من غير أندرويد.
 */
object AvatarState {

    data class Shown(val visible: Boolean, val talking: Boolean, val running: Boolean)

    /**
     * [enabled] مفتاح الإعدادات · [foreground] التطبيق في المقدمة · [speaking] الكلام شغال دلوقت.
     */
    fun of(enabled: Boolean, foreground: Boolean, speaking: Boolean): Shown = when {
        /* مطفّي أو في الخلفية: مفيش عرض ومفيش أنيميشن — مفيش بطارية بتتصرف على حاجة مش ظاهرة. */
        !enabled || !foreground -> Shown(visible = false, talking = false, running = false)
        else -> Shown(visible = true, talking = speaking, running = true)
    }
}
