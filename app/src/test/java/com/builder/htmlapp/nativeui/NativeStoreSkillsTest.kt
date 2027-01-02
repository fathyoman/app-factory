package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * أدوات المخزن: الباب (المفتاح) والرد (من القرص) والكتابة (اللي بيتحفظ فعلًا).
 */
class NativeStoreSkillsTest {

    /** مخزن في الذاكرة. [lie] بيخلي القراءة بعد الكتابة ترجّع فاضي — عشان نتأكد إن الأداة بتفشل. */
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

    @org.junit.Before
    fun clearPending() = PendingActions.clear()

    private fun tools(store: NovaStore, enabled: Boolean = true) =
        NativeStoreSkills.build(enabled, VerifiedWrite(store), store) { 1000L }

    private fun run(store: NovaStore, id: String, args: Map<String, String> = emptyMap()): Pair<Boolean, String> {
        val t = tools(store).firstOrNull { it.id == id } ?: error("مفيش أداة اسمها " + id)
        return t.execute(args)
    }

    @Test
    fun theFlagOffMeansNoToolsAtAll() {
        val store = Mem()
        assertEquals(emptyList<String>(), NativeStoreSkills.ids(false, VerifiedWrite(store), store))
    }

    @Test
    fun theFlagOnRegistersExactlyTheseThirtyThreeTools() {
        val store = Mem()
        assertEquals(
            listOf(
                "save_note", "list_notes", "add_task", "list_tasks", "complete_task", "add_routine", "list_routines",
                "kb_add", "kb_search", "decision_add", "decision_search",
                "project_new", "project_task", "project_status", "project_log",
                "card_add", "card_next", "health_log", "asset_add", "asset_list", "lab_log",
                "time_log", "time_report", "tasbeeh", "wird_log", "hifz_log", "muhasaba",
                "save_skill", "list_skills",
                "remember_person", "recall_person", "remember_occasion", "upcoming_occasions"
            ),
            NativeStoreSkills.ids(true, VerifiedWrite(store), store)
        )
    }

    @Test
    fun everyStoreToolIsSafeAndNeedsNoApproval() {
        for (t in tools(Mem())) assertEquals("أداة مخزن مش SAFE: " + t.id, Risk.SAFE, t.risk(emptyMap()))
    }

    @Test
    fun savingANoteWritesItAndTheReplyComesFromTheRowOnDisk() {
        val store = Mem()
        val (ok, text) = run(store, "save_note", mapOf("text" to "اشتري لبن"))
        assertTrue(ok)
        assertEquals("اتحفظت ملاحظة رقم 1: اشتري لبن", text)
        assertEquals("اشتري لبن", store.readAll("notes").first().text("text"))
    }

    @Test
    fun aStoreThatDoesNotReadBackMakesTheToolFailNotSaySaved() {
        val store = Mem(lie = true)
        val (ok, text) = run(store, "save_note", mapOf("text" to "حاجة"))
        assertTrue("الأداة قالت نجحت وهي مش حافظة", !ok)
        assertTrue("رسالة نجاح في حالة فشل: " + text, !text.contains("اتحفظت"))
        assertTrue(text.contains("ما اتأكدتش") || text.contains("مفيش صف"))
    }

    @Test
    fun anEmptyNoteIsRefusedBeforeAnyWrite() {
        val store = Mem()
        val (ok, text) = run(store, "save_note", mapOf("text" to "   "))
        assertTrue(!ok)
        /* البوابة بترفض الوسيط الفاضي قبل ما توصل للتخزين، والرسالة بتسمّي الوسيط. */
        assertTrue(text.contains("text"))
        assertEquals(0, store.count("notes"))
    }

    @Test
    fun aTaskIsStoredWithItsPriorityAndStartsOpen() {
        val store = Mem()
        val (ok, text) = run(store, "add_task", mapOf("title" to "ادفع الكهربا", "priority" to "1"))
        assertTrue(ok)
        assertEquals("اتضافت مهمة رقم 1: ادفع الكهربا", text)
        val t = store.readAll("tasks").first()
        assertEquals("1", t.fields["priority"])
        assertEquals("0", t.fields["done"])
    }

    @Test
    fun aPriorityOutsideTheRangeIsClampedNotStored() {
        val store = Mem()
        run(store, "add_task", mapOf("title" to "مهمة", "priority" to "9"))
        assertEquals("3", store.readAll("tasks").first().fields["priority"])
    }

