package com.builder.htmlapp.pkg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

/**
 * مدير الحزم: الترتيب، والموافقة، والسجل.
 *
 * التست بيشتغل بواجهات في الذاكرة (مفيش قرص ولا نت)، فبيثبت الترتيب نفسه: توقيع قبل توافق،
 * وتوافق قبل موافقة، وموافقة قبل أي تنفيذ — وإن كل محاولة بتتكتب في السجل، نجحت أو فشلت.
 */
class PkgManagerTest {

    private val appPerms = listOf("android.permission.INTERNET")

    /* مفتاح حقيقي للتست: التوقيع بيتحسب هنا، فالترتيب اللي بنقيسه (توقيع قبل توافق) حقيقي
       مش مزوّر بمفتاح فاضي. */
    private val kp = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
    private val pub: String = Base64.getEncoder().encodeToString(kp.public.encoded)

    private fun ctx(platform: Int = 1500, installed: Map<String, Int> = emptyMap()) =
        PkgCompat.Context(platform, appPerms, installed)

    /** بينفّذ أو يرفض، وبيسجّل إنه اتنادى ولا لأ. */
    private class FakeInstaller(
        val step: PkgManager.Step = PkgManager.Step.Ok,
        val throwOn: Boolean = false,
    ) : PkgManager.Installer {
        var installs = 0
        var removes = 0
        var rollbacks = 0
        var lastManifest: PkgManifest? = null
        var lastConfirmed = false
        override fun install(manifest: PkgManifest, confirmed: Boolean): PkgManager.Step {
            installs++
            lastManifest = manifest
            lastConfirmed = confirmed
            if (throwOn) throw IllegalStateException("boom")
            return step
        }
        override fun remove(id: String): PkgManager.Step {
            removes++
            if (throwOn) throw IllegalStateException("boom")
            return step
        }
        override fun rollback(id: String): PkgManager.Step {
            rollbacks++
            if (throwOn) throw IllegalStateException("boom")
            return step
        }
    }

    private class FakeLog : PkgManager.ChangeLog {
        val lines = ArrayList<String>()
        override fun append(line: String) { lines.add(line) }
    }

    private fun body(id: String, version: Int, minPlatform: Int) = buildString {
        appendLine("format 1")
        appendLine("id " + id)
        appendLine("type " + id.substringBefore('.'))
        appendLine("version " + version)
        appendLine("min_platform " + minPlatform)
        appendLine("file theme.json 100 " + "a".repeat(64))
    }

    private fun manifestText(
        id: String = "design.orbit",
        version: Int = 2,
        minPlatform: Int = 1400,
    ): String {
        val b = body(id, version, minPlatform)
        val s = Signature.getInstance("SHA256withECDSA")
        s.initSign(kp.private)
        s.update(b.toByteArray(Charsets.UTF_8))
        return b + "signature " + Base64.getEncoder().encodeToString(s.sign()) + "\n"
    }

    private fun managerWith(step: PkgManager.Step = PkgManager.Step.Ok, throwOn: Boolean = false): Triple<PkgManager.Installer, FakeLog, FakeInstaller> {
        val inst = FakeInstaller(step, throwOn)
        return Triple(inst, FakeLog(), inst)
    }

    @Test
    fun aGoodPackageReachesTheInstallerWithConfirmation() {
        val (installer, log, fake) = managerWith()
        val step = PkgManager.install(manifestText(), ctx(), pub, confirmed = true, installer = installer, log = log, now = 1000L)
        assertEquals(PkgManager.Step.Ok, step)
        assertEquals(1, fake.installs)
        assertTrue("التثبيت لازم يكون بموافقة", fake.lastConfirmed)
        assertEquals("design.orbit", fake.lastManifest?.id)
        assertEquals(1, log.lines.size)
        assertTrue(log.lines[0], log.lines[0].contains("install design.orbit v2 ok"))
    }

    @Test
    fun withoutAConfirmationNothingIsInstalledButItIsLogged() {
        val (installer, log, fake) = managerWith()
        val step = PkgManager.install(manifestText(), ctx(), pub, confirmed = false, installer = installer, log = log, now = 1000L)
        assertTrue(step is PkgManager.Step.Refused)
        assertEquals(0, fake.installs)
        assertEquals(1, log.lines.size)
        assertTrue(log.lines[0].contains("rejected"))
        assertTrue(log.lines[0].contains("موافقة"))
    }

