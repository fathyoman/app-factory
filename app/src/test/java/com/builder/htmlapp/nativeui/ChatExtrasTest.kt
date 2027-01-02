package com.builder.htmlapp.nativeui

import com.builder.htmlapp.localbrain.EngineKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** لافتات زراير الشات: كل واحدة بتقول الحالة الحقيقية اللي بعدها. */
class ChatExtrasTest {

    @Test
    fun theEngineButtonNamesTheEngineThatIsOn() {
        assertEquals("الموديل: llama.cpp", ChatExtras.engineLabel(EngineKind.GGUF))
        assertEquals("الموديل: LiteRT-LM", ChatExtras.engineLabel(EngineKind.LITERTLM))
        assertEquals(EngineKind.LITERTLM, ChatExtras.nextEngine(EngineKind.GGUF))
        assertEquals(EngineKind.GGUF, ChatExtras.nextEngine(EngineKind.LITERTLM))
    }

    @Test
    fun theOfflineButtonShowsWhenItIsOn() {
        assertEquals("بدون نت", ChatExtras.offlineLabel(false))
        assertEquals("بدون نت ✓", ChatExtras.offlineLabel(true))
        assertTrue(ChatExtras.offlineNote(true).contains("بدون نت"))
        assertNotEquals(ChatExtras.offlineNote(true), ChatExtras.offlineNote(false))
    }

    @Test
    fun theAttachmentIsNamedInTheBubbleAndInThePrompt() {
        assertEquals("ملف", ChatExtras.attachRef(false))
        assertEquals("مرجع مذاكرة", ChatExtras.attachRef(true))
        assertTrue(ChatExtras.attachBubble("فاتورة.pdf", false).contains("فاتورة.pdf"))
        assertTrue(ChatExtras.attachBubble("فاتورة.pdf", true).contains("مرجع مذاكرة"))
        assertEquals("إرفاق", ChatExtras.attachButton(false))
        assertEquals("إرفاق ✓", ChatExtras.attachButton(true))
        assertEquals("مذاكرة", ChatExtras.studyButton(false))
        assertEquals("مذاكرة ✓", ChatExtras.studyButton(true))
    }

    @Test
    fun aFileThatIsNotTextIsSaidOutLoud() {
        assertTrue(ChatExtras.attachNotText("صورة.png").contains("صورة.png"))
        assertNotEquals(ChatExtras.attachNotText("a"), ChatExtras.attachPickerFailed())
        assertTrue(ChatExtras.attached("ملف.txt", 120, false).contains("120"))
        assertTrue(ChatExtras.attached("ملف.txt", 120, true).contains("مرجع مذاكرة"))
        assertNotEquals(ChatExtras.studyNote(true), ChatExtras.studyNote(false))
    }

    @Test
    fun theCameraSaysWhatActuallyHappened() {
        assertEquals("كاميرا", ChatExtras.cameraButton(false))
        assertEquals("بقرا الصورة…", ChatExtras.cameraButton(true))
        assertTrue(ChatExtras.cameraRead(12, 840).contains("12"))
        assertTrue(ChatExtras.cameraNoOcr("no model").contains("no model"))
        assertTrue(ChatExtras.cameraNoOcr("").isNotBlank())
        assertNotEquals(ChatExtras.cameraEmpty(), ChatExtras.cameraNoOcr(""))
        assertNotEquals(ChatExtras.cameraDenied(), ChatExtras.cameraFailed())
    }

    @Test
    fun theHandoffNotePointsAtTheOnlyWayLeft() {
        val n = ChatExtras.handoffNote()
        assertTrue(n.contains("الواجهة القديمة"))
        assertTrue(n.contains("الافتراضي"))
    }

    @Test
    fun seeWithMeSaysWhyItCannotStart() {
        assertTrue(ChatExtras.seeNeedsAccessibility().contains("إمكانية الوصول"))
        assertNotEquals(ChatExtras.seeStarted(), ChatExtras.seeStopped())
        assertEquals("شوف معايا", ChatExtras.seeButton(false))
        assertEquals("شوف معايا ✓", ChatExtras.seeButton(true))
    }
}
