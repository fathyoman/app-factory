package com.builder.htmlapp.pkg

import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * متجر الحزم: القايمة من السجل، والحالة من الجهاز.
 *
 * اللي بيتقاس هنا: إن القايمة بتقول الحقيقة — الحزمة اللي لسه مش منشورة مش «جاهزة»، والمجلد
 * اللي فيه نص-نص من محاولة فاشلة مش «متسطّبة». الجزء اللي بينزل من الشبكة بيتقاس على الجهاز
 * في الـCI، لأنه محتاج نت وسياق أندرويد.
 */
class PackStoreTest {

    private fun tmp(): File = Files.createTempDirectory("pack-store").toFile()

    private fun registry(vararg rows: String): String = "{\"packages\":[" + rows.joinToString(",") + "]}"

    private fun row(id: String, type: String, title: String, version: Int, signed: Boolean): String =
        JSONObject()
            .put("id", id).put("type", type).put("title_ar", title)
            .put("version", version).put("files", 2).put("signed", signed)
            .toString()

    @Test
    fun theListSaysWhatIsReallyReady() {
        val json = registry(
            row("design.orbit_night", "design", "ليل مداري", 1, false),
            row("skills.awrad", "skills", "أوراد وقناة الحديث", 1, true),
            row("skills.old", "skills", "قديمة", 2, true),
        )
        val items = PackStore.items(json, setOf("skills.old"))
        assertEquals(3, items.size)
        val theme = items.first { it.id == "design.orbit_night" }
        assertFalse("حزمة مش موقّعة مالهاش تبقى جاهزة", theme.ready)
        assertFalse(theme.installed)
        val awrad = items.first { it.id == "skills.awrad" }
        assertTrue("حزمة موقّعة ومش متسطّبة المفروض تبقى جاهزة", awrad.ready)
        assertEquals("أوراد وقناة الحديث", awrad.titleAr)
        assertEquals(2, awrad.files)
        val old = items.first { it.id == "skills.old" }
        assertTrue(old.installed)
        assertFalse("المسطّبة مش بتتعرض كجاهزة للتحميل تاني", old.ready)
    }

    @Test
    fun aBrokenOrEmptyRegistryIsAnEmptyListNotACrash() {
        assertEquals(0, PackStore.items(null, emptySet()).size)
        assertEquals(0, PackStore.items("", emptySet()).size)
        assertEquals(0, PackStore.items("مش JSON", emptySet()).size)
        assertEquals(0, PackStore.items("{}", emptySet()).size)
        /* صف بلا معرّف أو بلا نوع بيتخطى، مش بيكسر القايمة. */
        assertEquals(0, PackStore.items(registry("{\"type\":\"skills\"}", "{\"id\":\"skills.x\"}"), emptySet()).size)
    }

    @Test
    fun onlyARealInstallTraceCountsAsInstalled() {
        val dir = tmp()
        val skillsDir = File(dir, PkgManager.dirName("skills.trial"))
        skillsDir.mkdirs()
        /* مجلد بلا أثر تثبيت = محاولة ما كملتش، مش حزمة. */
        assertEquals(0, PackStore.installed(dir, listOf("skills.trial")).size)

        File(skillsDir, SkillsPackApplier.RECORD).writeText(
            JSONObject().put("id", "skills.trial").put("version", 3).toString()
        )
        val map = PackStore.installed(dir, listOf("skills.trial", "skills.ghost"))
        assertEquals(1, map.size)
        assertEquals(3, map["skills.trial"])
    }

    @Test
    fun theRealRegistryListsEveryPackThatIsInDist() {
        val registryFile = listOf(
            File("src/main/assets/nova-registry.json"),
            File("app/src/main/assets/nova-registry.json"),
        ).firstOrNull { it.isFile } ?: throw AssertionError("مفيش nova-registry.json")
        val dist = listOf(File("../packs/dist"), File("packs/dist"), File("../../packs/dist"))
            .firstOrNull { it.isDirectory } ?: throw AssertionError("مفيش packs/dist")
        val inDist = (dist.listFiles() ?: emptyArray()).filter { it.isDirectory && File(it, "build.json").isFile }
        val items = PackStore.items(registryFile.readText(), emptySet())
        assertEquals("عدد الحزم في المتجر مش مطابق للي في packs/dist", inDist.size, items.size)
        for (d in inDist) {
            val id = JSONObject(File(d, "build.json").readText()).optString("id")
            assertTrue("حزمة في packs/dist مش في المتجر: " + id, items.any { it.id == id })
        }
        assertTrue("مفيش حزمة واحدة في packs/dist", inDist.isNotEmpty())
    }
}
