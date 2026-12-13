package com.fathyoman.appfactory

import com.builder.htmlapp.engine.Action
import com.builder.htmlapp.engine.ToolFinder
import com.builder.htmlapp.localbrain.LocalTools
import org.junit.Assert.*
import org.junit.Test

class LocalToolsTest {
    @Test fun theLocalCatalogIsTheAllowedSetPlusTime() {
        val skills = LocalTools.skills({ true }, { "12:00" })
        assertEquals(5, skills.size)
        assertEquals(listOf("open_app", "home", "back", "scroll", "time"), skills.map { it.id })
    }

    @Test fun anOpenAppCallGoesToTheExecutor() {
        val ran = ArrayList<Action>()
        val skills = LocalTools.skills({ ran.add(it); true })
        val open = skills.first { it.id == "open_app" }
        val (ok, out) = open.execute(mapOf("arg" to "com.google.android.youtube"))
        assertTrue(ok); assertEquals("تم", out)
        assertEquals("open_app", ran[0].type); assertEquals("com.google.android.youtube", ran[0].text)
    }

    @Test fun aForbiddenArgumentNeverReachesTheExecutor() {
        var ran = 0
        val skills = LocalTools.skills({ ran++; true })
        val open = skills.first { it.id == "open_app" }
        assertFalse(open.execute(mapOf("arg" to "calc; rm -rf /")).first)
        assertFalse(open.execute(mapOf("arg" to "pay the bill")).first)
        assertFalse("empty arg", open.execute(emptyMap()).first)
        assertEquals(0, ran)
    }

    @Test fun discoveryFindsOpenAppInEgyptianArabic() {
        val skills = LocalTools.skills({ true })
        for (q in listOf("افتح يوتيوب", "شغل تطبيق الكاميرا", "open whatsapp")) {
            val hits = ToolFinder.rank(skills, q)
            assertEquals("$q -> ${hits.map { it.id }}", "open_app", hits.firstOrNull()?.id)
        }
        assertTrue(ToolFinder.rank(skills, "الوقت كام").first().id == "time")
        assertTrue("never more than five", ToolFinder.rank(skills, "افتح تطبيق وارجع واعمل تمرير الوقت").size <= 5)
        assertTrue("junk finds nothing", ToolFinder.rank(skills, "زززز").isEmpty())
    }
}
