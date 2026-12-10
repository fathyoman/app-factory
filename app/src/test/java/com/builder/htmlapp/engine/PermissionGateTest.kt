package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * البوابة نفسها: التصنيفات، الحالات التلاتة، آخر قاعدة تحكم، القواعد الدايمة، وملفات الأسرار.
 */
class PermissionGateTest {

    private class Store : GateLoad, GateSave {
        var text = ""
        override fun read(): String = text
        override fun write(text: String) { this.text = text }
    }

    @Test
    fun defaultsPerCategoryAreTheThreeStates() {
        val g = PermissionGate()
        assertEquals(GateState.BLOCKED, g.decide(GateCategory.MONEY, "*", GateEffect.EXECUTE).state)
        assertEquals(GateState.ASK, g.decide(GateCategory.DELETE, "*", GateEffect.WRITE).state)
        assertEquals(GateState.ASK, g.decide(GateCategory.COMPUTERS, "pc", GateEffect.EXECUTE).state)
        assertEquals(GateState.ALLOWED, g.decide(GateCategory.FILES, "downloads", GateEffect.WRITE).state)
        assertEquals(GateState.ALLOWED, g.decide(GateCategory.WEB, "example.com", GateEffect.READ).state)
        assertEquals(GateState.ALLOWED, g.decide(GateCategory.APPS, "com.whatsapp", GateEffect.EXECUTE).state)
        assertEquals(GateState.ASK, g.decide(GateCategory.COMMANDS, "labs", GateEffect.EXECUTE).state)
        assertEquals(GateState.ALLOWED, g.decide(GateCategory.SEND, "sms", GateEffect.EXECUTE).state)
    }

    @Test
    fun lastMatchingRuleWins() {
        val g = PermissionGate()
        assertTrue(g.remember(GateCategory.FILES, "*", GateState.BLOCKED))
        assertTrue(g.remember(GateCategory.FILES, "/sdcard/nova", GateState.ALLOWED))
        assertEquals(GateState.ALLOWED, g.decide(GateCategory.FILES, "/sdcard/nova", GateEffect.WRITE).state)
        assertEquals(GateState.BLOCKED, g.decide(GateCategory.FILES, "/sdcard/other", GateEffect.WRITE).state)

        // الترتيب هو اللي يحكم مش التخصيص: قاعدة عامة بعدها بتغلب اللي قبلها.
        assertTrue(g.remember(GateCategory.FILES, "*", GateState.ALLOWED))
        assertEquals(GateState.ALLOWED, g.decide(GateCategory.FILES, "/sdcard/nova", GateEffect.WRITE).state)
    }

    @Test
    fun wildcardPrefixAndExactAndOtherCategories() {
        val g = PermissionGate()
        assertTrue(g.remember(GateCategory.APPS, "com.whatsapp*", GateState.BLOCKED))
        assertEquals(GateState.BLOCKED, g.decide(GateCategory.APPS, "com.whatsapp.w4b", GateEffect.EXECUTE).state)
        assertEquals(GateState.ALLOWED, g.decide(GateCategory.APPS, "com.google.android.apps.messaging", GateEffect.EXECUTE).state)
        // قاعدة تصنيف تاني مالهاش دعوة.
        assertEquals(GateState.ALLOWED, g.decide(GateCategory.WEB, "com.whatsapp", GateEffect.READ).state)
    }

    @Test
    fun alwaysIsDurableAcrossRestart() {
        val store = Store()
        val first = PermissionGate(store, store)
        assertTrue(first.remember(GateCategory.COMMANDS, "labs", GateState.BLOCKED))
        assertTrue(store.text.startsWith(PermissionGate.HEADER))

        val afterRestart = PermissionGate(store, store)
        assertEquals(GateState.BLOCKED, afterRestart.decide(GateCategory.COMMANDS, "labs", GateEffect.EXECUTE).state)
        assertEquals(1, afterRestart.rules().size)
    }