    @Test
    fun listingTasksShowsOpenOnesOnly() {
        val store = Mem()
        run(store, "add_task", mapOf("title" to "أولى"))
        run(store, "add_task", mapOf("title" to "تانية"))
        run(store, "complete_task", mapOf("index" to "1"))
        PendingActions.approve(PendingActions.pending(1000L).first().id, 1000L)
        val (ok, text) = run(store, "list_tasks")
        assertTrue(ok)
        assertTrue(text.contains("تانية"))
        assertTrue(!text.contains("أولى"))
    }

    @Test
    fun completingATaskAsksForACardFirstAndOnlyThenClosesIt() {
        val store = Mem()
        run(store, "add_task", mapOf("title" to "اقرأ صفحة"))
        val (asked, prompt) = run(store, "complete_task", mapOf("index" to "1"))
        assertTrue(!asked)
        assertTrue(prompt.contains("مستني موافقتك"))
        assertEquals("المهمة اتقفلت قبل الموافقة", "0", store.read("tasks", 1L)!!.fields["done"])
        val card = PendingActions.pending(1000L).first()
        val (ok, text) = PendingActions.approve(card.id, 1000L)!!
        assertTrue(ok)
        assertEquals("اتقفلت مهمة رقم 1: اقرأ صفحة", text)
        assertEquals("1", store.read("tasks", 1L)!!.fields["done"])
    }

    @Test
    fun completingANonExistentTaskIsAFailure() {
        val store = Mem()
        val (ok, text) = run(store, "complete_task", mapOf("index" to "4"))
        assertTrue(!ok)
        assertTrue(text.contains("رقم غير صحيح"))
    }

    @Test
    fun aRoutineWithABadTimeIsRefusedAndNothingIsStored() {
        val store = Mem()
        val (ok, text) = run(store, "add_routine", mapOf("time" to "25", "prompt" to "اقرا"))
        assertTrue(!ok)
        assertTrue(text.contains("HH:MM"))
        assertEquals(0, store.count("routines"))
    }

    @Test
    fun aRoutineWithAGoodTimeIsStoredAndListed() {
        val store = Mem()
        assertTrue(run(store, "add_routine", mapOf("time" to "07:30", "prompt" to "اذكار الصباح")).first)
        val (ok, text) = run(store, "list_routines")
        assertTrue(ok)
        assertTrue(text.contains("07:30"))
        assertTrue(text.contains("اذكار الصباح"))
    }

    @Test
    fun listingNotesGivesNewestFirstAndRespectsTheLimit() {
        val store = Mem()
        for (i in 1..3) run(store, "save_note", mapOf("text" to ("ملاحظة " + i)))
        val (ok, text) = run(store, "list_notes", mapOf("limit" to "2"))
        assertTrue(ok)
        assertEquals("1. ملاحظة 3\n2. ملاحظة 2", text)
    }

    @Test
    fun aMissingRequiredArgumentIsRefusedWithItsName() {
        val store = Mem()
        val (ok, text) = run(store, "add_task", emptyMap())
        assertTrue(!ok)
        assertTrue(text.contains("title"))
    }

    @Test
    fun knowledgeIsSavedAndFoundByAWordInIt() {
        val store = Mem()
        val (ok, text) = run(store, "kb_add", mapOf("title" to "ورد الصبح", "text" to "أذكار الصباح بعد الفجر", "tags" to "دين"))
        assertTrue(ok)
        assertEquals("اتحفظت في المكتبة رقم 1: ورد الصبح", text)
        val (found, hit) = run(store, "kb_search", mapOf("query" to "الصباح"))
        assertTrue(found)
        assertTrue(hit.contains("ورد الصبح"))
    }

    @Test
    fun aSearchWithNoMatchSaysThereIsNothingInsteadOfGuessing() {
        val store = Mem()
        run(store, "kb_add", mapOf("title" to "ورد الصبح", "text" to "أذكار"))
        val (ok, text) = run(store, "kb_search", mapOf("query" to "كيميا"))
        assertTrue(ok)
        assertTrue(text.contains("مفيش"))
        assertTrue(!text.contains("ورد الصبح"))
    }

    @Test
    fun searchIgnoresHamzaAndDiacritics() {
        val store = Mem()
        run(store, "kb_add", mapOf("title" to "إجازة", "text" to "طلب الإجازة من المدير"))
        val (ok, hit) = run(store, "kb_search", mapOf("query" to "اجازه"))
        assertTrue("البحث لازم يتوحّد قبل المقارنة", ok && hit.contains("إجازة"))
    }

