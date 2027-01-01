package com.builder.htmlapp.registry

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * تست السجل الحقيقي: بيقرا `assets/nova-registry.json` اللي بيتولّد في البناء، مش نسخة مكتوبة
 * بإيد. لو المولّد طلّع سجل بايظ (معرّف مكرر، عنصر بلا وظيفة، نسخة صفر)، التست ده بيفشل.
 */
class NovaRegistryTest {

    private fun asset(): File {
        val candidates = listOf(
            File("src/main/assets/nova-registry.json"),
            File("app/src/main/assets/nova-registry.json"),
        )
        for (f in candidates) if (f.exists()) return f
        throw AssertionError("مفيش nova-registry.json في الأصول — شغّل scripts/gen-registry.mjs")
    }

    private fun loaded(): NovaRegistry.Loaded = NovaRegistry.parse(asset().readText())

    @Test
    fun theRealRegistryParses() {
        val l = loaded()
        assertTrue("السجل اتفشل يتقري: " + l.dropped.joinToString(" · "), l.dropped.isEmpty())
        assertTrue("السجل فاضي", l.entries.size > 400)
    }

    @Test
    fun everyEntryHasAnIdAndAFunction() {
        val l = loaded()
        val problems = l.problems()
        assertEquals("عيوب في السجل: " + problems.take(5).joinToString(" · "), 0, problems.size)
    }

    @Test
    fun countsInTheFileMatchTheEntries() {
        val root = JSONObject(asset().readText())
        val declared = root.getJSONObject("counts").getInt("entries")
        assertEquals(declared, loaded().entries.size)
    }

    @Test
    fun nothingIsBroken() {
        assertEquals("عناصر بلا تنفيذ في السجل", 0, loaded().broken)
    }

    @Test
    fun everyIdHasAShape() {
        for (e in loaded().entries) {
            assertTrue("معرّف مش على الشكل: " + e.id, e.id.contains(".") && !e.id.contains(" "))
        }
    }

    @Test
    fun bothSurfacesAreCovered() {
        val l = loaded()
        val page = l.entries.count { it.surface == "page" }
        val native = l.entries.count { it.surface == "native" }
        assertTrue("الصفحة مش مغطاة", page > 200)
        assertTrue("الشل الأصلي مش مغطى", native > 50)
    }

    @Test
    fun pageToolsAndNativeToolsAreBothThere() {
        val l = loaded()
        val pageTools = l.entries.filter { it.kind == "tool" && it.surface == "page" }
        val nativeTools = l.entries.filter { it.kind == "tool" && it.surface == "native" }
        assertTrue("أدوات الصفحة ناقصة", pageTools.size > 90)
        assertTrue("أدوات الشل ناقصة", nativeTools.size > 10)
        assertNotNull("أداة مش موجودة في السجل: save_note", l.byId("tool.save_note"))
        assertNull("معرّف مش المفروض يكون موجود", l.byId("tool.مش_موجود"))
    }

    @Test
    fun aMissingOrBrokenFileIsNotACrash() {
        assertEquals(0, NovaRegistry.parse(null).entries.size)
        assertEquals(0, NovaRegistry.parse("").entries.size)
        assertEquals(0, NovaRegistry.parse("مش JSON").entries.size)
        assertEquals(0, NovaRegistry.parse("{}").entries.size)
        assertTrue(NovaRegistry.parse("مش JSON").dropped.isNotEmpty())
    }

    @Test
    fun anEntryWithoutAFunctionIsReported() {
        val json = "{\"entries\":[{\"id\":\"x.y\",\"kind\":\"button\",\"state\":\"on\",\"function\":\"\",\"version\":1}]}"
        val l = NovaRegistry.parse(json)
        assertEquals(1, l.entries.size)
        assertEquals(1, l.problems().size)
    }

    @Test
    fun aDuplicateIdIsReported() {
        val one = "{\"id\":\"x.y\",\"kind\":\"button\",\"state\":\"on\",\"function\":\"f()\",\"version\":1}"
        val l = NovaRegistry.parse("{\"entries\":[" + one + "," + one + "]}")
        assertEquals(2, l.entries.size)
        assertEquals(1, l.problems().size)
    }

    @Test
    fun anInstalledPackJoinsTheRegistry() {
        val json = "{\"entries\":[{\"id\":\"theme.classic\",\"kind\":\"theme\",\"state\":\"on\",\"function\":\"f()\",\"version\":1}]}"
        val before = NovaRegistry.parse(json)
        val after = NovaRegistry.withInstalled(before, listOf(NovaRegistry.InstalledPack("design.orbit_night", "ليل مداري", 3)))
        assertEquals(before.entries.size + 1, after.entries.size)
        val pack = after.byId("pack.design.orbit_night")
        assertNotNull("الحزمة مش اتضافت للسجل", pack)
        assertEquals("pack", pack!!.kind)
        assertEquals("installed", pack.surface)
        assertEquals("ليل مداري", pack.titleAr)
        assertEquals(3, pack.version)
        assertEquals("on", pack.state)
        assertEquals(0, after.problems().size)
    }

