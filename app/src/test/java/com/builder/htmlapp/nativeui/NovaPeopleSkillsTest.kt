package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * الناس والمناسبات: الحفظ المقروء من القرص، التعديل بكارت، والمناسبة الجاية.
 *
 * الساعة بتتحدد في كل تست ([at]) عشان «بعد كام يوم» يبقى رقم معروف مش رقم النهاردة.
 */
class NovaPeopleSkillsTest {

    /** مخزن في الذاكرة، زي اللي في NativeStoreSkillsTest. [lie] بيخلي القراءة ترجّع فاضي. */
    private class Mem(var lie: Boolean = false) : NovaStore {
        val rows = LinkedHashMap<Long, StoreRecord>()
        var next = 1L

        override fun insert(table: String, values: Map<String, Any?>): Long {
            val id = next++
            val f = LinkedHashMap<String, String?>()
            f[NovaStoreSchema.ID] = id.toString()
            for ((k, v) in values) f[k] = canon(v)
            rows[id] = StoreRecord(table, id, f)
            return id
        }

        override fun update(table: String, id: Long, changes: Map<String, Any?>): Int {
            val old = rows[id] ?: return 0
            val f = LinkedHashMap(old.fields)
            for ((k, v) in changes) f[k] = canon(v)
            rows[id] = old.copy(fields = f)
            return 1
        }

        override fun read(table: String, id: Long): StoreRecord? = if (lie) null else rows[id]

        override fun readAll(table: String): List<StoreRecord> = rows.values.filter { it.table == table }

        override fun count(table: String): Int = readAll(table).size
    }

    @Before
    fun clearPending() = PendingActions.clear()

    /** منتصف يوم بتوقيت الجهاز — نفس اللي [NativeStoreSkills] بيقراه. */
    private fun at(day: String): Long = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(day)!!.time + 12 * 3_600_000L

    private fun tools(store: NovaStore, now: Long = at("2027-01-02")) =
        NativeStoreSkills.build(true, VerifiedWrite(store), store) { now }

    private fun run(store: NovaStore, id: String, args: Map<String, String> = emptyMap(), now: Long = at("2027-01-02")): Pair<Boolean, String> {
        val t = tools(store, now).firstOrNull { it.id == id } ?: error("مفيش أداة اسمها " + id)
        return t.execute(args)
    }

    // ---------- الناس ----------

    @Test
    fun aPersonIsSavedAndTheReplyComesFromTheRowOnDisk() {
        val store = Mem()
        val (ok, text) = run(store, "remember_person", mapOf("name" to "أحمد", "relation" to "أخويا"))
        assertTrue(text, ok)
        assertTrue(text.contains("أحمد"))
        assertTrue("القرابة لازم تبان في الرد: " + text, text.contains("أخويا"))
        assertEquals(1, store.count("people"))
        assertEquals("أخويا", store.readAll("people").first().text("relation"))
    }

    @Test
    fun rememberingTheSamePersonWithNothingNewWritesNothingAndAsksNothing() {
        val store = Mem()
        run(store, "remember_person", mapOf("name" to "أحمد", "relation" to "أخويا"))
        val (ok, text) = run(store, "remember_person", mapOf("name" to "أحمد", "relation" to "أخويا"))
        assertTrue(text, ok)
        assertTrue("لازم يقول إنه متسجل: " + text, text.contains("متسجل بالفعل"))
        assertEquals(1, store.count("people"))
        assertEquals("طلب موافقة على حاجة مش هتتغير", 0, PendingActions.pending(at("2027-01-02")).size)
    }

    @Test
    fun theSameNameInAnotherHamzaSpellingIsTheSamePerson() {
        val store = Mem()
        run(store, "remember_person", mapOf("name" to "أحمد"))
        val (ok, text) = run(store, "remember_person", mapOf("name" to "احمد", "relation" to "صاحبي"))
        assertEquals(1, store.count("people"))
        assertTrue("كان لازم يتعرف عليه كتعديل: " + text, !ok)
        assertTrue(text.contains("مستني موافقتك"))
    }

    @Test
    fun changingARememberedPersonAsksForACardFirstAndOnlyApprovalWritesIt() {
        val store = Mem()
        run(store, "remember_person", mapOf("name" to "أحمد", "relation" to "أخويا"))
        val (asked, prompt) = run(store, "remember_person", mapOf("name" to "أحمد", "relation" to "زميلي"))
        assertTrue(!asked)
        assertTrue(prompt.contains("مستني موافقتك"))
        assertEquals("القرابة اتغيرت قبل الموافقة", "أخويا", store.readAll("people").first().text("relation"))

        val card = PendingActions.pending(at("2027-01-02")).first()
        val (ok, text) = PendingActions.approve(card.id, at("2027-01-02"))!!
        assertTrue(text, ok)
        assertEquals("زميلي", store.readAll("people").first().text("relation"))
        assertTrue("الرد لازم يبني على الصف المقروء: " + text, text.contains("زميلي"))
    }