    @Test
    fun moneyCanNeverBeAllowed() {
        val g = PermissionGate()
        assertFalse(g.remember(GateCategory.MONEY, "*", GateState.ALLOWED))
        assertTrue(g.rules().isEmpty())
        assertEquals(GateState.BLOCKED, g.decide(GateCategory.MONEY, "wallet", GateEffect.EXECUTE).state)

        // حتى لو القاعدة اتكتبت في المخزن بإيد: بتتشال عند التحميل.
        val store = Store()
        store.text = PermissionGate.HEADER + "\nMONEY\tALLOWED\t*\n"
        val loaded = PermissionGate(store, store)
        assertTrue(loaded.rules().isEmpty())
        assertEquals(GateState.BLOCKED, loaded.decide(GateCategory.MONEY, "wallet", GateEffect.EXECUTE).state)
    }

    @Test
    fun secretFileReadAlwaysAsks() {
        val g = PermissionGate()
        assertTrue(g.remember(GateCategory.FILES, "*", GateState.ALLOWED))
        for (p in listOf("/data/data/com.builder.htmlapp/files/nova-memory.enc", "/sdcard/proj/.env", "/sdcard/.ssh/id_rsa", "C:\\x\\credentials.json")) {
            assertEquals(p, GateState.ASK, g.decide(GateCategory.FILES, p, GateEffect.READ).state)
        }
        // الكتابة في نفس المسار مش قراءة، فبتمشي على القاعدة.
        assertEquals(GateState.ALLOWED, g.decide(GateCategory.FILES, "/sdcard/proj/.env", GateEffect.WRITE).state)
        // ملف عادي بيتقرا عادي.
        assertEquals(GateState.ALLOWED, g.decide(GateCategory.FILES, "/sdcard/notes.txt", GateEffect.READ).state)
    }

    @Test
    fun secretFileBlockedStaysBlocked() {
        val g = PermissionGate()
        assertTrue(g.remember(GateCategory.FILES, "/sdcard/.env", GateState.BLOCKED))
        assertEquals(GateState.BLOCKED, g.decide(GateCategory.FILES, "/sdcard/.env", GateEffect.READ).state)
    }

    @Test
    fun corruptedLinesAreDroppedAndLoadNeverThrows() {
        val store = Store()
        store.text = "garbage\n\nFILES\nFILES\tWHAT\t/x\n\t\t\nWEB\tBLOCKED\texample.com\n#comment"
        val g = PermissionGate(store, store)
        assertEquals(1, g.rules().size)
        assertEquals(GateState.BLOCKED, g.decide(GateCategory.WEB, "example.com", GateEffect.READ).state)
    }

    @Test
    fun rulesAreCapped() {
        val store = Store()
        val g = PermissionGate(store, store)
        repeat(PermissionGate.MAX_RULES + 10) { g.remember(GateCategory.FILES, "/f$it", GateState.BLOCKED) }
        assertEquals(PermissionGate.MAX_RULES, g.rules().size)
        // الأقدم اتشال، فأول مسار بقى مش محكوم بقاعدة.
        assertEquals(GateState.ALLOWED, g.decide(GateCategory.FILES, "/f0", GateEffect.WRITE).state)
        assertEquals(GateState.BLOCKED, g.decide(GateCategory.FILES, "/f${PermissionGate.MAX_RULES + 9}", GateEffect.WRITE).state)
    }

    @Test
    fun revokeAndClearPersist() {
        val store = Store()
        val g = PermissionGate(store, store)
        g.remember(GateCategory.DELETE, "/sdcard/x", GateState.BLOCKED)
        assertTrue(g.revoke(0))
        assertEquals(GateState.ASK, g.decide(GateCategory.DELETE, "/sdcard/x", GateEffect.WRITE).state)
        g.remember(GateCategory.DELETE, "/sdcard/x", GateState.BLOCKED)
        g.clear()
        assertTrue(PermissionGate(store, store).rules().isEmpty())
    }

    @Test
    fun emptyResourceIsTreatedAsAnyResource() {
        val g = PermissionGate()
        assertTrue(g.remember(GateCategory.APPS, "  ", GateState.BLOCKED))
        assertEquals("*", g.rules()[0].resource)
        assertEquals(GateState.BLOCKED, g.decide(GateCategory.APPS, "com.anything", GateEffect.EXECUTE).state)
    }
}
