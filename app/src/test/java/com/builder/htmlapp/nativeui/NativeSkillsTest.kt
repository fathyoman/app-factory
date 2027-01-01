package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الأدوات اللي الموديل مسموحله يطلبها: **قراءة بس**.
 *
 * التست ده بيحرس الباب: لو حد ضاف أداة بتكتب أو بتبعت أو بتحذف، القايمة دي بتتغيّر والتست بيقع —
 * يعني القرار بيتاخد بالعين مش بالغلط.
 */
class NativeSkillsTest {

    private fun ok() = NativeSkills.read { _, _ -> true to "تمام" }

    @Test
    fun theAllowedListIsExactlyTheReadTools() {
        assertEquals(
            listOf("time", "battery", "storage", "ram", "nova_status", "remember"),
            NativeSkills.ids()
        )
    }

    @Test
    fun everyAllowedToolIsSafe() {
        for (s in ok()) {
            assertEquals("أداة مش قراءة: " + s.id, Risk.SAFE, s.risk(emptyMap()))
        }
    }

    @Test
    fun aCallReachesItsOwnTool() {
        val seen = ArrayList<NativeTool>()
        val skills = NativeSkills.read { tool, _ -> seen.add(tool); true to "تمام" }
        skills.first { it.id == "battery" }.execute(emptyMap())
        skills.first { it.id == "time" }.execute(emptyMap())
        assertEquals(listOf(NativeTool.BATTERY, NativeTool.TIME), seen)
    }

    @Test
    fun theQueryArgumentReachesTheMemoryTool() {
        var got = ""
        val skills = NativeSkills.read { _, query -> got = query; true to "تمام" }
        skills.first { it.id == "remember" }.execute(mapOf(NativeSkills.QUERY_ARG to "المشروع"))
        assertEquals("المشروع", got)
    }

    @Test
    fun aMissingQueryIsEmptyNotACrash() {
        var got = "مش اتغير"
        val skills = NativeSkills.read { _, query -> got = query; true to "تمام" }
        skills.first { it.id == "remember" }.execute(emptyMap())
        assertTrue(got.isEmpty())
    }

    @Test
    fun aFailedToolSaysSo() {
        val skills = NativeSkills.read { _, _ -> false to "مقدرتش" }
        val pair = skills.first { it.id == "storage" }.execute(emptyMap())
        assertEquals(false, pair.first)
        assertEquals("مقدرتش", pair.second)
    }
}
