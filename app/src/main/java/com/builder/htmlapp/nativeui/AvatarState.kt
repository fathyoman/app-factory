package com.builder.htmlapp.nativeui

/**
 * حالة الوحش: بيتشاف؟ أنهي وضع؟ الأنيميشن شغال؟
 *
 * أربع حالات (طلب فا): ساكت وبيرمش، بيسمع، بيفكر، وبيتكلم. الحالة خالصة هنا عشان تتقاس من غير
 * أندرويد، والأولوية واضحة: الكلام بيغلب التفكير، والتفكير بيغلب السماع.
 *
 * القواعد الموروثة زي ما هي: مقاس صغير فوق شريط الكتابة، بيقف خالص والتطبيق في الخلفية، ومفتاح في
 * الإعدادات بيشيله (والمساحة ترجع).
 */
object AvatarState {

    enum class State { IDLE, LISTENING, THINKING, TALKING, GREETING }

    data class Shown(val visible: Boolean, val state: State, val running: Boolean) {
        /** متوافق مع اللي كان قبل كده: الفم بيتحرك ولا لأ. */
        val talking: Boolean get() = state == State.TALKING
    }

    /**
     * [enabled] مفتاح الإعدادات · [foreground] التطبيق في المقدمة · [speaking] بينطق دلوقت ·
     * [listening] المايك شغال · [thinking] مستني رد · [greeting] بيرحّب لسه (حركة مرة واحدة).
     */
    fun of(
        enabled: Boolean,
        foreground: Boolean,
        speaking: Boolean,
        listening: Boolean = false,
        thinking: Boolean = false,
        greeting: Boolean = false
    ): Shown = when {
        /* مطفّي أو في الخلفية: مفيش عرض ومفيش أنيميشن — مفيش بطارية بتتصرف على حاجة مش ظاهرة. */
        !enabled || !foreground -> Shown(visible = false, state = State.IDLE, running = false)
        greeting -> Shown(visible = true, state = State.GREETING, running = true)
        speaking -> Shown(visible = true, state = State.TALKING, running = true)
        thinking -> Shown(visible = true, state = State.THINKING, running = true)
        listening -> Shown(visible = true, state = State.LISTENING, running = true)
        else -> Shown(visible = true, state = State.IDLE, running = true)
    }
}
