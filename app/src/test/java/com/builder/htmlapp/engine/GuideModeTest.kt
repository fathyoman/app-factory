package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The third answer: Nova may mark the control and leave the press to the person. Anything it does not
 * recognise stays the behaviour it had.
 */
class GuideModeTest {

    @Test
    fun theSettingArrivesAsAWordAndDefaultsToPressing() {
        assertEquals(GuideMode.Mode.EXECUTE, GuideMode.from(null))
        assertEquals(GuideMode.Mode.EXECUTE, GuideMode.from(""))
        assertEquals(GuideMode.Mode.EXECUTE, GuideMode.from("nonsense"))
        assertEquals(GuideMode.Mode.GUIDE, GuideMode.from("guide"))
        assertEquals(GuideMode.Mode.GUIDE, GuideMode.from(" GUIDE "))
        assertEquals(GuideMode.Mode.PREVIEW, GuideMode.from("Preview"))
    }

    @Test
    fun onlyExecutePresses() {
        assertTrue(GuideMode.presses(GuideMode.Mode.EXECUTE))
        assertFalse(GuideMode.presses(GuideMode.Mode.GUIDE))
        assertFalse(GuideMode.presses(GuideMode.Mode.PREVIEW))
    }

    @Test
    fun guideAndPreviewBothMark() {
        assertFalse(GuideMode.marks(GuideMode.Mode.EXECUTE))
        assertTrue(GuideMode.marks(GuideMode.Mode.GUIDE))
        assertTrue(GuideMode.marks(GuideMode.Mode.PREVIEW))
    }

    @Test
    fun theLineOnTheMarkSaysWhatToDo() {
        assertTrue(GuideMode.hint(GuideMode.Mode.GUIDE, "إرسال").contains("دوس هنا"))
        assertTrue(GuideMode.hint(GuideMode.Mode.GUIDE, "إرسال").contains("إرسال"))
        assertTrue(GuideMode.hint(GuideMode.Mode.PREVIEW, "إرسال").contains("كان هيدوس"))
        assertEquals("", GuideMode.hint(GuideMode.Mode.EXECUTE, "إرسال"))
    }

    @Test
    fun aMissingLabelStillGivesALine() {
        assertEquals("دوس هنا", GuideMode.hint(GuideMode.Mode.GUIDE, ""))
        assertEquals("هنا كان هيدوس", GuideMode.hint(GuideMode.Mode.PREVIEW, "  "))
    }
}