    @Test
    fun anInstalledPackReplacesTheRepoRowForTheSameId() {
        val json = "{\"entries\":[{\"id\":\"pack.design.orbit_night\",\"kind\":\"pack\",\"surface\":\"repo\",\"state\":\"pending\",\"function\":\"f()\",\"version\":1}]}"
        val after = NovaRegistry.withInstalled(NovaRegistry.parse(json), listOf(NovaRegistry.InstalledPack("design.orbit_night", "ليل مداري", 1)))
        assertEquals(1, after.entries.size)
        val pack = after.byId("pack.design.orbit_night")
        assertEquals("installed", pack!!.surface)
        assertEquals("on", pack.state)
    }

    @Test
    fun aBadInstalledPackIsDroppedWithAReasonNotSilently() {
        val base = NovaRegistry.parse("{\"entries\":[]}")
        val after = NovaRegistry.withInstalled(
            base,
            listOf(
                NovaRegistry.InstalledPack("", "بلا معرّف", 1),
                NovaRegistry.InstalledPack("design.x", "س", 1),
                NovaRegistry.InstalledPack("design.x", "س", 1),
                NovaRegistry.InstalledPack("design.y", "", 0),
            ),
        )
        assertEquals(2, after.entries.size)
        assertEquals(2, after.dropped.size)
        assertTrue(after.dropped.joinToString(" ").contains("design.x"))
        assertEquals(1, after.byId("pack.design.y")!!.version)
        assertEquals("design.y", after.byId("pack.design.y")!!.titleAr)
    }

    @Test
    fun noInstalledPacksLeavesTheRegistryAsItWas() {
        val base = NovaRegistry.parse("{\"entries\":[{\"id\":\"a.b\",\"kind\":\"button\",\"state\":\"on\",\"function\":\"f()\",\"version\":1}]}")
        assertEquals(base.entries.size, NovaRegistry.withInstalled(base, emptyList()).entries.size)
    }

    /**
     * عدد الحزم بيتعدّ من `packs/dist` نفسه، مش رقم مكتوب هنا: الحزم بتزيد طبيعيًا، وتست بيقفل
     * الرقم بيفضل أحمر كل ما حزمة تتضاف — والرقم المكتوب مش بيثبت حاجة أصلًا.
     */
    @Test
    fun everyPackInDistHasARowAndNoRowIsInvented() {
        val l = loaded()
        val dist = listOf(File("../packs/dist"), File("packs/dist"), File("../../packs/dist"))
            .firstOrNull { it.isDirectory }
            ?: throw AssertionError("مفيش packs/dist — التست محتاج جذر الريبو")
        val dirs = (dist.listFiles() ?: emptyArray()).filter { it.isDirectory }
        val withBuild = dirs.filter { File(it, "build.json").isFile }
        assertEquals("عدد صفوف الحزم في السجل مش مطابق لعدد الحزم في packs/dist", withBuild.size, l.ofKind("pack").size)
        for (d in withBuild) {
            val id = JSONObject(File(d, "build.json").readText()).optString("id")
            assertTrue("حزمة في packs/dist مش في السجل: " + d.name, id.isNotEmpty())
            assertNotNull("حزمة في packs/dist مش في السجل: " + id, l.byId("pack." + id))
        }
        assertTrue("مفيش حزمة واحدة في packs/dist", withBuild.isNotEmpty())
    }

    @Test
    fun theRealRegistryKnowsTheSkills() {
        val l = loaded()
        val skills = l.ofKind("skill")
        assertTrue("المهارات مش في السجل: " + skills.size, skills.size >= 100)
        val first = l.byId("skill.linksafe")
        assertNotNull("مهارة linksafe مش في السجل", first)
        assertTrue("مهارة بلا وظيفة", first!!.function.isNotBlank())
        assertEquals("skill", first.surface)
        assertEquals(0, l.problems().size)
    }

    @Test
    fun aSkillFromAPackJoinsTheRegistry() {
        val base = NovaRegistry.parse("{\"entries\":[{\"id\":\"skill.linksafe\",\"kind\":\"skill\",\"state\":\"on\",\"function\":\"f()\",\"version\":1}]}")
        val merged = NovaRegistry.withInstalledSkills(
            base,
            listOf(
                NovaRegistry.InstalledSkill("mine-tasir", "تسعير الشحن", "لما يجي سعر شحنة", "skills.trial"),
                NovaRegistry.InstalledSkill("", "بلا معرّف", "", "skills.trial"),
                NovaRegistry.InstalledSkill("mine-tasir", "مكررة", "", "skills.trial"),
            ),
        )
        assertEquals(2, merged.entries.size)
        assertEquals(2, merged.dropped.size)
        val e = merged.byId("skill.mine-tasir")
        assertNotNull("مهارة الحزمة مش في السجل", e)
        assertEquals("skill", e!!.kind)
        assertEquals("installed", e.surface)
        assertEquals("لما يجي سعر شحنة", e.function)
        assertEquals("الحزمة skills.trial", e.owner)
        assertEquals(0, merged.problems().size)
    }
}
