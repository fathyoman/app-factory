package com.builder.htmlapp.nativeui

import android.content.Context
import com.builder.htmlapp.engine.chat.AnswerSource
import com.builder.htmlapp.engine.chat.AnswerSourceSetting
import com.builder.htmlapp.engine.chat.BookPassage
import com.builder.htmlapp.engine.chat.ChatClient
import com.builder.htmlapp.engine.chat.ChatTurnLine
import com.builder.htmlapp.engine.keys.SharedPrefsRawPrefs
import com.builder.htmlapp.engine.queue.CommandQueueClient
import com.builder.htmlapp.engine.queue.DevicePairing
import com.builder.htmlapp.engine.queue.QueueHttp
import com.builder.htmlapp.net.NovaNet

/**
 * جسر الصفحة للبوت: `Android.answerSource()` و`Android.chat(json)`.
 *
 * ليه: «الرد من البوت» كان إعداد في الشل الأصلي بس، والصفحة — وهي السطح اللي فتحي فتحه —
 * مابتعرفوش أصلًا، فبترد من Gemini وهو مختار البوت. الجسر ده بيخلّي الاختيار واحد على السطحين،
 * والكلام اللي بيتقال لما البوت مايردّش هو نفسه اللي في الشات الأصلي.
 *
 * القرارات كلها في [BotWire] (من غير أندرويد، فبتتختبر على الـJVM)؛ هنا الاتصال بس.
 */
object BotBridge {

    fun source(ctx: Context): String = try {
        AnswerSourceSetting(SharedPrefsRawPrefs(ctx.applicationContext)).value().raw
    } catch (_: Throwable) {
        AnswerSource.MODEL.raw
    }

    fun denied(): String = BotWire.failure("untrusted")

    /**
     * طلب واحد للبوت. أي فشل بيرجع `ok:false` بسببه — الصفحة بتكمّل على مزوّدها اللي بعده
     * وبتقول نفس سطر التبديل اللي الشات الأصلي بيقوله.
     */
    fun chat(ctx: Context, payload: String): String {
        val ask = BotWire.parse(payload) ?: return BotWire.failure("empty_text")
        if (NovaNet.isOffline(ctx)) return BotWire.failure("offline")
        val token: String
        val base: String
        try {
            val pairing = DevicePairing(
                SharedPrefsRawPrefs(ctx.applicationContext, DevicePairing.PREFS),
                com.builder.htmlapp.engine.keys.KeystoreSecretBox(DevicePairing.ALIAS)
            ) { b, t -> CommandQueueClient(b, t, QueueHttp.transport()) }
            token = pairing.token() ?: return BotWire.failure("not_paired")
            base = pairing.baseUrl()
        } catch (t: Throwable) {
            return BotWire.failure("not_paired")
        }
        val client = ChatClient(base, token, QueueHttp.transport())
        return try {
            BotWire.encode(client.chat(ask.text, ask.history, emptyList<BookPassage>()))
        } catch (t: Throwable) {
            BotWire.failure(t.javaClass.simpleName)
        }
    }
}
