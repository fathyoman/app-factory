package com.builder.htmlapp

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The release writes the bundle's base where it makes the tag.
 *
 * The build that produces the APK sets the base in its own working tree to judge it with
 * OtaVersionTest, but that copy is never committed, so the repository still carries the base of the
 * previous release. publish-release.yml is the place that has the APK in hand, so it is the place
 * that must bring the base to the versionCode it is about to publish, and then check that the
 * commit landed. Without this the tag's check compares an old base with a new APK and stops the
 * release, or worse, the bundle ships a base that refuses itself on every phone.
 */
class ReleaseWorkflowTest {

    private fun workflow(): String {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile
        val f = File(d, ".github/workflows/publish-release.yml")
        assertTrue("publish-release.yml is missing", f.exists())
        return f.readText()
    }

    @Test
    fun theBaseIsMovedToTheApkBeforeTheTagIsMade() {
        val text = workflow()
        val move = text.indexOf("The base follows the release, where the tag is made")
        val check = text.indexOf("The published APK and ota/ota.json must agree")
        val publish = text.indexOf("Hash and publish release")
        assertTrue("the step that moves the base is gone", move > 0)
        assertTrue("the check on the base is gone", check > 0)
        assertTrue("the release is created before the base is moved", publish > 0)
        assertTrue("the base is moved after the check it must satisfy", move < check)
        assertTrue("the tag is made before the base is moved", move < publish)
        /* The move has to read the number off the APK itself, and commit what it wrote. */
        val step = text.substring(move, check)
        assertTrue("the step does not read the APK's versionCode", step.contains("dump badging"))
        assertTrue("the step does not write ota/ota.json", step.contains("ota/ota.json"))
        assertTrue("the step does not commit the new base", step.contains("git commit"))
        assertTrue("the step does not push the new base", step.contains("git push"))
    }

    @Test
    fun aBuildForAPhoneToTryIsPublishedAsAPreRelease() {
        /* The APK has to be downloadable without a GitHub login (artifacts need one), and a build
           nobody has installed yet must not become the latest release: 1284 stays latest until the
           person testing 1287 says it is the one. */
        val text = workflow()
        val publish = text.substring(text.indexOf("Hash and publish release"))
        assertTrue("the release is created without --prerelease", publish.contains("--prerelease"))
        assertTrue("the release would take over the latest tag", publish.contains("--latest=false"))
        assertTrue("the flag is not driven by an input", text.contains("prerelease:"))
        assertTrue("the pre-release default is not true", Regex("prerelease:[\\s\\S]{0,200}?default: 'true'").containsMatchIn(text))
    }

    @Test
    fun theJobHasTheRepositoryBeforeItReadsTheBase() {
        /* ota/ota.json lives in the repo, and the job used to download only the artifact: the check
           read a file that was not there and the release stopped on FileNotFoundError. */
        val text = workflow()
        val checkout = text.indexOf("actions/checkout@v4")
        val base = text.indexOf("The base follows the release")
        assertTrue("the publish job never checks the repository out", checkout > 0)
        assertTrue("the base is read before the repository is checked out", checkout < base)
    }
}
