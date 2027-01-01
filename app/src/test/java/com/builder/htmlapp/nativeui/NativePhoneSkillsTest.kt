package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * أدوات التليفون: الفتح والفلاشة بكارت، والإشعار من غير كارت.
 * والقاعدة: مفيش «تم» من غير دليل من النظام.
 */
class NativePhoneSkillsTest {

    private class Fake(
        var found: String? = "الملاحظات",
        var torchOk: Boolean = true,
        var notifyOk: Boolean = true,
        var noCamera: Boolean = false
    ) : NativePhoneSkills.Phone {
        override fun torchPermissionMissing() = noCamera
        val opened = ArrayList<String>()
        val torches = ArrayList<Boolean>()
        val notices = ArrayList<Pair<String, String>>()
        override fun openApp(name: String): String? {
            opened.add(name)
            return found
        }
        override fun torch(on: Boolean): Boolean {
            torches.add(on)
            return torchOk
        }
        override fun notify(title: String, body: String): Boolean {
            notices.add(title to body)
            return notifyOk
        }
    }

    private val now = 3_000_000L

    @Before
    fun clean() = PendingActions.clear()

    @After
    fun tidy() = PendingActions.clear()

    private fun run(p: Fake, id: String, args: Map<String, String>): Pair<Boolean, String> =
        NativePhoneSkills.build(true, p) { now }.first { it.id == id }.execute(args)

    @Test
    fun theToolsAreOffWithoutThePhone() {
        assertEquals(0, NativePhoneSkills.build(false, Fake()) { now }.size)
        assertEquals(0, NativePhoneSkills.build(true, null) { now }.size)
        assertEquals(
            listOf("open_app", "flashlight", "notify"),
            NativePhoneSkills.build(true, Fake()) { now }.map { it.id }
        )
    }

    @Test
    fun openingAnAppWaitsForTheCardAndReportsWhatOpened() {
        val p = Fake()
        val (ok, text) = run(p, "open_app", mapOf("app" to "الملاحظات"))
        /* الكارت معناه «مستني موافقة» — مش نجاح. */
        assertTrue(!ok)
        assertTrue(text.contains("مستني موافقتك"))
        assertTrue(p.opened.isEmpty())

        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("الملاحظات"))
        assertEquals(listOf("الملاحظات"), p.opened)
    }

    @Test
    fun anAppThatIsNotInstalledIsSaidSoAndNothingIsClaimed() {
        val p = Fake(found = null)
        run(p, "open_app", mapOf("app" to "تطبيق مش موجود"))
        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(!ran)
        assertTrue(said.contains("مفيش تطبيق"))
    }

    @Test
    fun aMissingAppNameIsRefusedBeforeAnyCard() {
        val p = Fake()
        val (ok, _) = run(p, "open_app", emptyMap())
        assertTrue(!ok)
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun theFlashlightTakesOnOffAndGoesThroughTheCard() {
        val p = Fake()
        val (ok, _) = run(p, "flashlight", mapOf("on" to "on"))
        assertTrue(!ok)
        assertTrue(p.torches.isEmpty())
        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("وصل للنظام"))
        assertEquals(listOf(true), p.torches)
    }

    @Test
    fun aRefusedFlashlightIsNotReportedAsDone() {
        val p = Fake(torchOk = false)
        run(p, "flashlight", mapOf("on" to "off"))
        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(!ran)
        assertTrue(said.contains("رفض"))
    }

    @Test
    fun aBadFlashlightArgumentIsRefused() {
        val p = Fake()
        val (ok, _) = run(p, "flashlight", mapOf("on" to "يمكن"))
        assertTrue(!ok)
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun theNotificationGoesStraightAndSaysWhenItIsBlocked() {
        val p = Fake()
        val (ok, said) = run(p, "notify", mapOf("title" to "فاكر", "body" to "الميعاد بعد ساعة"))
        assertTrue(ok)
        assertTrue(said.contains("اتبعت"))
        assertEquals(listOf("فاكر" to "الميعاد بعد ساعة"), p.notices)
        assertTrue(PendingActions.pending(now).isEmpty())

        val blocked = Fake(notifyOk = false)
        val (ok2, said2) = run(blocked, "notify", mapOf("title" to "x", "body" to "y"))
        assertTrue(!ok2)
        assertTrue(said2.contains("مقفولة"))
    }

    @Test
    fun anEmptyNotificationIsRefused() {
        val p = Fake()
        val (ok, _) = run(p, "notify", emptyMap())
        assertTrue(!ok)
        assertTrue(p.notices.isEmpty())
    }

    /* ٧: الفلاشة على أجهزة كتير محتاجة إذن الكاميرا — بنقولها قبل أي محاولة. */
    @Test
    fun aFlashlightWithoutCameraPermissionSaysSoAndDoesNotTry() {
        val p = Fake(noCamera = true)
        val (ok, text) = run(p, "flashlight", mapOf("on" to "on"))
        assertTrue(!ok)
        assertTrue(text.contains("إذن الكاميرا مقفول"))
        assertTrue(p.torches.isEmpty())
        assertTrue(PendingActions.pending(now).isEmpty())
    }
}
