package com.builder.htmlapp.localbrain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الوصلات: محسوبة من البيانات، وكل وصلة ليها دليل.
 *
 * اللي بيتأكد هنا: نفس الكيان، والجلسة الواحدة، واليوم الواحد، واللي بييجي بعد، وإن مفيش وصلة
 * لحقيقة نفسها ولا لحقيقة اتعلّمت superseded، وإن الوصلات مابتتكررش. اللي مش هنا: الكتابة في
 * SQLite، ووزن الوصلات في ترتيب الاسترجاع (ده بيتقاس بالاستخدام).
 */
class LinksTest {

    private fun f(kind: String, key: String, value: String, ts: Long) = Facts.of(kind, key, value, 5, ts)!!

    /* يوم افتراضي للتست: كل ٢٤ ساعة تبدأ يوم جديد، عشان الحساب مايعتمدش على توقيت الجهاز. */
    private val dayOf: (Long) -> String = { ts -> "d" + (ts / 86_400_000L) }

    @Test
    fun twoFactsAboutTheSameThingAreLinkedAsOneEntity() {
        val car = f("pref", "العربية الزرقا", "بتتصلح كل سنة", 1_000L)
        val tyres = f("pref", "العربية الكاوتش", "محتاجة تغيير", 90_000_000L)
        val links = Links.forNew(tyres, listOf(car), dayOf)
        assertTrue(links.toString(), links.any { it.type == Links.SAME_ENTITY && it.to == car.id })
        assertTrue("الدليل مكتوب", links.first { it.type == Links.SAME_ENTITY }.evidence.contains("العربية"))
    }

    @Test
    fun twoFactsFromTheSameSittingAreLinkedTogether() {
        val a = f("pref", "القهوة", "من غير سكر", 1_000L)
        val b = f("pref", "الشاي", "ساقع", 1_000L + 5 * 60 * 1000L)
        val links = Links.forNew(b, listOf(a), dayOf)
        assertTrue(links.toString(), links.any { it.type == Links.STATED_TOGETHER })
        assertEquals(0.9, links.first { it.type == Links.STATED_TOGETHER }.weight, 0.001)
    }

    @Test
    fun aFactFromAnotherDayOfTheSameKindFollowsTheOlderOne() {
        val old = f("decision", "السرعة", "0.7", 1_000L)
        val fresh = f("decision", "الصوت", "0.9", 1_000L + 3 * 86_400_000L)
        val links = Links.forNew(fresh, listOf(old), dayOf)
        assertTrue(links.toString(), links.any { it.type == Links.FOLLOWS })
    }

    @Test
    fun sameDayIsTheWeakestLinkAndStillCarriesTheDay() {
        val a = f("pref", "القهوة", "سادة", 1_000L)
        val b = f("note", "الاجتماع", "بكرة", 1_000L + 2 * 60 * 60 * 1000L)
        val links = Links.forNew(b, listOf(a), dayOf)
        val sameDay = links.firstOrNull { it.type == Links.SAME_DAY }
        assertTrue(links.toString(), sameDay != null)
        assertEquals(0.3, sameDay!!.weight, 0.001)
        assertTrue(sameDay.evidence.contains("d0"))
    }

    @Test
    fun noLinkToItselfNoLinkToASupersededFactAndNoDuplicates() {
        val me = f("pref", "القهوة", "من غير سكر", 1_000L)
        val gone = f("pref", "القهوة", "بسكر", 1_000L).copy(status = Facts.SUPERSEDED)
        val other = f("pref", "القهوة", "من غير سكر", 2_000L)
        val links = Links.forNew(me, listOf(me, gone, other), dayOf)
        assertTrue("مفيش وصلة لنفسه", links.none { it.to == me.id })
        assertTrue("مفيش وصلة لحقيقة اتعلّمت superseded", links.none { it.to == gone.id })
        assertEquals("وصلة واحدة لكل نوع لكل حقيقة", links.size, links.distinctBy { it.type + it.to }.size)
    }

    @Test
    fun theStoredRowIsReadableAndCarriesTheWeight() {
        val l = Links.Link("a", "b", Links.SAME_ENTITY, 0.8, "x")
        val row = Links.row(l)
        assertTrue(row, row.contains("\"type\":\"same_entity\""))
        assertTrue(row, row.contains("\"w\":0.80"))
    }
}
