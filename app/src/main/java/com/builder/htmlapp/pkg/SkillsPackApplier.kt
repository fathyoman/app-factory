package com.builder.htmlapp.pkg

import com.builder.htmlapp.engine.skills.SkillCatalog
import com.builder.htmlapp.engine.skills.SkillWriter
import com.builder.htmlapp.packs.PackInstall
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * تنفيذ [PkgManager.Installer] لحزم المهارات: الحزمة بتدخل مكتبة المهارات على الجهاز من غير APK.
 *
 * الشكل: حزمة `skills.<name>`، وكل ملف فيها `skill-<slug>.json` فيه تلات حقول بس —
 * `name` و`when` (سطر «امتى تُستخدم») و`text`. ملف لكل مهارة عشان كل واحدة تتفحص لوحدها، وأي
 * واحدة ترفضها القواعد ترفض الحزمة كلها بدل ما تدخل نصّها.
 *
 * ليه ده رفيع: الكتابة بتتم بنفس [SkillWriter] اللي `save_skill` بيكتب بيه — يعني نفس فحص الاسم
 * وسطر «امتى» ونفس رفض الكود والحقن ونفس القراءة التانية بعد الكتابة. مفيش قواعد تانية للمهارات
 * الجاية من حزمة، ولو القواعد اتشدّدت في مكان، الاتنين بيتشدّدوا مع بعض.
 *
 * اللي بيتسجل ومكتوب مش ضمني:
 *  - **سجل الحزمة** (`skills.json` جوّه مجلد الحزمة): معرّفات المهارات اللي دخلت، والنسخة، والتاريخ.
 *    الإزالة والرجوع بيمشوا على السجل ده بالظبط، مش على تخمين من الأسماء.
 *  - **الاستبدال مش صامت**: لو مهارة بنفس المعرّف موجودة قبل الحزمة، نصها وسطرها بيتنسخوا في
 *    `replaced/` جوّه مجلد الحزمة، والسجل بيقول `replaced: true`. الإزالة بترجّعهم زي ما كانوا.
 *  - **فشل في النص = رجوع كامل**: أي ملف بيفشل، اللي اتكتب قبله بيتشال واللي اتستبدل بيترجع.
 *
 * اللي ما بيعملهوش: ما بيقررش. التوقيع والتوافق والموافقة كلهم قبل ما يتنادى ([PkgManager])،
 * وما بيلمسش الـprompt ولا بيختار مهارة — [com.builder.htmlapp.engine.skills.SkillCatalog] هو
 * اللي بيختار وقت الرسالة، وقواعده هي اللي بتحكم.
 */