    @Test
    fun aDecisionIsSavedWithItsReasonAndFoundLater() {
        val store = Mem()
        assertTrue(run(store, "decision_add", mapOf("decision" to "نوفا كلها كوتلن", "reason" to "لغة واحدة")).first)
        val (ok, hit) = run(store, "decision_search", mapOf("query" to "كوتلن"))
        assertTrue(ok)
        assertTrue(hit.contains("نوفا كلها كوتلن"))
        assertTrue(hit.contains("لغة واحدة"))
    }

    @Test
    fun aProjectCannotBeCreatedTwiceWithTheSameName() {
        val store = Mem()
        assertTrue(run(store, "project_new", mapOf("name" to "نوفا")).first)
        val (ok, text) = run(store, "project_new", mapOf("name" to "نوفا"))
        assertTrue(!ok)
        assertTrue(text.contains("بالفعل"))
        assertEquals(1, store.count("projects"))
    }

    @Test
    fun aProjectTaskIsAddedAndTheStatusCountsIt() {
        val store = Mem()
        run(store, "project_new", mapOf("name" to "نوفا", "goal" to "كوتلن"))
        assertTrue(run(store, "project_task", mapOf("name" to "نوفا", "task" to "اكتب المخزن")).first)
        run(store, "project_task", mapOf("name" to "نوفا", "task" to "اكتب الأدوات"))
        val (ok, text) = run(store, "project_status", mapOf("name" to "نوفا"))
        assertTrue(ok)
        assertTrue(text.contains("0/2 (0%)"))
    }

    @Test
    fun closingAProjectTaskMovesThePercent() {
        val store = Mem()
        run(store, "project_new", mapOf("name" to "نوفا"))
        run(store, "project_task", mapOf("name" to "نوفا", "task" to "اولى"))
        run(store, "project_task", mapOf("name" to "نوفا", "task" to "تانية"))
        val (asked, prompt) = run(store, "project_task", mapOf("name" to "نوفا", "done_index" to "1"))
        assertTrue(!asked)
        assertTrue(prompt.contains("مستني موافقتك"))
        assertTrue(PendingActions.approve(PendingActions.pending(1000L).first().id, 1000L)!!.first)
        val (_, status) = run(store, "project_status", mapOf("name" to "نوفا"))
        assertTrue(status.contains("1/2 (50%)"))
        assertTrue(status.contains("✓ اولى"))
    }

    @Test
    fun aProjectToolWithAnUnknownNameFailsAndSaysSo() {
        val store = Mem()
        val (ok, text) = run(store, "project_task", mapOf("name" to "مش موجود", "task" to "حاجة"))
        assertTrue(!ok)
        assertTrue(text.contains("مفيش مشروع"))
        assertEquals(0, store.count("project_tasks"))
    }

    @Test
    fun aProjectLogLineShowsUpInTheStatus() {
        val store = Mem()
        run(store, "project_new", mapOf("name" to "نوفا"))
        val (ok, text) = run(store, "project_log", mapOf("name" to "نوفا", "entry" to "خلصت المخزن"))
        assertTrue(ok)
        assertTrue(text.contains("خلصت المخزن"))
        val (_, status) = run(store, "project_status", mapOf("name" to "نوفا"))
        assertTrue(status.contains("خلصت المخزن"))
    }

    @Test
    fun statusWithoutANameListsEveryProject() {
        val store = Mem()
        run(store, "project_new", mapOf("name" to "نوفا"))
        run(store, "project_new", mapOf("name" to "سلمى"))
        val (ok, text) = run(store, "project_status", emptyMap())
        assertTrue(ok)
        assertTrue(text.contains("نوفا"))
        assertTrue(text.contains("سلمى"))
    }

    @Test
    fun aLongKnowledgeBodyIsCutInTheSearchResult() {
        val store = Mem()
        val long = "كلمة ".repeat(80)
        run(store, "kb_add", mapOf("title" to "طويلة", "text" to long))
        val (_, hit) = run(store, "kb_search", mapOf("query" to "طويلة"))
        assertTrue(hit.length < 400)
    }

    @Test
    fun aProjectTaskWithNeitherTaskNorIndexIsRefused() {
        val store = Mem()
        run(store, "project_new", mapOf("name" to "نوفا"))
        val (ok, text) = run(store, "project_task", mapOf("name" to "نوفا"))
        assertTrue(!ok)
        assertTrue(text.contains("محتاج"))
    }

    // ---------- كروت ----------

