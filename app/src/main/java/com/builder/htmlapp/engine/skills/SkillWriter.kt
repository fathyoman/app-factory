package com.builder.htmlapp.engine.skills

import com.builder.htmlapp.engine.SkillCodeScan
import com.builder.htmlapp.engine.SkillScan
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * كتابة مهارة فتحي في ملف، على الجهاز.
 *
 * المهارة اللي بيتعلمها فتحي دلوقتي بتتحفظ في `localStorage` بتاع الصفحة، ومعناها إنها بتختفي
 * مع مسح بيانات الصفحة، ومابتظهرش في [SkillCatalog] (الفهرس اللي الصفحة بتقرا منه اختيار
 * المهارة)، ومفيش ملف تتقرا منه تاني. الكاتب ده بيعمل اللي كان ناقص:
 *
 *   1. يتحقق من الاسم وسطر «امتى» والنص بنفس قواعد [SkillCatalog] — مش بقواعد تانية.
 *   2. يرفض الكود والأوامر ورفع الصلاحيات ([SkillCodeScan])، والنص اللي بيوجّه الوكيل ([SkillScan]).
 *   3. يكتب `<id>.md` ويضيف/يحدّث سطره في `index.tsv`.
 *   4. **يقرا الملف تاني من القرص** ويقارن. مفيش «اتحفظت» من غير المقارنة دي: الكتابة اللي
 *      ماقريناهاش تبقى ادعاء، مش حفظ.
 *
 * الملف بيتبني من [File] جذر، مش من Context، عشان يتجرّب على مجلد مؤقت في التستات.
 */
