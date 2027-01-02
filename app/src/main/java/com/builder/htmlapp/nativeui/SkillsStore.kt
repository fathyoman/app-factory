package com.builder.htmlapp.nativeui

import android.content.Context
import com.builder.htmlapp.engine.skills.SkillWriter
import java.io.File

/**
 * مفاتيح المهارات والمهارات الخاصة على الجهاز.
 *
 * ليه مخزن أصلي: المفاتيح كانت في localStorage جوه الصفحة (`aiPacks`)، ومفيش حاجة في الكوتلن
 * كانت تقدر تقراها. المخزن ده بقى المصدر الجديد، وفيه علامة `imported`: طول ما هي false الشاشة
 * بتقول إن دي الافتراضية — عشان مايتقالش لفا إن مفاتيحه اتنقلت وهي لسه في الصفحة.
 */
class SkillsStore(ctx: Context) {

    private val app = ctx.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** مهارات فا بتتكتب في مجلد المهارات نفسه اللي الكتالوج بيقرا منه — مش في تخزين تاني. */
    private fun writer(): SkillWriter = SkillWriter(File(app.filesDir, SKILLS_DIR))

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



    /**
     * إضافة مهارة: بتتكتب بالـ[SkillWriter] اللي بيكتب `<id>.md` وسطر في الفهرس، فالكتالوج
     * بيقراها من بكرة زي أي مهارة تانية — قبل كده كانت نص في التخزين ما حدش بيقراه.
     */
    fun addCustom(rawName: String, rawWhen: String, rawText: String): Pair<Boolean, String> {
        val name = SkillsFlags.cleanName(rawName) ?: return false to SkillsText.badName()
        val whenLine = rawWhen.trim()
        if (whenLine.isEmpty()) return false to SkillsText.badWhen()
        val text = SkillsFlags.cleanText(rawText) ?: return false to SkillsText.badText()
        val saved = try {
            writer().save(name, whenLine, text)
        } catch (t: Throwable) {
            return false to (t.message ?: "مش اتحفظت")
        }
        if (!saved.ok) return false to saved.why.ifBlank { "مش اتحفظت" }
        setEnabled(enabled() + saved.id)
        return true to SkillsText.added()
    }

    /** مسح مهارة من عند فا: بتمسح الملف والفهرس، وبتشيل مفتاحها. */
    fun removeCustom(id: String): Boolean {
        val ok = try {
            writer().remove(id)
        } catch (_: Throwable) {
            false
        }
        val on = enabled().toMutableSet()
        on.remove(id)
        setEnabled(on)
        return ok
    }

    private companion object {
        const val PREFS = "nova_skills"
        const val KEY_ENABLED = "enabled"
        const val SKILLS_DIR = "skills"
        const val KEY_IMPORTED = "imported"
    }
}