    @Test
    fun aCardIsSavedAndComesBackAsDue() {
        val store = Mem()
        val (ok, text) = run(store, "card_add", mapOf("front" to "عاصمة مصر", "back" to "القاهرة"))
        assertTrue(ok)
        assertEquals("اتضافت بطاقة رقم 1: عاصمة مصر", text)
        val (dueOk, dueText) = run(store, "card_next")
        assertTrue(dueOk)
        assertTrue(dueText.contains("عاصمة مصر"))
        assertTrue(dueText.contains("القاهرة"))
    }

    @Test
    fun aGradedCardIsPushedToTheFutureAndStopsBeingDue() {
        val store = Mem()
        run(store, "card_add", mapOf("front" to "سؤال", "back" to "جواب"))
        val (ok, _) = run(store, "card_next", mapOf("prev_id" to "1", "grade" to "3"))
        assertTrue(ok)
        val card = store.read("cards", 1L)!!
        assertTrue("التباعد لازم يزيد", card.number("iv") >= 1L)
        assertTrue("الاستحقاق لازم يبقى في المستقبل", card.number("due_ts") > 1000L)
        val (_, none) = run(store, "card_next")
        assertTrue(none.contains("مفيش بطاقات مستحقة"))
    }

    @Test
    fun forgettingACardBringsItBackInTenMinutes() {
        val store = Mem()
        run(store, "card_add", mapOf("front" to "سؤال", "back" to "جواب"))
        run(store, "card_next", mapOf("prev_id" to "1", "grade" to "0"))
        val card = store.read("cards", 1L)!!
        assertEquals(1000L + 10 * 60_000L, card.number("due_ts"))
    }

    // ---------- صحة ----------

    @Test
    fun aHealthEntryIsSavedAndListedWithTheDisclaimer() {
        val store = Mem()
        val (ok, text) = run(store, "health_log", mapOf("entry" to "نمت ٧ ساعات", "kind" to "نوم"))
        assertTrue(ok)
        assertTrue(text.contains("مش تشخيص"))
        val (_, list) = run(store, "health_log")
        assertTrue(list.contains("نمت ٧ ساعات"))
        assertTrue(list.contains("[نوم]"))
    }

    // ---------- أصول ----------

    @Test
    fun anAssetWarnsWhenTheWarrantyIsAlmostOver() {
        val store = Mem()
        /* الساعة في التست ثابتة على 1970-01-01، فالضمان بيتحسب من التاريخ ده. */
        run(store, "asset_add", mapOf("name" to "لابتوب", "warranty_end" to "1970-01-20"))
        val (ok, text) = run(store, "asset_list")
        assertTrue(ok)
        assertTrue(text.contains("لابتوب"))
        assertTrue("الضمان القريب لازم يبان", text.contains("بيخلص بعد"))
    }

    @Test
    fun anAssetWithABadDateStillListsWithoutCrashing() {
        val store = Mem()
        run(store, "asset_add", mapOf("name" to "تلفزيون", "warranty_end" to "مش تاريخ"))
        val (ok, text) = run(store, "asset_list")
        assertTrue(ok)
        assertTrue(text.contains("تلفزيون"))
    }

    // ---------- لاب ----------

    @Test
    fun aLabMeasurementIsSavedAndTheMeanIsComputed() {
        val store = Mem()
        run(store, "lab_log", mapOf("experiment" to "درجة الغليان", "value" to "100", "unit" to "C"))
        run(store, "lab_log", mapOf("experiment" to "درجة الغليان", "value" to "102", "unit" to "C"))
        val (ok, text) = run(store, "lab_log", mapOf("experiment" to "درجة الغليان"))
        assertTrue(ok)
        assertTrue(text.contains("2 مدخل"))
        assertTrue(text.contains("101.00"))
    }

    // ---------- وقت ----------

    @Test
    fun loggedTimeIsSummedPerActivity() {
        val store = Mem()
        run(store, "time_log", mapOf("activity" to "قراية", "minutes" to "30"))
        run(store, "time_log", mapOf("activity" to "قراية", "minutes" to "15"))
        run(store, "time_log", mapOf("activity" to "رياضة", "minutes" to "20"))
        val (ok, text) = run(store, "time_report")
        assertTrue(ok)
        assertTrue(text.contains("65 دقيقة"))
        assertTrue(text.contains("قراية: 45"))
    }

    @Test
    fun zeroMinutesIsRefused() {
        val store = Mem()
        val (ok, _) = run(store, "time_log", mapOf("activity" to "قراية", "minutes" to "0"))
        assertTrue(!ok)
        assertEquals(0, store.count("time_log"))
    }

    // ---------- تسبيح ----------