    @Test
    fun aPersonWhoIsNotReadBackIsNeverCalledSaved() {
        val store = Mem(lie = true)
        val (ok, text) = run(store, "remember_person", mapOf("name" to "أحمد"))
        assertTrue("قال اتحفظ والقراءة مش راجعة", !ok)
        assertTrue(text, !text.contains("اتحفظ"))
    }

    @Test
    fun recallFindsAPersonByARelationWord() {
        val store = Mem()
        run(store, "remember_person", mapOf("name" to "منى", "relation" to "الدكتورة"))
        run(store, "remember_person", mapOf("name" to "أحمد", "relation" to "أخويا"))
        val (ok, text) = run(store, "recall_person", mapOf("query" to "اخويا"))
        assertTrue(ok)
        assertTrue(text, text.contains("أحمد"))
        assertTrue("رجع حد مش مطلوب: " + text, !text.contains("منى"))
    }

    @Test
    fun recallWithAnUnknownWordSaysThereIsNobodyInsteadOfGuessing() {
        val store = Mem()
        run(store, "remember_person", mapOf("name" to "أحمد"))
        val (ok, text) = run(store, "recall_person", mapOf("query" to "كيميا"))
        assertTrue(ok)
        assertTrue(text, text.contains("مفيش"))
        assertTrue(text, !text.contains("أحمد"))
    }

    @Test
    fun recallWithoutAQueryListsEverybodyWithTheirOccasions() {
        val store = Mem()
        run(store, "remember_person", mapOf("name" to "أحمد"))
        run(store, "remember_occasion", mapOf("person" to "أحمد", "kind" to "عيد ميلاد", "day" to "11-08"))
        val (ok, text) = run(store, "recall_person")
        assertTrue(ok)
        assertTrue(text, text.contains("أحمد"))
        assertTrue(text, text.contains("عيد ميلاد 11-08"))
    }

    @Test
    fun recallOnAnEmptyStoreSaysSo() {
        val (ok, text) = run(Mem(), "recall_person")
        assertTrue(ok)
        assertTrue(text, text.contains("مفيش حد محفوظ"))
    }

    // ---------- المناسبات ----------

    @Test
    fun anOccasionForAPersonWhoIsNotSavedIsRefused() {
        val store = Mem()
        val (ok, text) = run(store, "remember_occasion", mapOf("person" to "أحمد", "kind" to "عيد ميلاد", "day" to "11-08"))
        assertTrue(!ok)
        assertTrue(text, text.contains("احفظه الأول"))
        assertEquals(0, store.count("occasions"))
    }

    @Test
    fun aDateThatIsNotADateIsRefusedAndNothingIsStored() {
        val store = Mem()
        run(store, "remember_person", mapOf("name" to "أحمد"))
        for (bad in listOf("2027-13-01", "2027-02-30", "31-12", "مش تاريخ", "2027/01/01")) {
            val (ok, text) = run(store, "remember_occasion", mapOf("person" to "أحمد", "kind" to "عيد ميلاد", "day" to bad))
            assertTrue("تاريخ غلط اتقبل: " + bad, !ok)
            assertTrue(text, text.contains("مش تاريخ"))
        }
        assertEquals(0, store.count("occasions"))
    }

    @Test
    fun february29IsAcceptedAsAYearlyOccasion() {
        val store = Mem()
        run(store, "remember_person", mapOf("name" to "سلمى"))
        val (ok, text) = run(store, "remember_occasion", mapOf("person" to "سلمى", "kind" to "عيد ميلاد", "day" to "02-29"))
        assertTrue(text, ok)
        assertEquals(1, store.count("occasions"))
    }

    @Test
    fun theSameOccasionIsNotStoredTwice() {
        val store = Mem()
        run(store, "remember_person", mapOf("name" to "أحمد"))
        run(store, "remember_occasion", mapOf("person" to "أحمد", "kind" to "عيد ميلاد", "day" to "11-08"))
        val (ok, text) = run(store, "remember_occasion", mapOf("person" to "أحمد", "kind" to "عيد ميلاد", "day" to "11-08"))
        assertTrue(text, ok)
        assertTrue(text, text.contains("متسجلة بالفعل"))
        assertEquals(1, store.count("occasions"))
    }

