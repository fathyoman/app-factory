package com.builder.htmlapp.nativeui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** `install_pack` بيكتب على الجهاز من غير كارت — التست ده بيمنع رجوعه. */
class PackInstallWiringTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    @Test
    fun installPackGoesThroughACard() {
        val src = File(repoRoot(), "app/src/main/java/com/builder/htmlapp/nativeui/NativeToolRunner.kt").readText()
        val body = src.substringAfter("private fun installPack(").substringBefore("private fun arg(")
        assertTrue("التنزيل لازم يتحط في كارت موافقة", body.contains("PendingActions.create("))
        assertTrue("والرد بيقول إنه مستني", body.contains("PackPick.waiting("))
        assertFalse("مفيش رد بيكدب ويقول نزلت", body.contains("return Answer(outcome.text, outcome.ok)"))
    }
}
