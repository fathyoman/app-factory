package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The button the request means, decided from the words on the screen: one clear winner is pressed,
 * two close ones are shown to the person, and the permission and installer screens are never guessed at.
 */
class ButtonPickTest {

    private fun c(label: String, pkg: String = "com.shop", clickable: Boolean = true) =
        ButtonPick.Cand(pkg, label, clickable)

    @Test
    fun theWordsThatSayPressThisAreNotPartOfTheName() {
        // «دوس على إرسال» و«إرسال» بيسألوا عن نفس الزرار.
        assertTrue(ButtonPick.pick(listOf(c("إلغاء"), c("إرسال")), "دوس على إرسال") is ButtonPick.Pick.Hit)
    }

    @Test
    fun theOnlyButtonThatSaysTheWordIsTheOne() {
        val screen = listOf(c("إلغاء"), c("إرسال"), c("رجوع"))
        val pick = ButtonPick.pick(screen, "دوس على إرسال")
        assertTrue(pick is ButtonPick.Pick.Hit)
        assertEquals(1, (pick as ButtonPick.Pick.Hit).index)
    }

    @Test
    fun aSpellingVariationIsTheSameWord() {
        // «ارسال» و«إرسال» واحد بعد التطبيع.
        val pick = ButtonPick.pick(listOf(c("إرسال")), "ارسال")
        assertTrue(pick is ButtonPick.Pick.Hit)
    }

    @Test
    fun twoCloseMatchesAreShownNotGuessed() {
        val screen = listOf(c("إرسال رسالة"), c("إرسال صورة"))
        val pick = ButtonPick.pick(screen, "إرسال")
        assertTrue("two equally good buttons were guessed: " + pick, pick is ButtonPick.Pick.Ambiguous)
    }

    @Test
    fun nothingSimilarIsNoAnswerAtAll() {
        assertTrue(ButtonPick.pick(listOf(c("إعدادات"), c("رجوع")), "ادفع") is ButtonPick.Pick.None)
    }

    @Test
    fun thePermissionAndInstallerScreensAreNeverPicked() {
        val screen = listOf(
            c("السماح", "com.android.permissioncontroller"),
            c("تثبيت", "com.google.android.packageinstaller")
        )
        assertTrue(ButtonPick.pick(screen, "السماح") is ButtonPick.Pick.None)
        assertTrue(ButtonPick.pick(screen, "تثبيت") is ButtonPick.Pick.None)
    }

    @Test
    fun somethingThatCannotBePressedIsNotACandidate() {
        assertTrue(ButtonPick.pick(listOf(c("إرسال", clickable = false)), "إرسال") is ButtonPick.Pick.None)
    }

    @Test
    fun onlyTheBestFortyAreLookedAt() {
        val many = (0 until 60).map { c("زر " + it) } + c("إرسال")
        // «إرسال» is the 61st: outside the window, so nothing is picked rather than a far-away guess.
        assertTrue(ButtonPick.pick(many, "إرسال") is ButtonPick.Pick.None)
    }

    @Test
    fun aWordThatIsPartOfAnotherCountsHalf() {
        assertTrue(ButtonPick.score("إرسال", "إرسال رسالة") >= ButtonPick.HIT_SCORE)
        assertEquals(0.0, ButtonPick.score("ادفع", "رجوع"), 0.001)
    }
}
