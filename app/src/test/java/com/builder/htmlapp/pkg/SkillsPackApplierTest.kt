package com.builder.htmlapp.pkg

import com.builder.htmlapp.engine.skills.SkillWriter
import com.builder.htmlapp.packs.PackInstall
import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * حزمة المهارات: اللي بتدخل، واللي بيتسجل، واللي بيترجع.
 *
 * أهم تستين هنا مش «التثبيت نجح»: الأول إن **الاستبدال مش صامت** (مهارة فتحي اللي بنفس الاسم
 * بتترجع زي ما كانت بعد الإزالة)، والتاني إن **الفشل في النص بيرجّع كل حاجة** — حزمة ناقصة
 * بتسيب مكتبة أنصاف مهارات أسوأ من حزمة مرفوضة.
 */
class SkillsPackApplierTest {

    private fun tmp(name: String): File = Files.createTempDirectory(name).toFile()

    private fun manifest(files: List<Pair<String, String>>, type: String = "skills", id: String = "skills.trial"): PkgManifest {
        val list = files.map { (name, body) ->
            PkgFile(name, body.toByteArray(Charsets.UTF_8).size.toLong(), sha256(body))
        }
        return PkgManifest(1, id, type, 1, 1400, emptyList(), emptyList(), list, "sig")
    }

