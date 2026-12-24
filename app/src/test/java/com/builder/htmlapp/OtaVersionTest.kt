package com.builder.htmlapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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

    /**
     * The check that keeps the OTA honest.
     *
     * The base in ota/ota.json is the versionCode the served bundle belongs to, so the only number it
     * has to agree with is the stamp of the bundle the manifest points at: the bundle's file name
     * carries it (Nova-web-v66-b1326.zip) and the page inside carries the same stamp. The two used to
     * be written by different jobs - the APK build wrote base from its own run number while the
     * bundle build wrote the zip - so a release could leave the manifest pointing at a page the
     * shell would throw away. Now the bundle build is the only writer, and this judges the pair it
     * left behind. It runs in every build, release or not, because the manifest is in the repository:
     * a check that only runs on a release is a check that is not running most of the time.
     */
    @Test
    fun bundleBaseIsTheStampOfTheBundleItPointsAt() {
        val json = File(root(), "ota/ota.json").readText()
        val path = Regex("\"path\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.get(1)
        assertTrue("ota/ota.json points at no bundle path", path != null)
        val file = File(root(), path!!)
        assertTrue("the bundle ota/ota.json points at is missing: " + path, file.exists())
        val stamp = Regex("-b(\\d+)\\.zip$").find(path)?.groupValues?.get(1)?.toInt()
        assertTrue("the bundle path carries no -b<stamp>: " + path, stamp != null)
        assertEquals(
            "ota base " + bundleBase() + " is not the stamp " + stamp + " of the bundle it points at (" + path + ")",
            stamp, bundleBase()
        )
    }
}
