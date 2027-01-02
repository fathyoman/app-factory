package com.builder.htmlapp.engine.queue

import org.json.JSONArray
import org.json.JSONObject

/**
 * البوت بيسأل التطبيق عن إعداداته ويغيّرها — من أي ناحية: تليجرام أو التطبيق.
 *
 * القاعدتان اللي الملف ده بيحميهم:
 *  ١) **مفيش كتابة في الـprefs من هنا.** التغيير بيروح لمسار الإعدادات نفسه في التطبيق
 *     ([SettingsPort.write])، واللي بيرجّع القيمة اللي استقرت عليها فعلًا — فلو القراءة الراجعة
 *     غير اللي اتطلب، البوت يشوف ده بدل ما يفتكر إنه اتنفّذ.
 *  ٢) اللي بيصرف أو بيمسح أو بيغيّر مصدر الرد مش بيتغيّر من بعيد: بيتطلب تأكيد على الموبايل
 *     ([SettingsPort.needsConfirm])، ومفيش كتابة قبل التأكيد.
 */
interface SettingsPort {

    /** مفاتيح الإعدادات اللي التطبيق بيوافق يعرضها ويغيّرها. */
    fun keys(): List<String>

    /** القيمة الحالية، أو null لو المفتاح مش معروف في النسخة دي. */
    fun read(key: String): String?

    /** بيكتب من مسار الإعدادات، وبيرجّع القيمة اللي استقرت عليها. null = مرفوض. */
    fun write(key: String, value: String): String?

    /** المهارات اللي التطبيق عنده: (id, وصف). */
    fun skills(): List<Pair<String, String>>

    /** تنفيذ مهارة. */
    fun runSkill(id: String, args: Map<String, String>): Pair<Boolean, String>

    /** المفتاح ده محتاج تأكيد على الموبايل قبل ما يتغيّر؟ */
    fun needsConfirm(key: String): Boolean

    /** الجهاز مقرون بالبوت؟ */
    fun pairing(): Boolean

    /** مصدر الرد المختار: bot أو model. */
    fun replySource(): String
}

/** نتيجة أمر إعدادات: نجح ولا لأ، والقيمة اللي بقيت عليه، وسبب لو فشل. */
data class SettingsOutcome(val ok: Boolean, val text: String, val value: String? = null, val needsConfirm: Boolean = false)

object SettingsCommands {

    const val TYPE_GET_SETTINGS = "get_settings"
    const val TYPE_SET_SETTING = "set_setting"
    const val TYPE_GET_SKILLS = "get_skills"
    const val TYPE_RUN_SKILL = "run_skill"

    /** كل الإعدادات: مفتاح/قيمة، ومصدر الرد وحالة الاقتران وسطهم. */
    fun getSettings(port: SettingsPort, pairing: String, replySource: String): SettingsOutcome {
        val o = JSONObject()
        val keys = try {
            port.keys()
        } catch (t: Throwable) {
            emptyList()
        }
        for (k in keys) {
            val v = try {
                port.read(k)
            } catch (t: Throwable) {
                null
            }
            o.put(k, v ?: JSONObject.NULL)
        }
        o.put("reply_source", replySource)
        o.put("pairing", pairing)
        return SettingsOutcome(true, o.toString())
    }

    /** تغيير مفتاح واحد، والقيمة اللي استقرت عليها هي اللي بترجع. */
    fun setSetting(port: SettingsPort, key: String, value: String): SettingsOutcome {
        val k = key.trim()
        if (k.isEmpty()) return SettingsOutcome(false, "مفيش مفتاح")
        if (k !in safeKeys(port)) return SettingsOutcome(false, "مفيش إعداد بالاسم ده: " + k)
        if (port.needsConfirm(k)) {
            return SettingsOutcome(
                false,
                "تغيير «" + k + "» محتاج تأكيدك على الموبايل — مافيش حاجة اتغيّرت من بعيد.",
                needsConfirm = true
            )
        }
        val applied = try {
            port.write(k, value)
        } catch (t: Throwable) {
            null
        }
        if (applied == null) return SettingsOutcome(false, "التطبيق رفض القيمة دي لـ«" + k + "»")
        /* القراءة الراجعة: اللي اتطلب واللي استقر حاجة واحدة؟ غير كده البوت لازم يشوف الفرق. */
        val now = try {
            port.read(k)
        } catch (t: Throwable) {
            null
        }
        if (now != null && now != applied) {
            return SettingsOutcome(false, "اتطلب «" + value + "» و«" + k + "» بقى «" + now + "»", now)
        }
        return SettingsOutcome(true, "«" + k + "» بقى «" + applied + "»", applied)
    }

    fun getSkills(port: SettingsPort): SettingsOutcome {
        val arr = JSONArray()
        val rows = try {
            port.skills()
        } catch (t: Throwable) {
            emptyList()
        }
        for ((id, desc) in rows) {
            arr.put(JSONObject().put("id", id).put("description", desc))
        }
        return SettingsOutcome(true, arr.toString())
    }

    fun runSkill(port: SettingsPort, id: String, args: Map<String, String>): SettingsOutcome {
        val sid = id.trim()
        if (sid.isEmpty()) return SettingsOutcome(false, "مفيش مهارة بالاسم ده")
        val known = try {
            port.skills().any { it.first == sid }
        } catch (t: Throwable) {
            false
        }
        if (!known) return SettingsOutcome(false, "مفيش مهارة اسمها «" + sid + "» في النسخة دي")
        return try {
            val (ok, text) = port.runSkill(sid, args)
            SettingsOutcome(ok, text)
        } catch (t: Throwable) {
            SettingsOutcome(false, "المهارة وقعت: " + t.javaClass.simpleName)
        }
    }

    private fun safeKeys(port: SettingsPort): List<String> = try {
        port.keys()
    } catch (t: Throwable) {
        emptyList()
    }
}
