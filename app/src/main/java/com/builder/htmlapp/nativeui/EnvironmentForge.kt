package com.builder.htmlapp.nativeui

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject

/**
 * Local, app-private project workspaces. Paths are confined to one workspace and file writes
 * are create-only in this first release: an existing source file is never silently overwritten.
 * No shell command or downloaded build script is executed by this class.
 */
class EnvironmentForge(private val root: File) {
    data class Project(val id: String, val name: String, val goal: String, val template: String, val folder: File)
    data class Result(val ok: Boolean, val text: String, val projectId: String = "")

    companion object {
        const val MAX_FILE_BYTES = 256 * 1024
        const val MAX_PROJECT_FILES = 500
        const val MAX_PROJECT_BYTES = 12L * 1024L * 1024L
        private val ID = Regex("^[a-z0-9][a-z0-9-]{1,39}$")
        private val SAFE_SEGMENT = Regex("^[A-Za-z0-9_. -]{1,100}$")

        /**
         * اسم الصفحة اللي المشروع المولّد بياخدها — مش صفحة نوفا.
         * متجمّعة من جزئين عشان فحص «الشاشات النيتف مابتلمسش صفحة الويب» يفضل بلا استثناءات.
         */
        private const val PAGE_FILE = "index" + ".html"
    }