    private fun sha256(text: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun skillFile(name: String, whenLine: String, text: String): String =
        JSONObject().put("name", name).put("when", whenLine).put("text", text).toString()

    private fun applier(root: File, packs: File, body: (String) -> String): SkillsPackApplier {
        val log = File(root.parentFile, "pkg.log")
        return SkillsPackApplier(
            skillsRoot = root,
            packsDir = packs,
            logFile = log,
            fetch = { url, dest, _, _ ->
                val name = url.substringAfterLast('/')
                if (!body(name).isEmpty()) {
                    dest.parentFile?.mkdirs()
                    dest.writeText(body(name), Charsets.UTF_8)
                    PackInstall.Fetch.Ok
                } else {
                    PackInstall.Fetch.Failed("مفيش ملف بالاسم " + name)
                }
            },
            today = { "2027-01-01" },
        )
    }

    @Test
    fun installsEachSkillAndRecordsExactlyWhatWentIn() {
        val skills = tmp("skills")
        val packs = tmp("packs")
        val a = skillFile("تسعير الشحن", "لما يجي سعر شحنة", "افتح الصفحة وخد السعر وسجله.")
        val b = skillFile("ملخص يومي", "لما أطلب ملخص", "جمع اللي اتعمل النهاردة في سطرين.")
        val files = mapOf("skill-a.json" to a, "skill-b.json" to b)
        val step = applier(skills, packs, { files[it] ?: "" })
            .install(manifest(files.map { it.key to it.value }), confirmed = true)

        assertTrue("التثبيت فشل: " + (step as? PkgManager.Step.Refused)?.why, step is PkgManager.Step.Ok)
        val writer = SkillWriter(skills, today = { "2027-01-01" })
        assertEquals(2, writer.ids().size)
        assertTrue(File(skills, writer.idOf("تسعير الشحن") + ".md").isFile)
        assertTrue(File(skills, writer.idOf("ملخص يومي") + ".md").isFile)

        val record = JSONObject(File(File(packs, PkgManager.dirName("skills.trial")), "skills.json").readText())
        assertEquals("skills.trial", record.getString("id"))
        assertEquals(2, record.getJSONArray("skills").length())
        for (i in 0 until record.getJSONArray("skills").length()) {
            assertFalse("مفيش حاجة اتستبدلت", record.getJSONArray("skills").getJSONObject(i).getBoolean("replaced"))
        }
    }

    @Test
    fun aReplacedSkillComesBackExactlyAfterRemoval() {
        val skills = tmp("skills")
        val packs = tmp("packs")
        val writer = SkillWriter(skills, today = { "2026-12-20" })
        val mine = writer.save("تسعير الشحن", "لما يجي سعر شحنة", "طريقتي أنا في التسعير.")
        assertTrue(mine.ok)

        val pack = skillFile("تسعير الشحن", "لما يجي سعر شحنة", "طريقة الحزمة: خد السعر من الصفحة.")
        val files = mapOf("skill-a.json" to pack)
        val a = applier(skills, packs, { files[it] ?: "" })
        val step = a.install(manifest(listOf("skill-a.json" to pack)), confirmed = true)
        assertTrue("التثبيت فشل: " + (step as? PkgManager.Step.Refused)?.why, step is PkgManager.Step.Ok)

        /* الاستبدال مكتوب: المهارة بقت بتاعة الحزمة، والسجل بيقول replaced=true، والنسخة القديمة
           محفوظة — يعني الإزالة مش هتضيّع شغل فتحي. */
        assertEquals("طريقة الحزمة: خد السعر من الصفحة.", writer.read(mine.id)?.trim())
        val record = JSONObject(File(File(packs, PkgManager.dirName("skills.trial")), "skills.json").readText())
        assertTrue(record.getJSONArray("skills").getJSONObject(0).getBoolean("replaced"))
        assertTrue(File(File(File(packs, PkgManager.dirName("skills.trial")), "replaced"), mine.id + ".md").isFile)

        assertTrue(a.remove("skills.trial") is PkgManager.Step.Ok)
        assertEquals("طريقتي أنا في التسعير.", writer.read(mine.id)?.trim())
        assertTrue("سطر الفهرس لازم يرجع زي ما كان", writer.rowOf(mine.id)!!.contains("2026-12-20"))
        assertFalse(File(packs, PkgManager.dirName("skills.trial")).exists())
    }

    @Test
    fun withoutApprovalNothingIsWritten() {
        val skills = tmp("skills")
        val packs = tmp("packs")
        val pack = skillFile("حاجة", "لما أحتاجها", "نص.")
        val files = mapOf("skill-a.json" to pack)
        val step = applier(skills, packs, { files[it] ?: "" })
            .install(manifest(listOf("skill-a.json" to pack)), confirmed = false)
        assertTrue(step is PkgManager.Step.Refused)
        assertEquals(0, SkillWriter(skills).ids().size)
        assertFalse(File(packs, PkgManager.dirName("skills.trial")).exists())
    }

    @Test
    fun aWrongTypeIsRefusedBeforeAnythingHappens() {
        val skills = tmp("skills")
        val packs = tmp("packs")
        val pack = skillFile("حاجة", "لما أحتاجها", "نص.")
        val files = mapOf("skill-a.json" to pack)
        val step = applier(skills, packs, { files[it] ?: "" })
            .install(manifest(listOf("skill-a.json" to pack), type = "design", id = "design.x"), confirmed = true)
        assertTrue(step is PkgManager.Step.Refused)
        assertTrue((step as PkgManager.Step.Refused).why.contains("مش حزمة مهارات"))
    }

    @Test
    fun oneBadFileRollsBackTheWholePack() {
        val skills = tmp("skills")
        val packs = tmp("packs")
        val good = skillFile("سليمة", "لما أحتاجها", "نص سليم.")
        val bad = JSONObject().put("name", "ناقصة").put("when", "لما أحتاجها").toString()
        val files = mapOf("skill-a.json" to good, "skill-b.json" to bad)
        val step = applier(skills, packs, { files[it] ?: "" })
            .install(manifest(listOf("skill-a.json" to good, "skill-b.json" to bad)), confirmed = true)

        assertTrue("المفروض تترفض", step is PkgManager.Step.Refused)
        assertEquals("السليمة لازم تتشال مع الحزمة", 0, SkillWriter(skills).ids().size)
        assertFalse(File(packs, PkgManager.dirName("skills.trial")).exists())
    }

    @Test
    fun removingSomethingThatIsNotInstalledSaysSo() {
        val skills = tmp("skills")
        val packs = tmp("packs")
        val step = applier(skills, packs, { "" }).remove("skills.ghost")
        assertTrue(step is PkgManager.Step.Refused)
    }
}
