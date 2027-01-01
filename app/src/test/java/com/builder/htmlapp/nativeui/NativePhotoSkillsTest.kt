package com.builder.htmlapp.nativeui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** الكاميرا: الفتح بكارت وبرجوع فوري، والصورة بتتقرا في نداء تاني. */
class NativePhotoSkillsTest {

    private class Fake(
        var opens: Boolean = true,
        var denied: Boolean = false,
        var libraryDenied: Boolean = false,
        var shot: NativePhotoSkills.Shot? = NativePhotoSkills.Shot("IMG_1.jpg", 2048, 1_700_000_000_000L)
    ) : NativePhotoSkills.Photos {
        var opened = 0
        override fun openCamera(): Boolean {
            opened++
            return opens
        }
        override fun noPermission() = denied
        override fun noLibraryPermission() = libraryDenied || denied
        override fun last() = shot
        override fun format(ts: Long) = "١ يناير ١٠:٣٠"
    }

    private val now = 6_000_000L

    @Before
    fun clean() = PendingActions.clear()

    @After
    fun tidy() = PendingActions.clear()

    private fun run(p: Fake, id: String): Pair<Boolean, String> =
        NativePhotoSkills.build(true, p) { now }.first { it.id == id }.execute(emptyMap())

    @Test
    fun theToolsAreOffWithoutPhotos() {
        assertEquals(0, NativePhotoSkills.build(true, null) { now }.size)
        assertEquals(0, NativePhotoSkills.build(false, Fake()) { now }.size)
        assertEquals(
            listOf("take_photo", "last_photo"),
            NativePhotoSkills.build(true, Fake()) { now }.map { it.id }
        )
    }

    @Test
    fun openingTheCameraWaitsForTheCardAndReturnsImmediately() {
        val p = Fake()
        val (ok, text) = run(p, "take_photo")
        /* الكارت معناه «مستني موافقة» — مش نجاح. */
        assertTrue(!ok)
        assertTrue(text.contains("مستني موافقتك"))
        assertEquals(0, p.opened)

        val card = PendingActions.pending(now).single()
        val (ran, said) = PendingActions.approve(card.id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("فتحت الكاميرا"))
        assertTrue(said.contains("last_photo"))
        assertTrue(!said.contains("اتصورت"))
        assertEquals(1, p.opened)
    }

    @Test
    fun aMissingCameraAppIsNotReportedAsOpened() {
        val p = Fake(opens = false)
        run(p, "take_photo")
        val (ran, said) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(!ran)
        assertTrue(said.contains("مفيش تطبيق كاميرا"))
    }

    @Test
    fun aDeniedPermissionIsSaidBeforeAnyCard() {
        val p = Fake(denied = true)
        val (ok, said) = run(p, "take_photo")
        assertTrue(!ok)
        assertTrue(said.contains("إذن الكاميرا مقفول"))
        assertTrue(PendingActions.pending(now).isEmpty())
    }

    @Test
    fun theLastPhotoIsReportedWithItsNumbers() {
        val p = Fake()
        val (ok, text) = run(p, "last_photo")
        assertTrue(ok)
        assertTrue(text.contains("IMG_1.jpg"))
        assertTrue(text.contains("2048"))
        assertTrue(text.contains("١ يناير ١٠:٣٠"))
    }

    @Test
    fun noPhotosIsSaidClearly() {
        val p = Fake(shot = null)
        val (ok, text) = run(p, "last_photo")
        assertTrue(!ok)
        assertTrue(text.contains("مفيش صور"))
    }

    @Test
    fun aDeniedImagesPermissionIsSaidForTheLibraryToo() {
        val p = Fake(denied = true)
        val (ok, text) = run(p, "last_photo")
        assertTrue(!ok)
        assertTrue(text.contains("إذن الصور مقفول"))
    }

    /* إذن الكاميرا وإذن المكتبة حاجتين مختلفتين: إذن مكتبة مقفول مايمنعش التصوير. */
    @Test
    fun aBlockedLibraryDoesNotStopTheCamera() {
        val p = Fake(libraryDenied = true)
        val (ok, text) = run(p, "take_photo")
        /* الكارت = «مستني موافقة»، مش نجاح — والكاميرا مش محتاجة إذن المكتبة. */
        assertTrue("المفروض مايتوقفش على إذن المكتبة: " + text, !ok)
        assertTrue(text.contains("مستني موافقتك"))
        val (ran, said) = PendingActions.approve(PendingActions.pending(now).single().id, now)!!
        assertTrue(ran)
        assertTrue(said.contains("فتحت الكاميرا"))
    }

    @Test
    fun theLibraryReadSaysWhichPermissionIsMissing() {
        val p = Fake(libraryDenied = true)
        val (ok, text) = run(p, "last_photo")
        assertTrue(!ok)
        assertTrue(text.contains("إذن الصور مقفول"))
    }
}
