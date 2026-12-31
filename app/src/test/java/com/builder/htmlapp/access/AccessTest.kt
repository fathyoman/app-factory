package com.builder.htmlapp.access

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bridge's two safety rules are the pairing code parser (it must read a code and nothing else)
 * and the command allowlist (nothing outside it may reach the shell). Both are pure logic, so they
 * are tested here; the phone-side behaviour is not provable on this machine.
 */
class BridgeTest {

    // ---- pairing code, read from the notification Android shows ----

    @Test
    fun readsCodeAndPortFromTheEnglishPairingNotification() {
        val t = "Wireless debugging\nPair with device\nCode: 123456\nIP address: 192.168.1.7:37001"
        val r = PairingCodeWatcher.parse(t)
        assertNotNull(r)
        assertEquals("123456", r!!.first)
        assertEquals(37001, r.second)
    }

    @Test
    fun readsCodeAndPortFromTheArabicPairingNotification() {
        val t = "التصحيح اللاسلكي\nإقران جهاز\nالكود: 654321\nالعنوان: 192.168.1.9:41234"
        val r = PairingCodeWatcher.parse(t)
        assertNotNull(r)
        assertEquals("654321", r!!.first)
        assertEquals(41234, r.second)
    }

    @Test
    fun ignoresNotificationsThatAreNotAboutPairing() {
        assertNull(PairingCodeWatcher.parse(""))
        assertNull(PairingCodeWatcher.parse("رسالة من أحمد: قابلني الساعة 6"))
        assertNull(PairingCodeWatcher.parse("Your code is 998877")) // no port, not a pairing notice
        assertNull(PairingCodeWatcher.parse("واتساب: 3 رسايل جديدة"))
    }

    @Test
    fun codeMustBeSixDigits() {
        assertNull(PairingCodeWatcher.parse("Pair with device code 12345 port :37001"))
        assertNull(PairingCodeWatcher.parse("Pair with device code 1234567 port :37001"))
    }

    // ---- the allowlist ----

    private val needed = listOf(
        "pm grant com.whatsapp android.permission.CAMERA",
        "pm revoke com.whatsapp android.permission.CAMERA",
        "pm disable-user com.facebook.katana",
        "pm enable com.facebook.katana",
        "pm install-existing com.example.app",
        "pm uninstall com.example.app",
        "appops get com.whatsapp SYSTEM_ALERT_WINDOW",
        "appops set com.whatsapp SYSTEM_ALERT_WINDOW allow",
        "settings put global adb_enabled 0",
        "settings put secure ui_night_mode 2",
        "svc data disable",
        "svc wifi enable",
        "am start -n com.whatsapp/.MainActivity",
        "am force-stop com.whatsapp",
        "getprop ro.product.model",
        "wm size",
        "ls -l /sdcard/Android/data",
        "id",
        "input tap 500 900",
        "dumpsys package",
        "dumpsys deviceidle",
        "dumpsys activity"
    )

    /** The exact strings Labs builds, so a tool can never be shipped ahead of its allowlist entry. */
    @Test
    fun everyCommandTheLabsToolsIssueIsAllowed() {
        val issued = listOf(
            "appops get com.whatsapp",
            "pm install-existing com.whatsapp",
            "am start -n com.whatsapp/.MainActivity",
            "ls -l /sdcard/Android/data",
            "getprop ro.product.model",
            "getprop ro.build.version.release",
            "getprop ro.hardware",
            "getprop dalvik.vm.heapgrowthlimit",
            "wm size",
            "dumpsys package",
            "settings put secure accessibility_enabled 0",
            "settings put secure ui_night_mode 2",
            "svc data disable",
            "svc wifi disable",
            "settings put global adb_enabled 0",
            "settings put global private_dns_mode off",
            "settings put global development_settings_enabled 0",
            "dumpsys deviceidle",
            "settings put global adb_wifi_enabled 0",
            "settings put global vpn_enabled 0",
            "pm disable-user com.whatsapp",
            "pm enable com.whatsapp",
            "pm uninstall com.whatsapp"
        )
        for (c in issued) assertTrue("Labs issues this, so the policy must allow it: $c", AccessPolicy.allowed(c))
    }

