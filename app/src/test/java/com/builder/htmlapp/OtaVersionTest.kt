package com.builder.htmlapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The web bundle records a base versionCode, and the page refuses any bundle whose base is below
 * the installed versionCode. That number used to be kept by hand next to the versionCode and fell
 * out of step (base 1017 against a 1152 app), so the small-update path answered "older than what
 * you have" forever. These checks keep the places that must agree in agreement: the offset in
 * gradle.properties, the copy of it in the page, and the base recorded for the bundle.
 */
class OtaVersionTest {

    private fun root(): File {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        return d
    }

    private fun offset(): Int {
        val m = Regex("^nova\\.versionCodeOffset=(\\d+)$", RegexOption.MULTILINE).find(File(root(), "gradle.properties").readText())
        assertTrue("nova.versionCodeOffset missing from gradle.properties", m != null)
        return m!!.groupValues[1].toInt()
    }

    private fun bundleBase(): Int {
        val m = Regex("\"base\"\\s*:\\s*(\\d+)").find(File(root(), "ota/ota.json").readText())
        assertTrue("ota/ota.json has no base", m != null)
        return m!!.groupValues[1].toInt()
    }

    @Test
    fun pageMirrorsTheOffset() {
        val m = Regex("var NV_VC_OFFSET=(\\d+)").find(File(root(), "ai-agent/index.html").readText())
        assertTrue("NV_VC_OFFSET missing from the page", m != null)
        assertEquals("NV_VC_OFFSET in the page must match nova.versionCodeOffset", offset(), m!!.groupValues[1].toInt())
    }

    @Test
    fun bundleBaseIsNeverBelowTheOffset() {
        assertTrue("ota base " + bundleBase() + " is below the versionCode floor " + offset(), bundleBase() >= offset())
    }

    /** Enforced when the build supplies -Dnova.currentVersionCode, which build-native.yml does. */
    @Test
    fun bundleBaseCoversTheVersionCodeBeingBuilt() {
        val current = System.getProperty("nova.currentVersionCode")?.toIntOrNull() ?: return
        assertTrue(
            "ota base " + bundleBase() + " is below the versionCode " + current + " being built, so the bundle would refuse itself",
            bundleBase() >= current
        )
    }
}