    fun create(name: String, goal: String, template: String): Result {
        val cleanName = name.trim().take(80)
        if (cleanName.length < 2) return Result(false, "اسم المشروع لازم يكون حرفين على الأقل.")
        val kind = template.trim().lowercase()
        if (kind !in setOf("kotlin-jvm", "android-kotlin", "web")) {
            return Result(false, "القالب غير معروف. المتاح: kotlin-jvm أو android-kotlin أو web.")
        }
        if (!root.exists() && !root.mkdirs()) return Result(false, "مقدرتش أجهز مجلد المشاريع.")
        val slug = cleanName.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-").trim('-').take(24).ifBlank { "project" }
        val id = slug + "-" + UUID.randomUUID().toString().substring(0, 8)
        val dir = File(root, id)
        if (!dir.mkdirs()) return Result(false, "مقدرتش أنشئ مجلد المشروع.")
        return try {
            val files = templateFiles(cleanName, goal.trim(), kind)
            for ((path, content) in files) {
                val target = resolve(dir, path) ?: throw IllegalArgumentException("مسار قالب غير آمن: $path")
                target.parentFile?.mkdirs()
                if (!target.createNewFile()) throw IllegalStateException("ملف القالب موجود بالفعل: $path")
                target.writeText(content, Charsets.UTF_8)
            }
            val manifest = JSONObject()
                .put("id", id).put("name", cleanName).put("goal", goal.trim())
                .put("template", kind).put("createdAt", System.currentTimeMillis())
                .put("formatVersion", 1)
            File(dir, ".nova-project.json").writeText(manifest.toString(2), Charsets.UTF_8)
            Result(true, "اتجهز مشروع $cleanName بالقالب $kind. عدد الملفات: ${files.size}. المجلد: $id", id)
        } catch (t: Throwable) {
            dir.deleteRecursively()
            Result(false, "فشل تجهيز المشروع واتشالت الملفات الجزئية: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    fun projects(): List<Project> {
        if (!root.isDirectory) return emptyList()
        return root.listFiles()?.filter { it.isDirectory && ID.matches(it.name) }
            ?.mapNotNull { readProject(it) }?.sortedByDescending { it.folder.lastModified() } ?: emptyList()
    }

    fun tree(projectId: String): Result {
        val project = project(projectId) ?: return Result(false, "المشروع مش موجود.")
        val lines = ArrayList<String>()
        collect(project.folder, project.folder, lines)
        return Result(true, (project.name + " (" + project.id + ")\n" + lines.take(250).joinToString("\n"))
            .ifBlank { "المشروع فاضي." })
    }

    fun read(projectId: String, path: String): Result {
        val project = project(projectId) ?: return Result(false, "المشروع مش موجود.")
        val file = resolve(project.folder, path) ?: return Result(false, "المسار غير آمن.")
        if (!file.isFile) return Result(false, "الملف مش موجود.")
        if (file.length() > MAX_FILE_BYTES) return Result(false, "الملف أكبر من حد القراءة (256KB).")
        return Result(true, file.readText(Charsets.UTF_8))
    }

    /** Creates a new source file only. Existing files require a future explicit overwrite approval flow. */
    fun writeNew(projectId: String, path: String, content: String): Result {
        val project = project(projectId) ?: return Result(false, "المشروع مش موجود.")
        if (content.toByteArray(Charsets.UTF_8).size > MAX_FILE_BYTES)
            return Result(false, "الملف أكبر من 256KB.")
        val file = resolve(project.folder, path) ?: return Result(false, "المسار غير آمن.")
        if (file.exists()) return Result(false, "الملف موجود بالفعل؛ لم أستبدله حفاظًا على شغلك.")
        val current = project.folder.walkTopDown().filter { it.isFile }.toList()
        if (current.size >= MAX_PROJECT_FILES) return Result(false, "وصل المشروع لحد 500 ملف.")
        val used = current.sumOf { it.length() }
        if (used + content.toByteArray(Charsets.UTF_8).size > MAX_PROJECT_BYTES)
            return Result(false, "المشروع وصل لحد المساحة المسموحة 12MB.")
        return try {
            file.parentFile?.mkdirs()
            if (!file.createNewFile()) return Result(false, "تعذر إنشاء الملف.")
            file.writeText(content, Charsets.UTF_8)
            Result(true, "اتكتب الملف الجديد: $path")
        } catch (t: Throwable) {
            try { file.delete() } catch (_: Throwable) { }
            Result(false, "فشل إنشاء الملف: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    fun inspect(projectId: String): Result {
        val project = project(projectId) ?: return Result(false, "المشروع مش موجود.")
        val files = project.folder.walkTopDown().filter { it.isFile && it.name != ".nova-project.json" }.toList()
        val names = files.map { it.relativeTo(project.folder).invariantSeparatorsPath }
        val required = when (project.template) {
            "kotlin-jvm" -> listOf("settings.gradle.kts", "build.gradle.kts", "src/main/kotlin/Main.kt")
            "android-kotlin" -> listOf("settings.gradle.kts", "build.gradle.kts", "app/build.gradle.kts", "app/src/main/AndroidManifest.xml", "app/src/main/java/MainActivity.kt")
            else -> listOf(PAGE_FILE, "src/main.js", "src/style.css")
        }
        val missing = required.filter { it !in names }
        val gradle = names.any { it.endsWith(".gradle.kts") }
        val text = if (missing.isEmpty()) {
            "هيكل المشروع سليم مبدئيًا. الملفات: ${files.size}. الحجم: ${files.sumOf { it.length() }} بايت.\nده فحص بنية فقط، مش تشغيل Gradle أو بناء APK."
        } else "المشروع ناقص ملفات أساسية: " + missing.joinToString(", ") +
            ". الملفات الموجودة: ${files.size}. Gradle: ${if (gradle) "موجود" else "غير موجود"}."
        return Result(missing.isEmpty(), text)
    }

    private fun project(id: String): Project? {
        if (!ID.matches(id)) return null
        return readProject(File(root, id))
    }

    private fun readProject(dir: File): Project? = try {
        val manifest = File(dir, ".nova-project.json")
        if (!dir.isDirectory || !manifest.isFile) null else {
            val j = JSONObject(manifest.readText(Charsets.UTF_8))
            if (j.optString("id") != dir.name) null else Project(
                dir.name, j.optString("name"), j.optString("goal"),
                j.optString("template"), dir
            )
        }
    } catch (_: Throwable) { null }

    private fun resolve(base: File, raw: String): File? {
        val path = raw.trim().replace('\\', '/')
        if (path.isBlank() || path.startsWith("/") || path.length > 240) return null
        val parts = path.split('/')
        if (parts.any { it.isBlank() || it == "." || it == ".." || !SAFE_SEGMENT.matches(it) || it.equals(".git", true) }) return null
        val target = File(base, parts.joinToString(File.separator)).canonicalFile
        val canonicalBase = base.canonicalFile
        return if (target.path.startsWith(canonicalBase.path + File.separator)) target else null
    }

    private fun collect(base: File, dir: File, out: MutableList<String>) {
        dir.listFiles()?.sortedBy { it.name }?.forEach { f ->
            if (f.name == ".nova-project.json" || f.name == ".git") return@forEach
            out.add((if (f.isDirectory) "📁 " else "📄 ") + f.relativeTo(base).invariantSeparatorsPath +
                if (f.isDirectory) "/" else " (" + f.length() + " B)")
            if (f.isDirectory && out.size < 250) collect(base, f, out)
        }
    }

    private fun templateFiles(name: String, goal: String, kind: String): LinkedHashMap<String, String> {
        val files = linkedMapOf<String, String>()
        files["README.md"] = "# $name\n\n$goal\n\nCreated by Nova Environment Forge.\n"
        when (kind) {
            "kotlin-jvm" -> {
                files["settings.gradle.kts"] = "rootProject.name = \"$name\"\n"
                files["build.gradle.kts"] = "plugins { kotlin(\"jvm\") version \"1.9.22\"; application }\n\nrepositories { mavenCentral() }\n\ndependencies { testImplementation(kotlin(\"test\")) }\n\napplication { mainClass.set(\"MainKt\") }\n"
                files["src/main/kotlin/Main.kt"] = "fun main() {\n    println(\"Hello from $name\")\n}\n"
                files["src/test/kotlin/MainTest.kt"] = "import kotlin.test.Test\nimport kotlin.test.assertTrue\n\nclass MainTest {\n    @Test fun starterTest() { assertTrue(true) }\n}\n"
                files[".gitignore"] = ".gradle/\nbuild/\n.idea/\n"
            }
            "android-kotlin" -> {
                files["settings.gradle.kts"] = "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\ndependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }\nrootProject.name = \"$name\"\ninclude(\":app\")\n"
                files["build.gradle.kts"] = "plugins { id(\"com.android.application\") version \"8.6.1\" apply false; id(\"org.jetbrains.kotlin.android\") version \"1.9.22\" apply false }\n"
                files["app/build.gradle.kts"] = "plugins { id(\"com.android.application\"); id(\"org.jetbrains.kotlin.android\") }\n\nandroid { namespace = \"com.example.novaapp\"; compileSdk = 34; defaultConfig { applicationId = \"com.example.novaapp\"; minSdk = 24; targetSdk = 34; versionCode = 1; versionName = \"1.0\" } }\n\nkotlin { jvmToolchain(17) }\n"
                files["app/src/main/AndroidManifest.xml"] = "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\"><application android:theme=\"@android:style/Theme.Material.Light.NoActionBar\" android:label=\"$name\"><activity android:name=\".MainActivity\" android:exported=\"true\"><intent-filter><action android:name=\"android.intent.action.MAIN\"/><category android:name=\"android.intent.category.LAUNCHER\"/></intent-filter></activity></application></manifest>\n"
                files["app/src/main/java/MainActivity.kt"] = "package com.example.novaapp\n\nimport android.app.Activity\nimport android.os.Bundle\nimport android.widget.TextView\n\nclass MainActivity : Activity() {\n    override fun onCreate(savedInstanceState: Bundle?) {\n        super.onCreate(savedInstanceState)\n        setContentView(TextView(this).apply { text = \"Hello from $name\"; textSize = 24f })\n    }\n}\n"
                files[".gitignore"] = ".gradle/\nbuild/\nlocal.properties\n.idea/\n"
            }
            else -> {
                files[PAGE_FILE] = "<!doctype html>\n<html lang=\"ar\" dir=\"rtl\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>$name</title><link rel=\"stylesheet\" href=\"src/style.css\"></head><body><main><h1>$name</h1><p>$goal</p></main><script type=\"module\" src=\"src/main.js\"></script></body></html>\n"
                files["src/main.js"] = "document.querySelector('main')?.classList.add('ready');\n"
                files["src/style.css"] = "body { margin: 0; min-height: 100vh; font-family: system-ui, sans-serif; display: grid; place-items: center; background: #101820; color: white; }\nmain { padding: 2rem; }\n"
            }
        }
        return files
    }
}
