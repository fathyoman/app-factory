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
     * The check that keeps the OTA honest, and the only one of these that is about a real release.
     *
     * It judges a release build only: `-Dnova.releaseBuild=true` is passed by build-native.yml, the
     * workflow that produces the APK, and that same run writes the base into ota/ota.json before the
     * build. On a development run (a push, a pull request) there is no release and no base to judge,
     * so the test skips and says so. It is skipped, not passed: a log that says "passed" when nothing
     * was judged is the kind of green that hides a broken release.
     *
     * The other half of the guard is in publish-release.yml, where the tag is made: it compares the
     * base in ota/ota.json with the versionCode of the APK it is about to publish, and refuses to
     * publish a release whose bundle would refuse itself.
     */
    @Test
    fun bundleBaseCoversTheVersionCodeBeingBuilt() {
        val current = System.getProperty("nova.currentVersionCode")?.toIntOrNull()
        assumeTrue("not a release build: no versionCode was supplied, so there is no base to judge", current != null)
        assumeTrue(
            "not a release build: -Dnova.releaseBuild=true is passed only where an APK is produced",
            System.getProperty("nova.releaseBuild") == "true"
        )
        assertTrue(
            "ota base " + bundleBase() + " is below the versionCode " + current + " being built, so the bundle would refuse itself",
            bundleBase() >= current!!
        )
    }
}
