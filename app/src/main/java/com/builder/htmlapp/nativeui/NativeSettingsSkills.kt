package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * إعدادات نوفا نفسها: تقراها وتغيّرها.
 *
 * قايمة مسموحة بالاسم — مفيش مفتاح بيتكتب من كلام الموديل. والتغيير بيمر من [PendingActions]:
 * الأداة بتحط الطلب وترجّع كارت على الشاشة، ومفيش تنفيذ غير لما فا يدوس «أيوه، اعملها».
 * وبعد الكتابة بيتقرا المفتاح تاني من التخزين — نفس قاعدة المخزن.
 */
object NativeSettingsSkills {

    const val ARG_KEY = "key"
    const val ARG_VALUE = "value"

    /** المفاتيح المسموحة: مفتاح الواجهة، النطق، حلقة الأدوات، المخزن. */
    val allowed: List<String> = listOf(
        NativeUiFlag.KEY_CHAT,
        NativeUiFlag.KEY_SPEAK,
        NativeUiFlag.KEY_TOOL_LOOP,
        NativeUiFlag.KEY_STORE
    )

    /** قراءة وكتابة التفضيلات. مفصولة عن أندرويد عشان التست. */
    interface SettingsStore {
        fun read(key: String): Boolean?
        fun write(key: String, on: Boolean): Boolean
    }

    fun ids(enabled: Boolean, store: SettingsStore?): List<String> = build(enabled, store) { 0L }.map { it.id }

    fun build(enabled: Boolean, store: SettingsStore?, now: () -> Long): List<ToolSkill> {
        if (!enabled || store == null) return emptyList()
        /* set_setting هو نفس settings_set بالاسم اللي في الصفحة: فا بيسأل بالاسم اللي شافه،
           ولو مش موجود بيرد «مش موجودة» وهي موجودة. */
        return listOf(getTool(store), setTool(store, now), setToolAlias(store, now))
    }

    private fun getTool(store: SettingsStore) = object : ToolSkill {
        override val id: String = "settings_get"

        override val description: String
            get() = "اقرا إعدادات نوفا الحالية. مفيش وسايط. المفاتيح: " + allowed.joinToString(", ") + "."

        override fun risk(args: Map<String, String>): Risk = Risk.SAFE

        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            val lines = allowed.map { k -> k + ": " + (if (store.read(k) == true) "شغال" else "مقفول") }
            return true to lines.joinToString("\n")
        }
    }

    private fun setToolAlias(store: SettingsStore, now: () -> Long): ToolSkill = object : ToolSkill {
        private val real = setTool(store, now)
        override val id: String = "set_setting"
        override val description: String get() = real.description
        override fun risk(args: Map<String, String>): Risk = real.risk(args)
        override fun execute(args: Map<String, String>): Pair<Boolean, String> = real.execute(args)
    }

    private fun setTool(store: SettingsStore, now: () -> Long) = object : ToolSkill {
        override val id: String = "settings_set"

        override val description: String
            get() = "غيّر إعداد في نوفا. الوسايط: " + ARG_KEY + " (من القايمة المسموحة)، " + ARG_VALUE +
                " (on/off). التغيير مايحصلش غير لما فا يدوس على كارت الموافقة."

        override fun risk(args: Map<String, String>): Risk = Risk.SAFE

        override fun execute(args: Map<String, String>): Pair<Boolean, String> {
            val key = (args[ARG_KEY] ?: "").trim()
            if (!allowed.contains(key)) {
                return false to ("المفتاح " + key + " مش من الإعدادات المسموحة، فما غيرتش حاجة.")
            }
            val raw = (args[ARG_VALUE] ?: "").trim().lowercase()
            val want = when (raw) {
                "on", "1", "true", "شغال", "أيوه", "ايوه" -> true
                "off", "0", "false", "مقفول", "لأ", "لا" -> false
                else -> return false to "القيمة لازم تكون on أو off."
            }
            val before = store.read(key)
            if (before == want) {
                return true to ("الإعداد " + key + " أصلاً " + (if (want) "شغال" else "مقفول") + "، مفيش حاجة تتغير.")
            }
            val desc = "أغيّر " + key + " من " + (if (before == true) "شغال" else "مقفول") + " لـ " +
                (if (want) "شغال" else "مقفول")
            val card = PendingActions.create("تغيير إعداد", desc, now()) {
                if (!store.write(key, want)) {
                    false to ("التخزين رفض تغيير " + key + "، فما اعتبرتوش حصل.")
                } else {
                    val after = store.read(key)
                    if (after != want) {
                        false to ("القيمة اللي اتقرت بعد الحفظ مختلفة عن المطلوب، فما اعتبرتش التغيير حصل.")
                    } else {
                        true to ("اتغيّر " + key + " لـ " + (if (want) "شغال" else "مقفول") + "، واتقرا تاني من التخزين.")
                    }
                }
            }
            /* مفيش تنفيذ هنا: الكارت بيتعرض، والقرار لفا. */
            return false to ("مستني موافقتك: " + desc + ".\nالكارت جاهز — دوس «" + card.approveLabel + "» وأنا أنفّذ، أو «" + card.cancelLabel + "» وأنا ألغي.")
        }
    }
}

/** التفضيلات الحقيقية على الموبايل. نفس ملف مفتاح الواجهة. */
class PrefsSettingsStore(private val ctx: android.content.Context) : NativeSettingsSkills.SettingsStore {

    private val prefs = ctx.applicationContext.getSharedPreferences(NativeUiFlag.PREFS, android.content.Context.MODE_PRIVATE)

    override fun read(key: String): Boolean? = try {
        if (prefs.contains(key)) prefs.getBoolean(key, false) else null
    } catch (e: Throwable) {
        null
    }

    override fun write(key: String, on: Boolean): Boolean = try {
        prefs.edit().putBoolean(key, on).commit()
    } catch (e: Throwable) {
        false
    }
}