    // ---------- المناسبات الجاية ----------

    private fun withBirthday(day: String): Mem {
        val store = Mem()
        run(store, "remember_person", mapOf("name" to "أحمد", "relation" to "أخويا"))
        run(store, "remember_occasion", mapOf("person" to "أحمد", "kind" to "عيد ميلاد", "day" to day))
        return store
    }

    @Test
    fun aBirthdayNextWeekShowsUpWithItsDayCount() {
        val store = withBirthday("1995-11-08")
        val (ok, text) = run(store, "upcoming_occasions", mapOf("days" to "30"), at("2027-11-01"))
        assertTrue(ok)
        assertTrue(text, text.contains("بعد 7 يوم"))
        assertTrue(text, text.contains("عيد ميلاد"))
        assertTrue(text, text.contains("أحمد"))
    }

    @Test
    fun aBirthdayOnTheDayItselfSaysToday() {
        val store = withBirthday("11-08")
        val (ok, text) = run(store, "upcoming_occasions", mapOf("days" to "7"), at("2027-11-08"))
        assertTrue(ok)
        assertTrue(text, text.contains("النهارده"))
        assertTrue(text, text.contains("2027-11-08"))
    }

    @Test
    fun aBirthdayThatJustPassedIsNotListedAndComesBackNextYear() {
        val store = withBirthday("1995-11-08")
        val (ok, text) = run(store, "upcoming_occasions", mapOf("days" to "30"), at("2027-11-10"))
        assertTrue(ok)
        assertTrue(text, text.contains("مفيش مناسبات"))

        val (nextOk, nextText) = run(store, "upcoming_occasions", mapOf("days" to "400"), at("2027-11-10"))
        assertTrue(nextOk)
        assertTrue(nextText, nextText.contains("2028-11-08"))
    }

    @Test
    fun aOneOffEventLaterThisYearIsListedOnce() {
        val store = Mem()
        run(store, "remember_person", mapOf("name" to "منى"))
        run(store, "remember_occasion", mapOf("person" to "منى", "kind" to "جواز", "day" to "2027-01-05"))
        val (ok, text) = run(store, "upcoming_occasions", mapOf("days" to "30"), at("2027-01-02"))
        assertTrue(ok)
        assertTrue(text, text.contains("بعد 3 يوم"))
        assertTrue(text, text.contains("جواز"))
    }

    @Test
    fun aOneOffEventThatAlreadyPassedThisYearIsNotListed() {
        val store = Mem()
        run(store, "remember_person", mapOf("name" to "منى"))
        run(store, "remember_occasion", mapOf("person" to "منى", "kind" to "جواز", "day" to "2027-01-01"))
        val (ok, text) = run(store, "upcoming_occasions", mapOf("days" to "30"), at("2027-01-02"))
        assertTrue(ok)
        assertTrue(text, text.contains("مفيش مناسبات"))
    }

    @Test
    fun february29InANonLeapYearFallsOnMarch1() {
        val store = withBirthday("02-29")
        val (ok, text) = run(store, "upcoming_occasions", mapOf("days" to "70"), at("2027-01-02"))
        assertTrue(ok)
        assertTrue("٢٩ فبراير ٢٠٢٧ مش موجودة — لازم تتحسب ١ مارس: " + text, text.contains("2027-03-01"))
    }

    @Test
    fun upcomingOccasionsOnAnEmptyStoreSaysSo() {
        val (ok, text) = run(Mem(), "upcoming_occasions")
        assertTrue(ok)
        assertTrue(text, text.contains("مفيش مناسبات"))
    }

    @Test
    fun aBadDaysArgumentFallsBackToThirtyDaysInsteadOfCrashing() {
        val store = withBirthday("11-08")
        val (ok, text) = run(store, "upcoming_occasions", mapOf("days" to "مش رقم"), at("2027-11-01"))
        assertTrue(text, ok)
        assertTrue(text, text.contains("بعد 7 يوم"))
    }

    @Test
    fun everyPeopleToolIsSafeAndNeedsNoApproval() {
        val store = Mem()
        val ids = listOf("remember_person", "recall_person", "remember_occasion", "upcoming_occasions")
        val all = tools(store).map { it.id }
        for (id in ids) assertTrue("أداة مش مسجلة: " + id, all.contains(id))
        for (t in tools(store).filter { ids.contains(it.id) }) {
            assertEquals("أداة ناس مش SAFE: " + t.id, Risk.SAFE, t.risk(emptyMap()))
        }
    }
}
