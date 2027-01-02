package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «نزّل حزمة» لازم يعدّي على كارت موافقة، ومابقولش «نزلت» وهو لسه مستني.
 * والاختيار بالاسم: واحد واضح، ولا أكتر من واحد، ولا مفيش.
 */
class PackPickTest {

    private fun norm(s: String): String = NativeIntent.norm(s)

    private val known = listOf(
        PackPick.Item("awrad", "أوراد", ready = true),
        PackPick.Item("seasons", "أوراد المواسم", ready = true),
        PackPick.Item("theme-dark", "ثيم ليلي", ready = false)
    )

    @Test
    fun oneClearMatchAsksForACardAndSaysItIsWaiting() {
        val r = PackPick.resolve("أوراد المواسم", known, ::norm)
        assertTrue(r is PackPick.Result.One)
        assertNull("الحالة دي بتاخد كارت مش رد", PackPick.message(r))
        val item = (r as PackPick.Result.One).item
        assertEquals("seasons", item.id)
        val waiting = PackPick.waiting(item)
        assertTrue("لازم يقول إنه مستني", waiting.contains("مستني موافقتك"))
        assertTrue("ومابيدّعيش إنها نزلت", !waiting.contains("نزلت"))
        assertTrue(PackPick.cardBody(item).contains("أوراد المواسم"))
    }

    @Test
    fun twoMatchesDoNotPickOneForHim() {
        val r = PackPick.resolve("أوراد", known, ::norm)
        assertTrue(r is PackPick.Result.Many)
        val msg = PackPick.message(r)!!
        assertTrue(msg, msg.contains("أوراد") && msg.contains("أوراد المواسم"))
    }

    @Test
    fun unknownBlankAndEmptyRegistryEachSaySomethingDifferent() {
        assertTrue(PackPick.resolve("حزمة مش موجودة", known, ::norm) is PackPick.Result.Unknown)
        assertTrue(PackPick.resolve("   ", known, ::norm) is PackPick.Result.Blank)
        assertTrue(PackPick.resolve("أي حاجة", emptyList(), ::norm) is PackPick.Result.Empty)
        assertTrue(PackPick.message(PackPick.Result.Empty)!!.contains("مفيش حزم"))
    }

    /** حزمة لسه مش منشورة: مفيش كارت ومفيش تنزيل — الكلام بيقول السبب. */
    @Test
    fun anUnpublishedPackIsNotDownloaded() {
        val only = listOf(PackPick.Item("x", "حزمة مسودة", ready = false))
        val r = PackPick.resolve("حزمة مسودة", only, ::norm)
        assertTrue(r is PackPick.Result.NotReady)
        val msg = PackPick.message(r)!!
        assertTrue(msg, msg.contains("مش منشورة"))
    }
}
