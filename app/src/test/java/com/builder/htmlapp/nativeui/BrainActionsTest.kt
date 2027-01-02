package com.builder.htmlapp.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * أزرار المخ: زر لكل حالة، ومفيش زر بيمسح حاجة مش بتاعته.
 *
 * العيوب اللي بيمنعها: «امسح» على سطر مش من إدارة التيّرز (LiteRT-LM) بيمسح ملف غلط؛ و«نزّل»
 * على ملف لسه بينزل بيعمل تنزيلين؛ و«امسح» بدوسة واحدة على ملف جيجابايت.
 */
class BrainActionsTest {

    private fun row(
        tier: String = "t1",
        ready: Boolean = false,
        downloading: Boolean = false,
        chosen: Boolean = false,
        managed: Boolean = true,
        state: String = "",
        size: String = "",
        ram: String = "",
        percent: Int = 0,
    ) = NativeModels.Row(
        tier = tier,
        label = tier,
        sizeText = size,
        ramText = ram,
        stateText = state,
        percent = percent,
        ready = ready,
        downloading = downloading,
        chosen = chosen,
        running = false,
        fitsRam = true,
        managed = managed,
    )

    @Test
    fun aDownloadingRowOnlyOffersCancel() {
        val a = BrainActions.actions(row(downloading = true, ready = false))
        assertEquals(listOf(BrainAction.CANCEL), a)
        assertEquals("إلغاء", BrainActions.label(BrainAction.CANCEL))
        assertFalse("الإلغاء مش محتاج تأكيد", BrainActions.needsConfirm(BrainAction.CANCEL))
    }

    @Test
    fun aReadyRowOffersDeleteAndChooseOnlyWhenItIsNotTheChosenOne() {
        assertEquals(listOf(BrainAction.CHOOSE, BrainAction.DELETE), BrainActions.actions(row(ready = true)))
        assertEquals(listOf(BrainAction.DELETE), BrainActions.actions(row(ready = true, chosen = true)))
        assertTrue("المسح بدوستين", BrainActions.needsConfirm(BrainAction.DELETE))
        assertEquals("امسح", BrainActions.label(BrainAction.DELETE))
        assertEquals("اختار", BrainActions.label(BrainAction.CHOOSE))
    }

    @Test
    fun aMissingManagedRowOffersDownload() {
        assertEquals(listOf(BrainAction.DOWNLOAD), BrainActions.actions(row()))
        assertEquals("نزّل", BrainActions.label(BrainAction.DOWNLOAD))
    }

    @Test
    fun anUnmanagedRowOffersNothingEvenWhenItIsReady() {
        // LiteRT-LM مش تير في BrainPins: مفيش عليه اختار ولا امسح ولا نزّل.
        assertTrue(BrainActions.actions(row(ready = true, managed = false)).isEmpty())
        assertTrue(BrainActions.actions(row(managed = false)).isEmpty())
        assertTrue(BrainActions.actions(row(downloading = true, managed = false)).isEmpty())
    }

    @Test
    fun theRowLineCarriesTheRealNumbersOnly() {
        assertEquals(
            "4.2 جيجا · رام 3.1 · جاهز",
            BrainActions.rowLine(row(ready = true, size = "4.2 جيجا", ram = "3.1", state = "جاهز"))
        )
        assertEquals(
            "4.2 جيجا · بينزل · 45%",
            BrainActions.rowLine(row(downloading = true, size = "4.2 جيجا", state = "بينزل", percent = 45))
        )
        // نسبة صفر أو ١٠٠ مش نسبة: السطر مايقولهاش.
        assertEquals("بينزل", BrainActions.rowLine(row(downloading = true, state = "بينزل", percent = 0)))
        assertEquals("", BrainActions.rowLine(row()))
    }

    @Test
    fun theRunningAndEngineLinesSayWhatIsTrue() {
        assertEquals("شغال دلوقتي: qwen", BrainActions.runningLine("qwen", ""))
        assertEquals("مفيش محرك محمّل — الرام مش كفاية", BrainActions.runningLine("", "الرام مش كفاية"))
        assertEquals("مفيش محرك محمّل", BrainActions.runningLine("", ""))
        assertEquals("المحرك: llama.cpp", BrainActions.engineLine("GGUF"))
        assertEquals("المحرك: LiteRT-LM", BrainActions.engineLine("LITERTLM"))
        assertEquals("", BrainActions.ramLine(""))
        assertEquals("الرام الفاضي على الموبايل: 2.1 جيجا", BrainActions.ramLine("2.1 جيجا"))
    }
}
