package com.builder.htmlapp.engine.queue

import android.content.Context
import com.builder.htmlapp.engine.chat.AnswerSource
import com.builder.htmlapp.engine.chat.AnswerSourceSetting
import com.builder.htmlapp.engine.keys.SharedPrefsRawPrefs
import com.builder.htmlapp.localbrain.EngineKind
import com.builder.htmlapp.nativeui.AvatarPreference
import com.builder.htmlapp.nativeui.NativeAgent
import com.builder.htmlapp.nativeui.NativeModels
import com.builder.htmlapp.nativeui.NativeSkills
import com.builder.htmlapp.nativeui.NativeUiFlag
import com.builder.htmlapp.net.NovaNet

/**
 * إعدادات التطبيق زي ما البوت بيشوفها ويغيّرها.
 *
 * كل قراءة وكتابة بتمشي على **مسار الإعدادات نفسه** اللي الشاشة بتستخدمه
 * ([NativeUiFlag]، [NovaNet]، [AnswerSourceSetting]، [NativeModels]) — مفيش كتابة مباشرة في
 * الـprefs من هنا. السبب: مسار الشاشة بيعمل حاجات زيادة (بيبثّ للصفحة، بيمسح كاش، بيوقف تنزيل)،
 * والكتابة المباشرة بتسيب الإعداد متغيّر في مكان ومش متغيّر في التاني.
 *
 * المفاتيح المقصودة قليلة ومعلومة: مفيش مفتاح بيصرف فلوس ولا بيمسح، واللي بيغيّر مصدر الرد
 * محتاج تأكيد على الموبايل.
 */
class AndroidSettingsPort(private val ctx: Context) : SettingsPort {

    private val app: Context get() = ctx.applicationContext

    override fun keys(): List<String> = KEYS

    override fun read(key: String): String? = when (key) {
        K_SPEAK -> NativeUiFlag.speakEnabled(app).toString()
        K_TOOL_LOOP -> NativeUiFlag.toolLoopEnabled(app).toString()
        K_STORE -> NativeUiFlag.storeEnabled(app).toString()
        K_CHAT_UI -> NativeUiFlag.chatEnabled(app).toString()
        K_OFFLINE -> NovaNet.isOffline(app).toString()
        K_REPLY_SOURCE -> sourceSetting().value().raw
        K_AVATAR -> AvatarPreference(app).enabled.toString()
        K_ENGINE -> try {
            NativeModels.snapshot(app).engine.id
        } catch (t: Throwable) {
            null
        }
        else -> null
    }

    override fun write(key: String, value: String): String? {
        val on = truth(value) ?: return null
        val ok = when (key) {
            K_SPEAK -> NativeUiFlag.setSpeakEnabled(app, on)
            K_TOOL_LOOP -> NativeUiFlag.setToolLoopEnabled(app, on)
            K_STORE -> NativeUiFlag.setStoreEnabled(app, on)
            K_CHAT_UI -> NativeUiFlag.setChatEnabled(app, on)
            K_OFFLINE -> {
                NovaNet.setOffline(app, on)
                true
            }
            K_AVATAR -> {
                AvatarPreference(app).enabled = on
                true
            }
            K_REPLY_SOURCE -> {
                sourceSetting().set(if (on) AnswerSource.BOT else AnswerSource.MODEL)
                true
            }
            K_ENGINE -> {
                /* المحرك مش boolean: القيمة "gguf" أو "litertlm"، والرد هو اللي بيقول إيه اللي حصل. */
                val kind = when (value.trim().lowercase()) {
                    "gguf", "llama", "llama.cpp" -> EngineKind.GGUF
                    "litertlm", "litert", "litert-lm" -> EngineKind.LITERTLM
                    else -> return null
                }
                NativeModels.setEngine(app, kind).isNotBlank()
            }
            else -> false
        }
        return if (ok) read(key) else null
    }

    override fun skills(): List<Pair<String, String>> = try {
        NativeSkills.read { _, _ -> true to "" }.map { it.id to it.description }
    } catch (t: Throwable) {
        emptyList()
    }

    override fun runSkill(id: String, args: Map<String, String>): Pair<Boolean, String> =
        NativeAgent.runTool(app, id, args)

    override fun needsConfirm(key: String): Boolean = key == K_REPLY_SOURCE

    override fun pairing(): Boolean = try {
        CommandPollerAndroid.isPaired(app)
    } catch (t: Throwable) {
        false
    }

    override fun replySource(): String = try {
        sourceSetting().value().raw
    } catch (t: Throwable) {
        "مش معروف"
    }

    private fun sourceSetting(): AnswerSourceSetting = AnswerSourceSetting(SharedPrefsRawPrefs(app))

    /** "true"/"1"/"on" وضدهم. أي حاجة تانية = مرفوضة، مش «لأ» في السكوت. */
    private fun truth(value: String): Boolean? = when (value.trim().lowercase()) {
        "true", "1", "on", "yes", "أيوه", "نعم" -> true
        "false", "0", "off", "no", "لأ", "لا" -> false
        else -> null
    }

    companion object {
        const val K_SPEAK = "speak"
        const val K_TOOL_LOOP = "tool_loop"
        const val K_STORE = "store"
        const val K_CHAT_UI = "chat_ui"
        const val K_OFFLINE = "offline"
        const val K_REPLY_SOURCE = "reply_source"
        const val K_AVATAR = "avatar"
        const val K_ENGINE = "engine"

        val KEYS = listOf(K_SPEAK, K_TOOL_LOOP, K_STORE, K_CHAT_UI, K_OFFLINE, K_REPLY_SOURCE, K_AVATAR, K_ENGINE)
    }
}
