package com.builder.htmlapp.nativeui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * التركيب مش المنطق: أدوات المخزن لازم تكون مربوطة بحلقة الأدوات **ورا المفتاح**.
 * من غير التست ده، ممكن الأدوات تتكتب وتتست وتفضل مش متسجلة — أو تتسجل من غير المفتاح.
 */
class NativeStoreWiringTest {

    private fun repoRoot(): File {
        var d: File? = File(System.getProperty("nova.root") ?: System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            if (File(d, "app/src/main/AndroidManifest.xml").isFile && File(d, "settings.gradle").isFile) return d
            d = d.parentFile
        }
        throw AssertionError("repository root not found")
    }

    private fun read(rel: String): String = File(repoRoot(), rel).readText()

    private val agent = "app/src/main/java/com/builder/htmlapp/nativeui/NativeAgent.kt"

    @Test
    fun theToolLoopAsksTheStoreFlagBeforeRegisteringWriteTools() {
        val src = read(agent)
        assertTrue("NativeAgent must check NativeUiFlag.storeEnabled", src.contains("NativeUiFlag.storeEnabled("))
        assertTrue("NativeAgent must add the store tools to the loop", src.contains("NativeStoreSkills.build("))
    }

    @Test
    fun theStoreToolsAreAddedToTheReadToolsNotInsteadOfThem() {
        val src = read(agent)
        assertTrue("read tools must stay in the loop", src.contains("NativeSkills.read {"))
        assertTrue("store tools must be appended, not replace", src.contains("read + storeSkills(app)"))
    }

    @Test
    fun theFileToolIsWiredThroughItsOwnSink() {
        val src = read(agent)
        assertTrue("create_file must be wired", src.contains("NativeFileSkills.build("))
        assertTrue("file writes go through Downloads, not the store", src.contains("AndroidDownloads(app)"))
    }

    @Test
    fun aStoreThatFailsToOpenLeavesTheReadToolsWorking() {
        val src = read(agent)
        assertTrue("storeSkills must swallow its failure", src.contains("catch (t: Throwable)"))
    }
}
