package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * إعدادات نوفا: قايمة مسموحة، وكارت تأكيد قبل أي تغيير، وقراءة راجعة بعده.
 * القاعدة اللي التست بيحرسها: **مفيش تنفيذ قبل ما فا يدوس على الكارت.**
 */
class NativeSettingsSkillsTest {

    private class Mem(var lie: Boolean = false) : NativeSettingsSkills.SettingsStore {
        val values = HashMap<String, Boolean>()
        override fun read(key: String): Boolean? = values[key]
        override fun write(key: String, on: Boolean): Boolean {
            if (lie) return true
            values[key] = on
            return true
        }
    }

    private val now = 1_000_000L

    @Before
    fun clean() = PendingActions.clear()

    @After
    fun tidy() = PendingActions.clear()

    private fun tools(store: NativeSettingsSkills.SettingsStore) = NativeSettingsSkills.build(true, store) { now }

    private fun run(store: NativeSettingsSkills.SettingsStore, id: String, args: Map<String, String>): Pair<Boolean, String> =
        tools(store).first { it.id == id }.execute(args)

    @Test
    fun theToolListIsOffWithoutAStore() {
        assertEquals(0, NativeSettingsSkills.build(true, null) { now }.size)
        assertEquals(0, NativeSettingsSkills.build(false, Mem()) { now }.size)
        assertEquals(listOf("settings_get", "settings_set", "set_setting"), tools(Mem()).map { it.id })
    }

    @Test
    fun readingShowsTheFourAllowedKeys() {
        val store = Mem().apply { values[NativeUiFlag.KEY_STORE] = true }
        val (ok, text) = run(store, "settings_get", emptyMap())
        assertTrue(ok)
        for (k in NativeSettingsSkills.allowed) assertTrue(k, text.contains(k))
        assertTrue(text.contains("store: شغال"))
        assertTrue(text.contains("chat: مقفول"))
    }

    @Test
    fun aKeyOutsideTheAllowListIsRefused() {
        val store = Mem()
        val (ok, text) = run(store, "settings_set", mapOf("key" to "geminiKey", "value" to "on"))
        assertTrue(!ok)
        assertTrue(text.contains("مش من الإعدادات المسموحة"))
        assertTrue(store.values.isEmpty())
    }

    @Test
    fun changingASettingCreatesACardAndChangesNothing() {
        val store = Mem()
        val (ok, text) = run(store, "settings_set", mapOf("key" to NativeUiFlag.KEY_STORE, "value" to "on"))
        /* الكارت معناه «مستني موافقة» — مش نجاح. */
        assertTrue(!ok)
        assertTrue(text.contains("مستني موافقتك"))
        assertTrue("ماينفعش يتغيّر حاجة قبل الكارت", store.values.isEmpty())
        assertEquals(1, PendingActions.pending(now).size)
        assertEquals("تغيير إعداد", PendingActions.pending(now).first().title)
    }

    @Test
    fun approvingTheCardExecutesAndReadsBack() {
        val store = Mem()
        run(store, "settings_set", mapOf("key" to NativeUiFlag.KEY_STORE, "value" to "on"))
        val card = PendingActions.pending(now).first()
        val (ok, text) = PendingActions.approve(card.id, now)!!
        assertTrue(ok)
        assertTrue(text.contains("اتغيّر"))
        assertTrue(text.contains("اتقرا تاني"))
        assertEquals(true, store.values[NativeUiFlag.KEY_STORE])
        assertEquals(0, PendingActions.pending(now).size)
    }

    @Test
    fun cancellingTheCardChangesNothingAndSaysSo() {
        val store = Mem()
        run(store, "settings_set", mapOf("key" to NativeUiFlag.KEY_STORE, "value" to "on"))
        val card = PendingActions.pending(now).first()
        assertEquals(card.id, PendingActions.cancel(card.id, now)!!.id)
        assertTrue(store.values.isEmpty())
        assertNull("ماينفعش يتنفّذ بعد الإلغاء", PendingActions.approve(card.id, now))
    }

    @Test
    fun anIgnoredCardExpiresWithoutExecuting() {
        val store = Mem()
        run(store, "settings_set", mapOf("key" to NativeUiFlag.KEY_STORE, "value" to "on"))
        val card = PendingActions.pending(now).first()
        /* عشر دقايق وشوية: الكارت بيختفي من غير تنفيذ. */
        assertEquals(0, PendingActions.pending(now + PendingActions.TTL_MS + 1).size)
        assertNull(PendingActions.approve(card.id, now + PendingActions.TTL_MS + 1))
        assertTrue(store.values.isEmpty())
    }

    @Test
    fun theSameCardCannotBeApprovedTwice() {
        val store = Mem()
        run(store, "settings_set", mapOf("key" to NativeUiFlag.KEY_STORE, "value" to "on"))
        val card = PendingActions.pending(now).first()
        assertTrue(PendingActions.approve(card.id, now)!!.first)
        assertNull(PendingActions.approve(card.id, now))
    }

    @Test
    fun aStoreThatDoesNotKeepTheValueIsAFailure() {
        val store = Mem(lie = true)
        run(store, "settings_set", mapOf("key" to NativeUiFlag.KEY_STORE, "value" to "on"))
        val (ok, text) = PendingActions.approve(PendingActions.pending(now).first().id, now)!!
        assertTrue(!ok)
        assertTrue(text.contains("مختلفة عن المطلوب"))
    }

    @Test
    fun settingTheSameValueSaysThereIsNothingToChangeAndShowsNoCard() {
        val store = Mem().apply { values[NativeUiFlag.KEY_STORE] = true }
        val (ok, text) = run(store, "settings_set", mapOf("key" to NativeUiFlag.KEY_STORE, "value" to "on"))
        assertTrue(ok)
        assertTrue(text.contains("أصلاً"))
        assertEquals(0, PendingActions.pending(now).size)
    }

    @Test
    fun aBadValueIsRefused() {
        val store = Mem()
        val (ok, text) = run(store, "settings_set", mapOf("key" to NativeUiFlag.KEY_STORE, "value" to "maybe"))
        assertTrue(!ok)
        assertTrue(text.contains("on أو off"))
        assertEquals(0, PendingActions.pending(now).size)
    }

    /* فا شاف «set_setting» في الصفحة، والأداة اسمها settings_set — الاسمين لازم يشتغلوا. */
    @Test
    fun setSettingIsTheSameToolUnderThePageName() {
        val store = Mem()
        val ids = NativeSettingsSkills.build(true, store) { 1L }.map { it.id }
        assertTrue(ids.contains("settings_set"))
        assertTrue(ids.contains("set_setting"))
        val a = NativeSettingsSkills.build(true, store) { 1L }.first { it.id == "settings_set" }
        val b = NativeSettingsSkills.build(true, store) { 1L }.first { it.id == "set_setting" }
        assertEquals(a.description, b.description)
    }
}