class SkillsPackApplier(
    private val skillsRoot: File,
    private val packsDir: File,
    private val logFile: File,
    private val baseUrl: String = PackInstallAdapter.BASE_URL,
    private val fetch: (String, File, Long, String) -> PackInstall.Fetch = { url, dest, size, sha ->
        PackInstallAdapter.httpFetch(url, dest, size, sha)
    },
    private val today: () -> String = { SkillWriter.utcToday() },
) : PkgManager.Installer {

    private val writer get() = SkillWriter(skillsRoot, today)

    override fun install(manifest: PkgManifest, confirmed: Boolean): PkgManager.Step {
        if (!confirmed) return PkgManager.Step.Refused("التثبيت مش هيبدأ غير لما تدوس موافقة")
        if (manifest.type != TYPE) return PkgManager.Step.Refused("الحزمة مش حزمة مهارات: " + manifest.type)
        val dir = File(packsDir, PkgManager.dirName(manifest.id))
        if (File(dir, RECORD).isFile) return PkgManager.Step.Refused("الحزمة متسطّبة بالفعل — شيلها الأول")
        val base = baseUrl.trimEnd('/')
        if (!base.startsWith("https://")) return PkgManager.Step.Refused("مصدر الحزم لازم يكون https")
        if (manifest.files.isEmpty()) return PkgManager.Step.Refused("الحزمة مفيهاش ولا مهارة")

        val w = writer
        val done = ArrayList<Entry>()
        val backups = ArrayList<Backup>()
        var step: PkgManager.Step = PkgManager.Step.Ok
        try {
            for (f in manifest.files) {
                if (!FILE_RE.matches(f.name)) {
                    step = PkgManager.Step.Refused("اسم ملف مش صالح في حزمة مهارات: " + f.name)
                    break
                }
                val dest = File(dir, "src/" + f.name)
                when (val got = fetch(base + "/" + manifest.id + "/" + f.name, dest, f.bytes, f.sha256)) {
                    is PackInstall.Fetch.Ok -> Unit
                    is PackInstall.Fetch.Refused -> {
                        step = PkgManager.Step.Refused(got.why)
                        break
                    }
                    is PackInstall.Fetch.Failed -> {
                        step = PkgManager.Step.Failed(got.why)
                        break
                    }
                    else -> {
                        step = PkgManager.Step.Failed("نتيجة تنزيل مش معروفة")
                        break
                    }
                }
                val one = readSkill(dest)
                if (one == null) {
                    step = PkgManager.Step.Refused("ملف مهارة مش مقروء: " + f.name + " (لازم name و when و text)")
                    break
                }
                val id = w.idOf(one.name)
                val prevText = w.read(id)
                val prevRow = w.rowOf(id)
                val saved = w.save(one.name, one.whenLine, one.text)
                if (!saved.ok) {
                    step = PkgManager.Step.Refused("مهارة مرفوضة (" + f.name + "): " + saved.why)
                    break
                }
                var replaced = false
                if (prevText != null) {
                    backup(dir, id, prevRow, prevText)
                    backups.add(Backup(id, prevRow, prevText))
                    replaced = true
                }
                done.add(Entry(saved.id, one.name, one.whenLine, replaced))
            }
        } catch (e: Exception) {
            step = PkgManager.Step.Failed("التثبيت اتقطع: " + e.javaClass.simpleName)
        }

        if (step !is PkgManager.Step.Ok) {
            /* رجوع كامل: اللي دخل بيتشال، واللي اتستبدل بيترجع. الحزمة ما بتسيبش أثر نص-نص. */
            for (e in done) w.remove(e.id)
            for (b in backups) w.restore(b.id, b.row, b.text)
            deleteTree(dir)
            note("skills install refused " + manifest.id + " v" + manifest.version)
            return step
        }
        if (!writeRecord(dir, manifest, done)) {
            for (e in done) w.remove(e.id)
            for (b in backups) w.restore(b.id, b.row, b.text)
            deleteTree(dir)
            return PkgManager.Step.Failed("مقدرتش أكتب سجل الحزمة — اترجعت كلها")
        }
        try { SkillCatalog.invalidateAll() } catch (e: Throwable) { /* كاش بس */ }
        note("skills install " + manifest.id + " v" + manifest.version + " skills=" + done.size +
            " replaced=" + done.count { it.replaced })
        return PkgManager.Step.Ok
    }

    override fun remove(id: String): PkgManager.Step {
        val dir = File(packsDir, PkgManager.dirName(id))
        val record = readRecord(dir) ?: return PkgManager.Step.Refused("الحزمة مش متسطّبة")
        val w = writer
        for (e in record) {
            w.remove(e.id)
            val row = File(File(dir, REPLACED), e.id + ".row")
            val body = File(File(dir, REPLACED), e.id + ".md")
            if (body.isFile) {
                w.restore(e.id, if (row.isFile) row.readText(Charsets.UTF_8) else null, body.readText(Charsets.UTF_8))
            }
        }
        val ok = deleteTree(dir)
        try { SkillCatalog.invalidateAll() } catch (e: Throwable) { /* كاش بس */ }
        note("skills remove " + id + " skills=" + record.size)
        return if (ok) PkgManager.Step.Ok else PkgManager.Step.Failed("اتشالت المهارات، ومجلد الحزمة ماقدرتش أمسحه")
    }

    /**
     * الرجوع لحزمة مهارات = إزالة اللي دخلت ورد اللي اتستبدل. مفيش «نسخة قديمة» مخزّنة، لأن
     * الحزمة مش بتعمل نسخة من مكتبة المهارات كلها — والادعاء بغير كده كان هيبقى كلام.
     */
    override fun rollback(id: String): PkgManager.Step {
        val dir = File(packsDir, PkgManager.dirName(id))
        if (readRecord(dir) == null) return PkgManager.Step.Refused("الحزمة مش متسطّبة")
        val step = remove(id)
        note("skills rollback " + id + " = remove + restore replaced")
        return step
    }

    /** مهارة واحدة من ملف: تلات حقول، ومفيش حقل زيادة بيتخمّن. */
    private fun readSkill(file: File): One? {
        if (!file.isFile) return null
        val o = try {
            JSONObject(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            return null
        }
        val name = o.optString("name").trim()
        val whenLine = o.optString("when").trim()
        val text = o.optString("text").trim()
        if (name.isEmpty() || whenLine.isEmpty() || text.isEmpty()) return null
        return One(name, whenLine, text)
    }

    private fun backup(dir: File, id: String, row: String?, text: String) {
        val at = File(dir, REPLACED)
        at.mkdirs()
        File(at, id + ".md").writeText(text, Charsets.UTF_8)
        if (row != null) File(at, id + ".row").writeText(row, Charsets.UTF_8)
    }

    private fun writeRecord(dir: File, manifest: PkgManifest, done: List<Entry>): Boolean = try {
        dir.mkdirs()
        val skills = JSONArray()
        for (e in done) {
            skills.put(
                JSONObject()
                    .put("id", e.id)
                    .put("name", e.name)
                    .put("when", e.whenLine)
                    .put("replaced", e.replaced)
            )
        }
        val record = JSONObject()
            .put("id", manifest.id)
            .put("version", manifest.version)
            .put("installed_at", today())
            .put("skills", skills)
        File(dir, RECORD).writeText(record.toString(2) + "\n", Charsets.UTF_8)
        File(dir, RECORD).isFile
    } catch (e: Exception) {
        false
    }

    private fun readRecord(dir: File): List<Entry>? {
        val f = File(dir, RECORD)
        if (!f.isFile) return null
        val root = try {
            JSONObject(f.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            return null
        }
        val arr = root.optJSONArray("skills") ?: return null
        val out = ArrayList<Entry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            if (id.isEmpty()) continue
            out.add(Entry(id, o.optString("name"), o.optString("when"), o.optBoolean("replaced")))
        }
        return out
    }

    private fun note(line: String) {
        try {
            logFile.parentFile?.mkdirs()
            java.io.FileOutputStream(logFile, true).use { out ->
                out.write((System.currentTimeMillis().toString() + " " + line + "\n").toByteArray(Charsets.UTF_8))
            }
        } catch (e: Exception) {
            /* السجل التشخيصي مش أهم من التثبيت نفسه. */
        }
    }

    private fun deleteTree(f: File): Boolean {
        if (!f.exists()) return true
        val kids = f.listFiles()
        if (kids != null) for (k in kids) if (!deleteTree(k)) return false
        return f.delete()
    }

    private data class One(val name: String, val whenLine: String, val text: String)

    private data class Entry(val id: String, val name: String, val whenLine: String, val replaced: Boolean)

    private data class Backup(val id: String, val row: String?, val text: String)

    companion object {
        /** نوع الحزمة في [PkgManifests.TYPES]. */
        const val TYPE = "skills"

        /** سجل الحزمة جوّه مجلدها: اللي دخل بالظبط. */
        const val RECORD = "skills.json"

        /** نسخ المهارات اللي اتستبدلت، عشان الإزالة ترجّعها. */
        const val REPLACED = "replaced"

        private val FILE_RE = Regex("^skill-[a-z0-9][a-z0-9_-]{0,40}\\.json$")
    }
}
