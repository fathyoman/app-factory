package com.builder.htmlapp.nativeui

import kotlin.math.abs

/**
 * شكل الفم من الصوت، مش مستواه بس.
 *
 * المستوى لوحده بيخلي الفك يفتح ويقفل زي ماكينة. الشكل بيضيف البُعد التاني: كلمة فيها "إيه"
 * الفم بيتعرض، وكلمة فيها "أو" بيتقوّر، والفتحة العادية بتفضل مدوّرة. النتيجة إن الكلام بيبان
 * كلام مش خبطة.
 *
 * المصدر في كل مسار:
 *  - محرك أندرويد: [AudioJawDriver] بيقرا FFT من الـVisualizer، والبريق = نسبة الطاقة في التلت
 *    الأعلى من الطيف. ده طيف حقيقي، فالتفريق بين الغُنّة الرقيقة والمدوّرة حقيقي كمان.
 *  - الصوت المصري: مفيش طيف متاح، الصوت بيتشغّل جوّه المحرك وبيوصل منه مستوى واحد. فالبريق هنا
 *    تقريبي من حركة المستوى نفسه: المقاطع المتقطعة (حروف ساكنة) بتطلع أعلى بريق من المد المستمر.
 *    لو المحرك فتح البلوك نفسه يوم، ده المكان اللي يتغيّر فيه بس.
 */
data class MouthShape(
    /** فتح الفك ٠..١ — نفس اللي كان بيتحسب قبل كده. */
    val open: Float = 0f,
    /** ميل الشكل للعرض (إيه/إي) ٠..١. */
    val wide: Float = 0f,
    /** ميل الشكل للتقوير (أو/أوو) ٠..١. */
    val round: Float = 0f
)

/**
 * بيحوّل (مستوى، بريق) متتابعين لشكل فم ثابت مش متقطع: تنعيم هجوم/إفلات زي الفك، وتطبيع
 * للبريق حوالين ٠٫٤٥ اللي هو الحيادي.
 */
class ShapeTracker {

    private var open = 0f
    private var bright = 0.45f

    fun push(level: Float, brightness: Float): MouthShape {
        val l = level.coerceIn(0f, 1f)
        open += (l - open) * (if (l > open) 0.6f else 0.3f)
        bright += (brightness.coerceIn(0f, 1f) - bright) * 0.25f
        if (open < 0.03f) return MouthShape()
        val wide = ((bright - 0.45f) / 0.35f).coerceIn(0f, 1f)
        val round = ((0.45f - bright) / 0.35f).coerceIn(0f, 1f)
        return MouthShape(open = open, wide = wide * open, round = round * open)
    }

    fun reset() {
        open = 0f
        bright = 0.45f
    }

    companion object {
        /**
         * بريق تقريبي من تغيّر المستوى، لما مفيش طيف: التغيّر السريع (ساكن) = أعلى،
         * والمد المستمر = أقل (مدوّر).
         */
        fun brightnessFromDelta(delta: Float, level: Float): Float {
            val d = abs(delta)
            val base = 0.30f + d * 2.4f
            return (base - level * 0.12f).coerceIn(0f, 1f)
        }
    }
}
