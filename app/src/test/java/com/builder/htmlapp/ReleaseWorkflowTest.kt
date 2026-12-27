package com.builder.htmlapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * The bundle's base belongs to the bundle build, and to nothing else.
 *
 * This file used to guard the opposite design: build-native.yml wrote the base from its own run
 * number, publish-release.yml moved it again to the versionCode of the APK it was publishing, and
 * build-nova-web.yml computed a third number for the bundle. Three jobs writing one number is how the
 * manifest ended up pointing at a page the shell throws away (base 1327 against a bundle stamped
 * 1326, 24 December). Now the bundle build is the only writer, and these checks fail if that ever
 * comes back: nothing outside build-nova-web.yml may assign `base`, the release may only judge the
 * pointer, and the pointer has to match the bundle that is actually in the repository.
 */
class ReleaseWorkflowTest {

    private fun root(): File {
        var d = File("").absoluteFile
        while (d.parentFile != null && !File(d, "gradle.properties").exists()) d = d.parentFile!!
        return d
    }

    private fun workflow(name: String = "publish-release.yml"): String {
        val f = File(root(), ".github/workflows/" + name)
        assertTrue(name + " is missing", f.exists())
        return f.readText()
    }

    @Test
    fun theReleaseJudgesThePointerInsteadOfMovingIt() {
        val text = workflow()
        val check = text.indexOf("The base belongs to the bundle, and must agree with it")
        val publish = text.indexOf("Hash and publish release")
        assertTrue("the step that judges the pointer is gone", check > 0)
        assertTrue("the release is created before the pointer is judged", publish > check)
        /* The judgement reads the stamp out of the bundle path the manifest carries, and stops the
           release when the two disagree. It writes nothing: no commit, no push. */
        /* The step ends where the next one starts: the guardian reseal after it does commit, and
           that is the reseal recording itself, not the base moving. */
        val next = text.indexOf("\n      - name:", check + 1)
        val step = text.substring(check, if (next > check) next else publish)
        assertTrue("the step does not read the bundle path", step.contains("bundle"))
        assertTrue("the step does not compare the base with the bundle stamp", step.contains("stamp") && step.contains("FATAL"))
        assertTrue("the step still writes ota/ota.json", !Regex("""\[\s*['"]base['"]\s*\]\s*=""").containsMatchIn(step))
        assertTrue("the step still commits the base", !step.contains("git commit"))
        assertTrue("the step still pushes the base", !step.contains("git push"))
    }

    @Test
    fun onlyTheBundleBuildWritesTheBase() {
        /* The fault of 24 December in one sentence: three workflows computed base and each wrote its
           own. This refuses any workflow other than the bundle build that assigns it. A workflow may
           read base (the release prints it, the APK build logs it); writing it is the line. */
        val dir = File(root(), ".github/workflows")
        val files = dir.listFiles()?.filter { it.name.endsWith(".yml") || it.name.endsWith(".yaml") } ?: emptyList()
        assertTrue("no workflows found in " + dir, files.isNotEmpty())
        val write = Regex("""\[\s*['"]base['"]\s*\]\s*=""")
        val writers = files.filter { write.containsMatchIn(it.readText()) }.map { it.name }.sorted()
        assertEquals(
            "base may only be written by the bundle build; these workflows write it too: " + writers,
            listOf("build-nova-web.yml"), writers
        )
    }

    @Test
    fun theManifestPointsAtABundleThatExistsAndCarriesItsStamp() {
        val json = File(root(), "ota/ota.json").readText()
        val base = Regex("\"base\"\\s*:\\s*(\\d+)").find(json)?.groupValues?.get(1)?.toInt()
        val path = Regex("\"path\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.get(1)
        val size = Regex("\"size\"\\s*:\\s*(\\d+)").find(json)?.groupValues?.get(1)?.toLong()
        val sha = Regex("\"sha256\"\\s*:\\s*\"([0-9a-f]{64})\"").find(json)?.groupValues?.get(1)
        assertTrue("ota/ota.json has no base", base != null)
        assertTrue("ota/ota.json points at no bundle", path != null)
        assertTrue("ota/ota.json has no bundle size", size != null)
        assertTrue("ota/ota.json has no bundle sha256", sha != null)
        val zip = File(root(), path!!)
        assertTrue("the bundle ota/ota.json points at is missing: " + path, zip.exists())
        assertEquals("the published size and the file disagree", size!!.toLong(), zip.length())
        val digest = MessageDigest.getInstance("SHA-256").digest(zip.readBytes()).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals("the published sha256 and the file disagree", sha, digest)
        val stamp = Regex("-b(\\d+)\\.zip$").find(path)?.groupValues?.get(1)?.toInt()
        assertTrue("the bundle path carries no -b<stamp>: " + path, stamp != null)
        assertEquals(
            "base " + base + " is not the stamp " + stamp + " of the bundle it points at (" + path + ")",
            stamp, base
        )
    }

    @Test
    fun everyReleaseGoesLiveWhenItIsPublished() {
        /* القاعدة (٢٧ ديسمبر، طلب فتحي): أي نسخة تنزل تبقى هي الشغالة على طول.
           nova-1372 اتنشرت prerelease، والصفحة بترفض أي prerelease، فالتطبيق قال لفتحي
           «إنت على أحدث نسخة (1370)» و1372 منشورة وموجودة. الافتراضي بقى نسخة كاملة
           ومعلّمة latest، والـprerelease بقى اختيار صريح مش الافتراضي. */
        val text = workflow()
        val publish = text.substring(text.indexOf("Hash and publish release"))
        assertTrue("the default publish path does not mark the release as latest", publish.contains("FLAGS=\"--latest\""))
        assertTrue("the pre-release input is gone", text.contains("prerelease:"))
        assertTrue(
            "the pre-release default is still true: a published build would sit waiting for someone to promote it",
            !Regex("prerelease:[\\s\\S]{0,400}?default: 'true'").containsMatchIn(text)
        )
        assertTrue(
            "the pre-release default is not false",
            Regex("prerelease:[\\s\\S]{0,400}?default: 'false'").containsMatchIn(text)
        )
        /* المسار الصريح لسه موجود: حد عايز نسخة تجريبية بإيده يقدر. بس مش الافتراضي. */
        assertTrue("the explicit pre-release path is gone", publish.contains("--prerelease") && publish.contains("--latest=false"))
        assertTrue("the pre-release flags are not gated on the input", publish.contains("inputs.prerelease"))
    }

    @Test
    fun theJobHasTheRepositoryBeforeItReadsTheBase() {
        /* ota/ota.json lives in the repo, and the job used to download only the artifact: the check
           read a file that was not there and the release stopped on FileNotFoundError. */
        val text = workflow()
        val checkout = text.indexOf("actions/checkout@v4")
        val base = text.indexOf("The base belongs to the bundle")
        assertTrue("the publish job never checks the repository out", checkout > 0)
        assertTrue("the base is read before the repository is checked out", base > 0 && checkout < base)
    }
}