    @Test
    fun everyCommandTheScreensNeedIsAllowed() {
        for (c in needed) assertTrue("should allow: $c", AccessPolicy.allowed(c))
    }

    @Test
    fun everythingOutsideTheListIsRefused() {
        val bad = listOf(
            "",
            "su -c id",
            "reboot",
            "rm -rf /sdcard",
            "pm grant com.a android.permission.CAMERA; reboot",
            "pm grant com.a android.permission.CAMERA && reboot",
            "settings put global adb_enabled 0 | tee /sdcard/x",
            "cat /data/system/packages.xml",
            "am start -n com.whatsapp/.MainActivity\nreboot",
            "sh -c 'id'",
            "getprop `id`",
            "dumpsys; id",
            "settings put global adb_enabled \$(id)",
            "pm grant " + "a".repeat(400) + " android.permission.CAMERA"
        )
        for (c in bad) assertFalse("should refuse: ${c.take(60)}", AccessPolicy.allowed(c))
    }

    @Test
    fun shellMetacharactersNeverPass() {
        for (c in listOf("id;", "id&&id", "id||id", "id|id", "id`id`", "id\$(id)", "id\nid")) {
            assertFalse("should refuse: $c", AccessPolicy.allowed(c))
        }
    }

    // ---- the Labs grid ----

    @Test
    fun everyTileExplainsItselfAndHowToUndoIt() {
        val tiles = Labs.ALL
        assertTrue("the grid should carry the tiles from the reference screen", tiles.size >= 17)
        assertEquals("ids must be unique", tiles.size, tiles.map { it.id }.toSet().size)
        for (t in tiles) {
            assertTrue("${t.id} needs a title", t.title.isNotBlank())
            assertTrue("${t.id} needs one line saying what it does", t.desc.length > 15)
            assertTrue("${t.id} needs a line about undo", t.undo.isNotBlank())
            assertTrue("${t.id} title should be Arabic", t.title.any { it in '\u0600'..'\u06FF' })
            assertTrue("${t.id} description should be Arabic", t.desc.any { it in '\u0600'..'\u06FF' })
        }
    }

    @Test
    fun everyTileThatChangesThePhoneHasAnUndoThatChangesItBack() {
        // Read-only tiles are the only ones allowed to say there is nothing to undo.
        val readOnly = setOf(
            "appops", "activities", "files", "device", "autostart", "log", "wifi", "terminal",
            // ٣١ ديسمبر: أدوات بتقرا بس — محلل الرام وسجل الفحص والفحص الذاتي — بتقول «مفيش تغيير» وهي محقة.
            "ram", "selflog", "selftest"
        )
        for (t in Labs.ALL) {
            if (t.id in readOnly) {
                assertTrue("${t.id} is read-only", t.undo.contains("مفيش") || t.undo.contains("مفيش تغيير"))
            } else {
                assertFalse("${t.id} changes the phone, so it needs a real undo", t.undo.contains("مفيش تغيير"))
            }
        }
    }

    @Test
    fun tilesThatNeedAPackageSaySo() {
        val withArg = Labs.ALL.filter { it.argRequired }.map { it.id }.toSet()
        // force_stop بيقفل تطبيق بتختاره، فمحتاج اسم الحزمة زي freeze بالظبط.
        assertEquals(setOf("appops", "installer", "activities", "force_stop", "freeze"), withArg)
        for (t in Labs.ALL.filter { it.argRequired }) {
            assertTrue("${t.id} needs a hint for what to type", t.argHint.isNotBlank())
        }
    }
}

/**
 * What the permission screen reports back.
 *
 * The screen used to count a refused command as a granted one, because a refusal and a dropped
 * connection both came back as ordinary text. These pin the classification and the sentence, which is
 * the part that can be proven without a phone: whether a real `pm grant` on a real device succeeds is
 * the phone's answer, not this machine's.
 */
class AccessOutcomeTest {

