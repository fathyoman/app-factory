package com.builder.htmlapp.storage

import android.app.Activity
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** App-private storage inventory. Never traverses shared storage or another app's data. */
class NovaStorageBridge(
    private val activity: Activity,
    private val trusted: () -> Boolean,
    /** مسار الموديل النشط دلوقت — بيتقارن بالملفات عشان النشط مايتعرضش للمسح. */
    private val activeModel: () -> String = { "" }
) {
    private data class Entry(val file: File, val kind: String, val bytes: Long, val modified: Long, val deletable: Boolean)

    /**
     * جذر واحد من جذور مساحة نوفا: المجلد، والاسم اللي الشاشة بتقوله، ونوع محتواه.
     *
     * [kindHint] مقصود: بعض الجذور كلها نوع واحد (الكاش، بيانات الويب، قواعد البيانات)، والتصنيف
     * من المسار وحده كان بيخلط. والنوع هو اللي بيقرر «آمن للمسح» ولا لأ.
     */
    private data class Root(val dir: File, val label: String, val kindHint: String)

    /**
     * سقف المشي. الملفات الكتير أو الوقت الطويل بيخلّوا الفحص يعلّق الصفحة، فالسقفين موجودين —
     * والرد بيقول إن المشي وقف (`truncated`) بدل ما الإجمالي ينقص في صمت. السقف القديم كان ٥٠٠٠
     * ملف، وبيانات الويب لوحدها بتعدّيه بسهولة، فالإجمالي كان أقل من اللي أندرويد بيقوله.
     */
    private val maxFiles = 60_000
    private val maxMs = 2_000L
    private val maxDepth = 12
    private val oldMs = TimeUnit.DAYS.toMillis(7)

    private fun roots(): List<Root> {
        val c = activity.applicationContext
        val out = linkedMapOf<String, Root>()
        fun add(f: File?, label: String, kindHint: String = "") {
            if (f != null) out[f.absoluteFile.path] = Root(f, label, kindHint)
        }
        add(c.filesDir, "بيانات التطبيق"); add(c.cacheDir, "الكاش", "cache")
        add(c.codeCacheDir, "كاش الكود", "cache"); add(c.noBackupFilesDir, "ملفات التطبيق")
        c.getExternalFilesDirs(null).forEachIndexed { i, f -> add(f, if (i == 0) "ملفات التطبيق الخارجية" else "تخزين خارجي إضافي") }
        c.externalCacheDirs.forEachIndexed { i, f -> add(f, if (i == 0) "الكاش الخارجي" else "كاش خارجي إضافي", "cache") }
        /* الجذور اللي كانت برّه الحساب خالص: بيانات الويب (الشات والحزمة المحفوظة في IndexedDB)،
           وقواعد البيانات، والإعدادات. من غيرها الشاشة بتقول رقم أقل من اللي أندرويد بيقوله،
           وسؤال «الـ٩ جيجا دول بتوع إيه» مابيتجاوبش. ومفيش واحد فيهم بيتعلّم «آمن للمسح»:
           IndexedDB هي مصدر الشات نفسه، مش كاش. */
        val dataDir = c.filesDir?.parentFile
        if (dataDir != null) {
            add(File(dataDir, "app_webview"), "بيانات الويب", "web")
            add(File(dataDir, "databases"), "قواعد البيانات", "database")
            add(File(dataDir, "shared_prefs"), "الإعدادات", "settings")
        }
        return out.values.toList()
    }

    private fun kind(file: File, label: String, hint: String = ""): String {
        if (hint.isNotEmpty()) return hint
        val p = file.absolutePath.lowercase(); val n = file.name.lowercase()
        return when {
            label.contains("كاش") || p.contains("/cache/") -> "cache"
            n.endsWith(".part") || n.endsWith(".tmp") || n.endsWith(".temp") -> "temporary"
            n.endsWith(".old") || n.endsWith(".bak") || n.endsWith(".backup") -> "old"
            p.contains("/models/") || p.contains("/model/") || p.contains("/tts/") -> "models"
            p.contains("/database") || n.endsWith(".db") || n.endsWith(".sqlite") -> "database"
            p.contains("/diag/") || p.contains("/logs/") || n.endsWith(".log") || n.endsWith(".jsonl") -> "logs"
            else -> "app_data"
        }
    }

    /** نتيجة المشي: الصفوف، وهل وقف على السقف قبل ما يخلص. */
    private data class Inventory(val rows: List<Entry>, val stopped: Boolean)

    private fun inventory(): Inventory {
        val now = System.currentTimeMillis(); val result = ArrayList<Entry>(); var visited = 0
        val deadline = now + maxMs
        var stopped = false
        val roots = roots().mapNotNull { r ->
            try { Root(r.dir.canonicalFile, r.label, r.kindHint) } catch (_: Exception) { null }
        }
        fun walk(f: File, root: File, label: String, hint: String, depth: Int) {
            if (visited >= maxFiles || depth > maxDepth || System.currentTimeMillis() > deadline) { stopped = true; return }
            visited++
            val canonical = try { f.canonicalFile } catch (_: Exception) { return }
            if (canonical != root && !canonical.path.startsWith(root.path + File.separator)) return
            if (f.isDirectory) {
                (try { f.listFiles() } catch (_: Exception) { null } ?: return).forEach { walk(it, root, label, hint, depth + 1) }
            } else if (f.isFile) {
                val k = kind(f, label, hint); val modified = f.lastModified()
                /* الكاش مالوش لازمة أصلاً، فبيتعلّم آمن على طول. المؤقت والنسخ القديمة لسه
                   محتاجة تعدّي ٧ أيام عشان ما نمسحش تنزيل شغال أو نسخة لسه بتتحرك. */
                val safe = k == "cache" || ((k == "temporary" || k == "old") && now - modified >= oldMs)
                result.add(Entry(f, k, f.length().coerceAtLeast(0), modified, safe))
            }
        }
        roots.forEach { r -> if (r.dir.exists()) walk(r.dir, r.dir, r.label, r.kindHint, 0) }
        return Inventory(result, stopped)
    }

    @JavascriptInterface fun scan(): String {
        if (!trusted()) return JSONObject().put("ok", false).put("error", "غير مصرح").toString()
        return try {
            val inv = inventory(); val rows = inv.rows; val totals = JSONObject(); val counts = JSONObject()
            rows.forEach { e -> totals.put(e.kind, totals.optLong(e.kind) + e.bytes); counts.put(e.kind, counts.optInt(e.kind) + 1) }
            val files = JSONArray()
            rows.sortedByDescending { it.bytes }.take(250).forEach { e ->
                files.put(JSONObject().put("name", e.file.name).put("path", e.file.absolutePath)
                    .put("kind", e.kind).put("bytes", e.bytes).put("modified", e.modified).put("safeToDelete", e.deletable))
            }
            JSONObject().put("ok", true).put("scannedFiles", rows.size).put("truncated", inv.stopped)
                .put("maxFiles", maxFiles).put("totals", totals).put("counts", counts).put("files", files).toString()
        } catch (_: Throwable) { JSONObject().put("ok", false).put("error", "تعذر فحص مساحة نوفا").toString() }
    }

    /** Delete only a scanned old transient file; model, database and app data are never candidates. */
    @JavascriptInterface fun deleteCandidate(path: String, confirmed: Boolean): String {
        if (!trusted()) return "غير مصرح"
        if (!confirmed) return "محتاج تأكيد قبل المسح"
        if (path.isBlank() || path.length > 2048) return "مسار غير صالح"
        return try {
            val target = File(path).canonicalFile
            val allowed = roots().mapNotNull { r -> try { r.dir.canonicalFile } catch (_: Exception) { null } }
            if (!allowed.any { target.path.startsWith(it.path + File.separator) } || !target.isFile) return "الملف مش موجود داخل مساحة نوفا"
            val entry = inventory().rows.firstOrNull { it.file.canonicalFile == target } ?: return "الملف مش ظاهر في تقرير الفحص الحالي"
            if (!entry.deletable || System.currentTimeMillis() - entry.modified < oldMs) return "الحذف الآمن غير مسموح للملف ده"
            if (target.delete()) "اتمسح الملف المؤقت، واتحررت " + entry.bytes + " بايت" else "أندرويد رفض مسح الملف"
        } catch (_: Throwable) { "فشل المسح من غير تغيير ملفات تانية" }
    }

    /** مجلد الموديلات: الرئيسية على التخزين الخارجي، وموديلات الكتالوج جواه في `cat/`. */
    private fun modelsRoot(): File {
        val c = activity.applicationContext
        return File(c.getExternalFilesDir(null) ?: c.filesDir, "models")
    }

    /**
     * كل ملفات الموديل: (الملف، الحجم، هل هو موديل كتالوج).
     *
     * الموديل هو أي ملف محرك بيقراه: `.gguf` لـllama.cpp و`.litertlm` لـLiteRT-LM. القايمة كانت
     * `.gguf` بس، وأكبر ملفين على تليفون فتحي (Gemma 4 الجديد وQwen القديم) كانوا برّاها — فالشاشة
     * اللي المفروض تجاوب «المساحة بتاعة إيه» مكانتش بتوريهم أصلاً، ولا كان ينفع يمسحهم.
     */
    private fun modelFiles(): List<Triple<File, Long, Boolean>> {
        val out = ArrayList<Triple<File, Long, Boolean>>()
        val root = modelsRoot()
        root.listFiles()?.forEach { f ->
            if (f.isFile && isModelName(f.name)) out.add(Triple(f, try { f.length() } catch (_: Throwable) { 0L }, false))
        }
        File(root, "cat").listFiles()?.forEach { id ->
            if (!id.isDirectory) return@forEach
            id.listFiles()?.forEach { g ->
                if (g.isFile && isModelName(g.name)) out.add(Triple(g, try { g.length() } catch (_: Throwable) { 0L }, true))
            }
        }
        return out.sortedByDescending { it.second }
    }

    /** امتدادات ملفات الموديل اللي محرك من محركات التطبيق بيقراها. */
    private fun isModelName(name: String): Boolean =
        name.endsWith(".gguf", true) || name.endsWith(".litertlm", true)

    /**
     * جرد الموديلات للعرض والمسح اليدوي بس. مفيش أي مسح تلقائي: النشط بيتعلّم `active=true`
     * والشاشة مابتورش له زرار مسح أصلاً، والحارس هنا كمان بيرفضه.
     */
    @JavascriptInterface fun models(): String {
        if (!trusted()) return JSONObject().put("ok", false).put("error", "غير مصرح").toString()
        return try {
            val active = try { File(activeModel()).canonicalPath } catch (_: Throwable) { activeModel() }
            var total = 0L
            val arr = JSONArray()
            modelFiles().forEach { (f, bytes, catalog) ->
                val cp = try { f.canonicalPath } catch (_: Throwable) { f.absolutePath }
                total += bytes
                arr.put(JSONObject().put("name", f.name).put("path", f.absolutePath)
                    .put("bytes", bytes).put("catalog", catalog).put("active", cp == active))
            }
            JSONObject().put("ok", true).put("totalBytes", total).put("activePath", active).put("models", arr).toString()
        } catch (_: Throwable) { JSONObject().put("ok", false).put("error", "تعذر قراءة الموديلات").toString() }
    }

    /** مسح موديل واحد بطلب صريح من الشاشة. النشط وموديلات غيره مرفوضين. */
    @JavascriptInterface fun deleteModel(path: String, confirmed: Boolean): String {
        if (!trusted()) return "غير مصرح"
        if (!confirmed) return "محتاج تأكيد قبل المسح"
        if (path.isBlank() || path.length > 2048) return "مسار غير صالح"
        return try {
            val target = File(path).canonicalFile
            val roots = listOf(modelsRoot(), File(modelsRoot(), "cat")).mapNotNull { r ->
                try { r.canonicalFile } catch (_: Throwable) { null }
            }
            if (!roots.any { target.path.startsWith(it.path + File.separator) }) return "الملف مش جوه مجلد الموديلات"
            if (!target.isFile || !(target.name.endsWith(".gguf", true) || target.name.endsWith(".litertlm", true))) return "ده مش ملف موديل"
            val active = try { File(activeModel()).canonicalPath } catch (_: Throwable) { activeModel() }
            if (active.isNotBlank() && target.path == active) return "ده الموديل النشط — مش هيت مسح"
            val bytes = try { target.length() } catch (_: Throwable) { 0L }
            if (target.delete()) {
                /* الجزء اللي نزل جانب الموديل (`.part`) بيمسح معاه: مئات الميجا ناقصة مالهاش لازمة
                   بعد ما الموديل نفسه اتمسح، وكانت بتفضل على الديسك للأبد. */
                try { File(target.path + ".part").takeIf { it.isFile }?.delete() } catch (_: Throwable) {}
                "اتمسح الموديل، واتحرر " + bytes + " بايت"
            } else "أندرويد رفض مسح الملف"
        } catch (_: Throwable) { "فشل المسح من غير تغيير ملفات تانية" }
    }
}
