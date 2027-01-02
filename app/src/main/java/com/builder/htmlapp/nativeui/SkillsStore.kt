package com.builder.htmlapp.nativeui

import android.content.Context

/**
 * مفاتيح المهارات والمهارات الخاصة على الجهاز.
 *
 * ليه مخزن أصلي: المفاتيح كانت في localStorage جوه الصفحة (`aiPacks`)، ومفيش حاجة في الكوتلن
 * كانت تقدر تقراها. المخزن ده بقى المصدر الجديد، وفيه علامة `imported`: طول ما هي false الشاشة
 * بتقول إن دي الافتراضية — عشان مايتقالش لفا إن مفاتيحه اتنقلت وهي لسه في الصفحة.
 */
class SkillsStore(ctx: Context) {

    private val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(): Set<String> = SkillsFlags.parseEnabled(prefs.getString(KEY_ENABLED, null))

    fun setEnabled(ids: Set<String>) {
        prefs.edit().putString(KEY_ENABLED, SkillsFlags.encodeEnabled(ids)).apply()
    }

    fun toggle(id: String): Set<String> {
        val next = SkillsFlags.toggle(enabled(), id)
        setEnabled(next)
        return next
    }

    /** true = المفاتيح دي جاية من الصفحة. false = دي الافتراضية. */
    fun imported(): Boolean = prefs.getBoolean(KEY_IMPORTED, false)

    fun markImported() {
        prefs.edit().putBoolean(KEY_IMPORTED, true).apply()
    }

    fun custom(): List<CustomSkill> = SkillsFlags.parseCustom(prefs.getString(KEY_CUSTOM, null))

    /** بتتستخدم في النسخ من الصفحة: القايمة كلها بتتكتب مرة واحدة بعد ما تتقري صح. */
    fun setCustom(list: List<CustomSkill>) {
        prefs.edit().putString(KEY_CUSTOM, SkillsFlags.encodeCustom(SkillsFlags.capCustom(list))).apply()
    }

    /** إضافة مهارة خاصة: بترجع (نجحت؟، الرسالة اللي تتقال). */
    fun addCustom(rawName: String, rawText: String, now: Long): Pair<Boolean, String> {
        val name = SkillsFlags.cleanName(rawName) ?: return false to SkillsText.badName()
        val text = SkillsFlags.cleanText(rawText) ?: return false to SkillsText.badText()
        val list = custom()
        if (list.size >= SkillsFlags.MAX_CUSTOM) return false to SkillsText.fullCustom()
        val id = SkillsFlags.customId(now)
        val next = SkillsFlags.capCustom(list + CustomSkill(id, name, text))
        prefs.edit().putString(KEY_CUSTOM, SkillsFlags.encodeCustom(next)).apply()
        /* المهارة الجديدة بتشتغل زي الصفحة: `enabledPacks[id]=true`. */
        setEnabled(enabled() + id)
        return true to SkillsText.added()
    }

    fun removeCustom(id: String) {
        val next = custom().filter { it.id != id }
        prefs.edit().putString(KEY_CUSTOM, SkillsFlags.encodeCustom(next)).apply()
        val on = enabled().toMutableSet()
        on.remove(id)
        setEnabled(on)
    }

    private companion object {
        const val PREFS = "nova_skills"
        const val KEY_ENABLED = "enabled"
        const val KEY_CUSTOM = "custom"
        const val KEY_IMPORTED = "imported"
    }
}