class SkillWriter @JvmOverloads constructor(
    private val root: File,
    private val today: () -> String = { utcToday() }
) {

    data class Saved(
        val ok: Boolean,
        val id: String = "",
        val path: String = "",
        val bytes: Int = 0,
        val why: String = "",
        val tools: List<String> = emptyList(),
        val text: String = ""
    )

    private val indexFile: File get() = File(root, INDEX)

    /** بيكتب المهارة، ويرجّع معاها الدليل: المسار، الحجم، والنص اللي اتقرا تاني من الملف. */
    fun save(name: String, whenLine: String, text: String): Saved {
        val n = name.trim()
        if (n.isEmpty() || n.length > NAME_MAX) return Saved(false, why = "اسم المهارة لازم من ١ لـ$NAME_MAX حرف")
        val w = whenLine.trim()
        if (w.isEmpty()) return Saved(false, why = "لازم سطر «امتى تُستخدم»")
        if (w.length > SkillCatalog.WHEN_MAX) return Saved(false, why = "سطر «امتى» أطول من ${SkillCatalog.WHEN_MAX} حرف")
        val t = text.trim()
        if (t.isEmpty()) return Saved(false, why = "نص المهارة فاضي")
        if (t.length > SkillCatalog.BODY_MAX) return Saved(false, why = "نص المهارة أطول من ${SkillCatalog.BODY_MAX} حرف")
        val code = SkillCodeScan.names(t)
        if (code.isNotEmpty()) return Saved(false, why = "المهارة فيها كود أو أوامر (" + code.joinToString(",") + ")")
        val direct = SkillScan.scan(t)
        if (direct.isNotEmpty()) return Saved(false, why = "المهارة بتوجّه الوكيل (" + direct.first().rule + ")")
        val id = idFor(n)
        try {
            if (!root.isDirectory && !root.mkdirs()) return Saved(false, why = "مجلد المهارات مش موجود ومش اتخلق")
            val body = File(root, id + ".md")
            body.writeText(t, Charsets.UTF_8)
            upsert(row(id, n, w, t))
            /* القراءة التانية هي الشرط. لو الملف مش زي ما كتبناه، مفيش مهارة. */
            val back = read(id)
            if (back == null || back.trim() != t) {
                return Saved(false, id = id, path = id + ".md", why = "الملف اتكتب ومش زي ما كتبناه لما قريته تاني")
            }
            return Saved(true, id = id, path = id + ".md", bytes = body.length().toInt(), tools = toolsIn(t), text = back)
        } catch (e: Exception) {
            return Saved(false, why = "فشل الحفظ: " + e.javaClass.simpleName)
        }
    }

    /** نص مهارة من الملف، أو null لو مفيش مهارة بالمعرّف ده. مفيش اختراع. */
    fun read(id: String): String? {
        if (!ID.matches(id)) return null
        val f = File(root, id + ".md")
        return try {
            if (f.isFile) f.readText(Charsets.UTF_8) else null
        } catch (e: Exception) {
            null
        }
    }

    /** المعرّفات اللي في الفهرس، عشان الصفحة تقدر تقول «مفيش مهارة بالاسم ده» بدليل. */
    fun ids(): List<String> = try {
        if (indexFile.isFile) indexFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
            .mapNotNull { it.split('\t').firstOrNull()?.trim()?.takeIf { s -> s.isNotEmpty() } }
        else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    /** المعرّف اللي الاسم ده بياخده — عشان اللي برّه يقدر يسأل «المهارة دي هتستبدل مين». */
    fun idOf(name: String): String = idFor(name)

    /** سطر الفهرس للمعرّف ده زي ما هو، أو null لو مش موجود. للنسخ الاحتياطي قبل الاستبدال. */
    fun rowOf(id: String): String? = try {
        if (!ID.matches(id) || !indexFile.isFile) null
        else indexFile.readLines(Charsets.UTF_8).firstOrNull { it.split('\t').firstOrNull()?.trim() == id }
    } catch (e: Exception) {
        null
    }

    /** بيمسح المهارة: الملف وسطره في الفهرس. بيرجّع true لو اتغيّر حاجة. */
    fun remove(id: String): Boolean {
        if (!ID.matches(id)) return false
        var changed = false
        val body = File(root, id + ".md")
        if (body.isFile && body.delete()) changed = true
        try {
            if (indexFile.isFile) {
                val kept = indexFile.readLines(Charsets.UTF_8)
                    .filter { it.isNotBlank() && it.split('\t').firstOrNull()?.trim() != id }
                val next = if (kept.isEmpty()) "" else kept.joinToString("\n") + "\n"
                if (indexFile.readText(Charsets.UTF_8) != next) {
                    indexFile.writeText(next, Charsets.UTF_8)
                    changed = true
                }
            }
        } catch (e: Exception) {
            return changed
        }
        return changed
    }

    /**
     * بيرجّع مهارة زي ما كانت بالظبط: النص وسطر الفهرس اللي اتنسخوا قبل الاستبدال. مفيش إعادة
     * توليد للسطر — السطر المنسوخ هو الحقيقة (تاريخه ومصدره وأدواته زي ما كانوا).
     */
    fun restore(id: String, rowLine: String?, text: String): Boolean {
        if (!ID.matches(id)) return false
        return try {
            root.mkdirs()
            File(root, id + ".md").writeText(text, Charsets.UTF_8)
            if (rowLine != null && rowLine.split('\t').firstOrNull()?.trim() == id) upsert(rowLine)
            read(id)?.trim() == text.trim()
        } catch (e: Exception) {
            false
        }
    }

    private fun upsert(line: String) {
        val id = line.split('\t').first()
        val kept = ArrayList<String>()
        if (indexFile.isFile) {
            for (l in indexFile.readLines(Charsets.UTF_8)) {
                if (l.isBlank()) continue
                if (l.split('\t').first().trim() == id) continue
                kept.add(l)
            }
        }
        kept.add(line)
        indexFile.parentFile?.mkdirs()
        indexFile.writeText(kept.joinToString("\n") + "\n", Charsets.UTF_8)
    }

    /**
     * سطر الفهرس بنفس شكل `assets/skills/index.tsv` بالظبط:
     * id · اسم · «امتى» · تصنيف · أدوات · نسخة · تاريخ · مصدر · خطورة · مسار.
     * المصدر `mine` (فتحي كتبها)، والمسار `<id>.md` لأن [SkillCatalog] بيرفض أي مسار تاني.
     */
    private fun row(id: String, name: String, whenLine: String, text: String): String {
        val tools = toolsIn(text).joinToString(",")
        return listOf(id, name, whenLine, "", tools, "1", today(), "mine", "safe", id + ".md")
            .joinToString("\t")
    }

    /** الأدوات اللي المهارة بتسميها، من قاموس التطبيق نفسه. أي اسم تاني بيفضل نص عادي. */
    private fun toolsIn(text: String): List<String> =
        SkillCatalog.KNOWN_TOOLS.filter {
            /* حدود الاسم على الحروف اللاتينية بس: «بـopen_url» فيها الكشيدة قبل الاسم، والكشيدة
               حرف في Unicode، فحدّ \p{L} كان بيخلي الأداة ماتتلقطش وهي مكتوبة في جملة عربية. */
            Regex("(^|[^A-Za-z0-9_])" + Regex.escape(it) + "($|[^A-Za-z0-9_])").containsMatchIn(text)
        }

    private fun idFor(name: String): String {
        /* المسافات الزيادة بتتشال **قبل** أي حاجة: الاسم اللي زي «  تسعير الشحن  » و«تسعير الشحن»
           لازم يطلعوا نفس المعرّف، وإلا سؤال «هتستبدل مين» بيغلط والاستبدال بيعدّي صامت. */
        val trimmed = name.trim()
        val latin = StringBuilder()
        for (c in trimmed.lowercase(Locale.US)) {
            if (c in 'a'..'z' || c in '0'..'9') latin.append(c)
            else if (c == ' ' || c == '-' || c == '_') latin.append('-')
        }
        var slug = latin.toString().trim('-').replace(Regex("-+"), "-")
        if (slug.length > 24) slug = slug.substring(0, 24).trim('-')
        if (slug.isEmpty() || !ID.matches(slug)) slug = "s" + Integer.toHexString(trimmed.hashCode())
        val id = "mine-" + slug
        return if (id.length > 40) id.substring(0, 40).trim('-') else id
    }

    companion object {
        const val INDEX = "index.tsv"
        const val NAME_MAX = 60
        private val ID = Regex("^[a-z0-9][a-z0-9_-]{0,40}$")

        fun utcToday(): String {
            val f = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            f.timeZone = TimeZone.getTimeZone("UTC")
            return f.format(Date())
        }
    }
}