    @Test
    fun aRefusalIsNotData() {
        assertTrue(Access.looksLikeError("Exception occurred while executing 'grant':"))
        assertTrue(Access.looksLikeError("java.lang.SecurityException: Permission denial: writing to settings"))
        assertTrue(Access.looksLikeError("Error: unknown package: com.nope"))
        assertTrue(Access.looksLikeError("Failure [com.nope]"))
        assertTrue(Access.looksLikeError("unknown package: com.nope"))
        assertTrue(Access.looksLikeError("Operation not allowed: java.lang.SecurityException"))
        assertTrue(Access.looksLikeError("Permission denied"))
    }

    @Test
    fun normalAnswersAreNotMistakenForErrors() {
        assertFalse(Access.looksLikeError(""))
        assertFalse(Access.looksLikeError("Success"))
        assertFalse(Access.looksLikeError("Starting: Intent { cmp=com.whatsapp/.MainActivity }"))
        assertFalse(Access.looksLikeError("package:com.error.printer"))
        assertFalse(Access.looksLikeError("Package [com.whatsapp] (1a2b3c):\n  userId=10123"))
        assertFalse(Access.looksLikeError("uid=2000(shell) gid=2000(shell) groups=2000(shell)"))
        assertFalse(Access.looksLikeError("SYSTEM_ALERT_WINDOW: allow"))
    }

    @Test
    fun aRefusedGrantNeverReadsAsGranted() {
        val line = GrantReport.line(
            emptyList(),
            listOf("الميكروفون" to "الجسر مش متوصل. اربط الأول من شاشة الصلاحيات.")
        )
        assertTrue("must say nothing was granted: $line", line.contains("مفيش حاجة اتمنحت"))
        assertFalse("must not claim a grant: $line", line.contains("اتمنح "))
        assertTrue("must carry the reason: $line", line.contains("الجسر مش متوصل"))
    }

    @Test
    fun aPolicyRefusalNeverReadsAsGranted() {
        val why = "الأمر ده مش مسموح في الجسر: appops set com.a FOO allow"
        val line = GrantReport.line(emptyList(), listOf("الظهور فوق التطبيقات" to why))
        assertFalse("must not claim a grant: $line", line.contains("اتمنح "))
        assertTrue(line.contains("الظهور فوق التطبيقات"))
    }

    @Test
    fun theLineCountsWhatActuallyWorked() {
        val ok = GrantReport.line(listOf("الكاميرا", "الميكروفون"), emptyList())
        assertTrue(ok.contains("اتمنح 2"))
        assertFalse(ok.contains("وفشل"))
        val mixed = GrantReport.line(listOf("الكاميرا"), listOf("الميكروفون" to "الموبايل رفض"))
        assertTrue(mixed.contains("اتمنح 1"))
        assertTrue(mixed.contains("وفشل الميكروفون"))
        assertTrue(mixed.contains("الموبايل رفض"))
    }

    @Test
    fun nothingToGrantIsSaidPlainly() {
        assertTrue(GrantReport.line(emptyList(), emptyList()).contains("مفيش صلاحية"))
    }

    @Test
    fun theRefusalSentenceIsArabicAndKeepsThePhonesReason() {
        val s = Access.explain("java.lang.SecurityException: Permission denial: writing to settings")
        assertTrue(s.any { it in '\u0600'..'\u06FF' })
        assertTrue("keeps the phone's own line: $s", s.contains("SecurityException"))
        val p = Access.explain("Error: unknown package: com.nope")
        assertTrue(p.contains("مش متثبت"))
    }

    @Test
    fun theNotConnectedLineSaysWhatToDo() {
        assertTrue(Access.NOT_CONNECTED.contains("مش متوصل"))
        assertTrue(Access.NOT_CONNECTED.contains("اربط"))
    }

    @Test
    fun aPortMustBeThereBeforeConnecting() {
        // The guard runs before anything touches the phone, so it can be proven here.
        assertNotNull(Access.portProblem(0))
        assertNotNull(Access.portProblem(-1))
        assertTrue(Access.portProblem(0)!!.contains("بورت"))
        assertNull(Access.portProblem(37001))
    }
}
