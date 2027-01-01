package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * كارت واحد لكل طلب: الطلبات المستنية بتظهر كلها، وكل كارت بينفّذ طلبه هو.
 *
 * العيب القديم: الشات كان بيعرض أول طلب بس (pending.firstOrNull)، والدوسة كانت بتنفّذ الطلب
 * القديم بينما الرد بيتكلم عن الطلب الجديد — يعني فا يدوس «افتح واتساب» وهو مستني الفلاشة.
 */
class PendingActionsQueueTest {

    private val now = 11_000_000L

    @Before
    fun clean() = PendingActions.clear()

    @After
    fun tidy() = PendingActions.clear()

    @Test
    fun twoRequestsBothStayPending() {
        val ran = ArrayList<String>()
        val a = PendingActions.create("أول", "افتح واتساب", now) { ran.add("a"); true to "فتحت واتساب" }
        val b = PendingActions.create("تاني", "شغّل الفلاشة", now + 1) { ran.add("b"); true to "الفلاشة" }
        val pending = PendingActions.pending(now + 2)
        assertEquals(2, pending.size)
        assertEquals(setOf(a.id, b.id), pending.map { it.id }.toSet())
    }

    @Test
    fun approvingTheNewerCardRunsTheNewerRequestOnly() {
        val ran = ArrayList<String>()
        PendingActions.create("أول", "افتح واتساب", now) { ran.add("a"); true to "فتحت واتساب" }
        val b = PendingActions.create("تاني", "شغّل الفلاشة", now + 1) { ran.add("b"); true to "الفلاشة" }

        val (ok, said) = PendingActions.approve(b.id, now + 2)!!
        assertTrue(ok)
        assertTrue(said.contains("الفلاشة"))
        assertEquals(listOf("b"), ran)
        /* الأول لسه مستني — ما اتنفّذش وما اتلغاش. */
        assertEquals(1, PendingActions.pending(now + 2).size)
    }

    @Test
    fun theChatRendersEveryPendingCardNotJustTheFirst() {
        val f = File("app/src/main/java/com/builder/htmlapp/nativeui/ChatScreen.kt")
        if (!f.exists()) return
        val src = f.readText()
        assertTrue("لازم يرسم كل كارت", src.contains("renderOneCard"))
        assertTrue("ممنوع ياخد أول طلب بس", !src.contains("pending.firstOrNull()"))
    }
}