    @Test
    fun aBrokenManifestNeverReachesTheInstaller() {
        val (installer, log, fake) = managerWith()
        val step = PkgManager.install("مش بيان", ctx(), pub, confirmed = true, installer = installer, log = log, now = 1000L)
        assertTrue(step is PkgManager.Step.Refused)
        assertEquals(0, fake.installs)
        assertTrue(log.lines[0].contains("البيان"))
    }

    @Test
    fun aBadSignatureNeverReachesTheInstaller() {
        val (installer, log, fake) = managerWith()
        val tampered = manifestText().replace("version 2", "version 7")
        val step = PkgManager.install(tampered, ctx(), pub, true, installer, log, 1000L)
        assertTrue(step is PkgManager.Step.Refused)
        assertEquals(0, fake.installs)
        assertTrue(log.lines[0].contains("التوقيع"))
    }

    @Test
    fun aPackageForANewerAppNeverReachesTheInstaller() {
        val (installer, log, fake) = managerWith()
        val step = PkgManager.install(manifestText(minPlatform = 9000), ctx(platform = 1500), pub, true, installer, log, 1000L)
        assertTrue(step is PkgManager.Step.Refused)
        assertEquals(0, fake.installs)
        assertTrue(log.lines[0].contains("9000"))
    }

    @Test
    fun theSameVersionInstalledNeverReachesTheInstaller() {
        val (installer, log, fake) = managerWith()
        val step = PkgManager.install(manifestText(version = 2), ctx(installed = mapOf("design.orbit" to 2)), pub, true, installer, log, 1000L)
        assertTrue(step is PkgManager.Step.Refused)
        assertEquals(0, fake.installs)
        assertTrue(log.lines[0].contains("متسطّبة بالفعل"))
    }

    @Test
    fun aRefusalFromTheInstallerIsLoggedAsRefused() {
        val (installer, log, fake) = managerWith(PkgManager.Step.Refused("مفيش مساحة"))
        val step = PkgManager.install(manifestText(), ctx(), pub, true, installer, log, 1000L)
        assertTrue(step is PkgManager.Step.Refused)
        assertEquals(1, fake.installs)
        assertTrue(log.lines[0].contains("rejected: مفيش مساحة"))
    }

    @Test
    fun aCrashInsideTheInstallerBecomesAFailedStepNotACrash() {
        val (installer, log, fake) = managerWith(throwOn = true)
        val step = PkgManager.install(manifestText(), ctx(), pub, true, installer, log, 1000L)
        assertTrue(step is PkgManager.Step.Failed)
        assertEquals(1, log.lines.size)
        assertTrue(log.lines[0].contains("failed"))
    }

    @Test
    fun removeAndRollbackAreLogged() {
        val (installer, log, fake) = managerWith()
        assertEquals(PkgManager.Step.Ok, PkgManager.remove("design.orbit", installer, log, 1000L))
        assertEquals(PkgManager.Step.Ok, PkgManager.rollback("design.orbit", installer, log, 1000L))
        assertEquals(1, fake.removes)
        assertEquals(1, fake.rollbacks)
        assertTrue(log.lines[0].contains("remove design.orbit"))
        assertTrue(log.lines[1].contains("rollback design.orbit"))
    }

    @Test
    fun aBadIdIsRefusedBeforeTouchingAnything() {
        val (installer, log, fake) = managerWith()
        assertTrue(PkgManager.remove("orbit", installer, log, 1000L) is PkgManager.Step.Refused)
        assertTrue(PkgManager.rollback("", installer, log, 1000L) is PkgManager.Step.Refused)
        assertEquals(0, fake.removes)
        assertEquals(0, fake.rollbacks)
    }

    @Test
    fun theLogLineIsOneLineWithTimeActionIdVersionAndOutcome() {
        val l = PkgManager.line(0L, "install", "design.orbit", 3, PkgManager.Step.Ok)
        assertEquals("1970-01-01T00:00:00Z install design.orbit v3 ok", l)
        val rejected = PkgManager.line(0L, "install", "design.orbit", 0, PkgManager.Step.Refused("سبب"))
        assertTrue(rejected.endsWith("rejected: سبب"))
        assertTrue("سطر واحد بس", !rejected.contains("\n"))
    }

    @Test
    fun theFolderNameIsDerivedFromTheIdWithoutDots() {
        assertEquals("design_orbit_night", PkgManager.dirName("design.orbit-night"))
        assertTrue(PkgManager.dirName("design.orbit").all { it.isLetterOrDigit() || it == '_' })
    }
}