    @Test
    fun theCounterAddsAndResetsAndReadsBackFromDisk() {
        val store = Mem()
        val (_, first) = run(store, "tasbeeh", mapOf("name" to "سبحان الله", "action" to "add", "n" to "33"))
        assertTrue(first.contains("النهارده 33"))
        val (_, second) = run(store, "tasbeeh", mapOf("name" to "سبحان الله", "action" to "add", "n" to "7"))
        assertTrue(second.contains("النهارده 40"))
        val (_, resetPrompt) = run(store, "tasbeeh", mapOf("name" to "سبحان الله", "action" to "reset"))
        assertTrue(resetPrompt.contains("مستني موافقتك"))
        PendingActions.approve(PendingActions.pending(1000L).first().id, 1000L)
        val (_, reset) = run(store, "tasbeeh", mapOf("name" to "سبحان الله"))
        assertTrue(reset.contains("النهارده 0"))
    }

    // ---------- ورد ----------

    @Test
    fun wirdLoggingStartsAStreak() {
        val store = Mem()
        val (_, before) = run(store, "wird_log")
        assertTrue(before.contains("السلسلة: 0"))
        val (ok, after) = run(store, "wird_log", mapOf("item" to "ورد الصبح", "amount" to "صفحة"))
        assertTrue(ok)
        assertTrue(after.contains("السلسلة: 1"))
        assertTrue(after.contains("ورد الصبح (صفحة)"))
    }

    // ---------- حفظ ----------

    @Test
    fun hifzEntriesAreSavedAndListedNewestLast() {
        val store = Mem()
        run(store, "hifz_log", mapOf("entry" to "البقرة ١-٥", "kind" to "حفظ"))
        run(store, "hifz_log", mapOf("entry" to "البقرة ٦-١٠", "kind" to "مراجعة"))
        val (ok, text) = run(store, "hifz_log")
        assertTrue(ok)
        assertTrue(text.contains("البقرة ١-٥"))
        assertTrue(text.contains("[مراجعة]"))
    }

    // ---------- محاسبة ----------

    @Test
    fun aScoreIsClampedAndTheAverageIsShown() {
        val store = Mem()
        run(store, "muhasaba", mapOf("score" to "40", "improve" to "أنام بدري"))
        val (ok, text) = run(store, "muhasaba")
        assertTrue(ok)
        assertTrue("الدرجة لازم تتقفل عند ١٠", text.contains("10"))
        assertTrue(text.contains("أنام بدري"))
    }

    @Test
    fun scoringTwiceInOneDayAsksForACardAndThenUpdatesTheSameDay() {
        val store = Mem()
        run(store, "muhasaba", mapOf("score" to "5"))
        val (asked, prompt) = run(store, "muhasaba", mapOf("score" to "8"))
        assertTrue(!asked)
        assertTrue(prompt.contains("مستني موافقتك"))
        assertTrue(store.readAll("muhasaba").first().text("score") == "5")
        PendingActions.approve(PendingActions.pending(1000L).first().id, 1000L)
        assertEquals(1, store.count("muhasaba"))
        assertTrue(store.readAll("muhasaba").first().text("score") == "8")
    }

    @Test
    fun aSkillIsSavedAsAPendingDraftAndNeverClaimedActive() {
        val store = Mem()
        val (ok, text) = run(store, "save_skill", mapOf("name" to "تلخيص", "text" to "لخص في ٣ سطور", "when_to_use" to "لما أطلب تلخيص"))
        assertTrue(ok)
        assertTrue("الرسالة لازم تقول إنها مسودة", text.contains("مسودة"))
        assertTrue("الرسالة لازم تقول إنها مش شغالة", text.contains("مش شغالة"))
        assertEquals("pending", store.readAll("skills").first().text("status"))
    }

    @Test
    fun aSecondSkillWithTheSameNameIsRefused() {
        val store = Mem()
        run(store, "save_skill", mapOf("name" to "تلخيص", "text" to "أ"))
        val (ok, text) = run(store, "save_skill", mapOf("name" to "تلخيص", "text" to "ب"))
        assertTrue(!ok)
        assertTrue(text.contains("بالفعل"))
        assertEquals(1, store.count("skills"))
    }

    @Test
    fun listingSkillsShowsTheState() {
        val store = Mem()
        run(store, "save_skill", mapOf("name" to "تلخيص", "text" to "أ"))
        val (ok, text) = run(store, "list_skills")
        assertTrue(ok)
        assertTrue(text.contains("تلخيص"))
        assertTrue(text.contains("[pending]"))
    }
}
