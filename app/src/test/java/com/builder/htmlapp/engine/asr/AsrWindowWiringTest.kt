package com.builder.htmlapp.engine.asr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * يمسك العيب نفسه في الملف الحقيقي، مش الدالة الجديدة بس.
 *
 * السبب: `AsrWindowResultTest` بيختبر القاعدة بعد ما اتفصلت، فهو بينجح حتى لو `NawahAsr.decode`
 * رجع للشرط القديم. التست ده بيقرا الملف ويشترط إن نهاية النافذة متبقاش محكومة بعدّاد التوكنات،
 * وده اللي بيفشل على الكود القديم فعلًا.
 *
 * اللي ما بيتأكدش منه: إن الصوت الحقيقي على الجهاز بيطلع نص كامل — ده بيتقاس بتسجيل على التليفون.
 */
class AsrWindowWiringTest {

    private val source: String by lazy {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        File(d, "app/src/main/java/com/builder/htmlapp/share/NawahAsr.kt").readText()
    }

    @Test
    fun theWindowEndIsDecidedByTheTextNotByTheTokenCounter() {
        assertTrue(
            "decode() must end the window through AsrWindowResult.of",
            source.contains("AsrWindowResult.of(")
        )
        assertFalse(
            "the old rule is back: a blank last frame throws the whole window's text away",
            source.contains("if (emitted == 0) return Piece(\"\", 0.0, 0)")
        )
    }

    @Test
    fun silenceStillAnswersNothing() {
        // القاعدة اللي بتمنع الاختراع: النافذة اللي مفيهاش نص بترجع فاضي، مش نص من الهوا.
        assertTrue(
            "the empty answer for a silent window is gone",
            source.contains("?: return Piece(\"\", 0.0, 0)")
        )
        assertTrue(AsrWindowResult.of("   ", 0.0, 0) == null)
    }
}
