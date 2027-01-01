package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** أدوات الجهاز: مفيش «تم» من غير دليل من النظام. */
class NativeDeviceSkillsTest {

    private class FakeUi(
        var copyOk: Boolean = true,
        var shareOk: Boolean = true,
        var toastOk: Boolean = true,
        var net: Boolean? = true
    ) : NativeDeviceSkills.Ui {
        var copied: String? = null
        var shared: String? = null
        var toasted: String? = null
        override fun copy(text: String): Boolean {
            copied = text
            return copyOk
        }
        override fun share(text: String): Boolean {
            shared = text
            return shareOk
        }
        override fun toast(text: String): Boolean {
            toasted = text
            return toastOk
        }
        override fun online(): Boolean? = net
    }

    private fun run(ui: FakeUi, id: String, args: Map<String, String>): Pair<Boolean, String> =
        NativeDeviceSkills.build(true, ui).first { it.id == id }.execute(args)

    @Test
    fun theToolsAreOffWithoutAUi() {
        assertEquals(0, NativeDeviceSkills.build(true, null).size)
        assertEquals(0, NativeDeviceSkills.build(false, FakeUi()).size)
        assertEquals(
            listOf("copy_text", "share_text", "toast", "net_check"),
            NativeDeviceSkills.build(true, FakeUi()).map { it.id }
        )
    }

    @Test
    fun copyingSaysDoneOnlyWhenTheSystemTookIt() {
        val ui = FakeUi()
        val (ok, text) = run(ui, "copy_text", mapOf("text" to "اشتري لبن"))
        assertTrue(ok)
        assertEquals("اشتري لبن", ui.copied)
        assertTrue(text.contains("اتنسخ"))
    }

    @Test
    fun aRefusedCopyIsAFailure() {
        val ui = FakeUi(copyOk = false)
        val (ok, text) = run(ui, "copy_text", mapOf("text" to "حاجة"))
        assertTrue(!ok)
        assertTrue(text.contains("رفض النسخ"))
    }

    @Test
    fun sharingOpensTheSheetAndSaysSo() {
        val ui = FakeUi()
        val (ok, _) = run(ui, "share_text", mapOf("text" to "شوف ده"))
        assertTrue(ok)
        assertEquals("شوف ده", ui.shared)
    }

    @Test
    fun aToastThatDoesNotShowIsAFailure() {
        val (ok, text) = run(FakeUi(toastOk = false), "toast", mapOf("message" to "أهلاً"))
        assertTrue(!ok)
        assertTrue(text.contains("مقدرتش"))
    }

    @Test
    fun networkSaysWhatItKnows() {
        assertTrue(run(FakeUi(net = true), "net_check", emptyMap()).second.contains("فيه نت"))
        assertTrue(run(FakeUi(net = false), "net_check", emptyMap()).second.contains("مفيش نت"))
        val unknown = run(FakeUi(net = null), "net_check", emptyMap())
        assertTrue("«مش عارف» لازم تتقال كده", unknown.second.contains("مش قادر"))
        assertTrue("«مش عارف» مش نجاح", !unknown.first)
    }

    @Test
    fun anEmptyArgumentIsRefusedBeforeAnyCall() {
        val ui = FakeUi()
        val (ok, _) = run(ui, "copy_text", mapOf("text" to "  "))
        assertTrue(!ok)
        assertEquals(null, ui.copied)
    }
}
