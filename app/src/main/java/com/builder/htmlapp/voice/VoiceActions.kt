package com.builder.htmlapp.voice

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.builder.htmlapp.ArabicRouter

/**
 * تنفيذ أمر الواتساب اللي جاي من الصوت.
 *
 * مش إرسال: شاشة الواتساب بتفتح على محادثة الشخص، والنص (لو اتقال) بيكون مكتوب وجاهز، وفتحي
 * هو اللي يدوس إرسال. نفس قاعدة التطبيق: نوفا ما بتبعتش بدال صاحب الجهاز.
 *
 * البحث في جهات الاتصال هو نفسه اللي الموزّع بيستخدمه ([ArabicRouter.findContact]) عشان ما
 * يبقاش عندنا مصدرين للحقيقة في الأسماء.
 */
object VoiceActions {

    fun whatsapp(ctx: Context, m: VoiceWhatsApp.Match): String {
        val found = ArabicRouter.findContact(ctx, m.target)
            ?: (if (m.alt.isNotEmpty()) ArabicRouter.findContact(ctx, m.alt) else null)
            ?: return "مش لاقي " + m.target + " في جهات الاتصال"

        val who = found.first
        val digits = found.second.filter { it.isDigit() || it == '+' }
        val body = m.body.trim()
        val text = if (body.isEmpty()) "" else "?text=" + Uri.encode(body)
        val primary = if (digits.isNotEmpty()) {
            Uri.parse("https://wa.me/" + digits.trimStart('+') + text)
        } else {
            Uri.parse("whatsapp://send" + if (text.isEmpty()) "" else text)
        }
        val i = Intent(Intent.ACTION_VIEW, primary).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(i)
            return "فتحت واتساب " + who + if (body.isEmpty()) "" else ". النص مكتوب، دوس إرسال."
        } catch (t: Throwable) {
            /* واتساب مش متثبت، أو الرابط مش مفهوم: نجرّب من غير تحديد التطبيق. */
        }
        return try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, primary).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "فتحت الرابط. لو واتساب مش متثبت، ثبته الأول."
        } catch (t: Throwable) {
            "معرفتش أفتح واتساب"
        }
    }
}
