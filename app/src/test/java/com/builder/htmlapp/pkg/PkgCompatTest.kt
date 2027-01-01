package com.builder.htmlapp.pkg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * محرك التوافق: كل قاعدة لوحدها، وكل الأسباب مع بعض.
 *
 * القاعدة اللي التست بيقيسها: حزمة مش متوافقة بتترفض **بسببها**، ولو فيها أكتر من سبب بيطلعوا
 * كلهم مرة واحدة — مش أول واحد بس.
 */
class PkgCompatTest {

    private val appPerms = listOf("android.permission.INTERNET", "android.permission.CAMERA")

    private fun manifest(
        id: String = "design.orbit",
        type: String = "design",
        version: Int = 3,
        minPlatform: Int = 1400,
        permissions: List<String> = emptyList(),
        deps: List<PkgDep> = emptyList(),
        bytes: Long = 512,
    ) = PkgManifest(
        format = 1,
        id = id,
        type = type,
        version = version,
        minPlatform = minPlatform,
        permissions = permissions,
        deps = deps,
        files = listOf(PkgFile("tokens.json", bytes, "0".repeat(64))),
        signature = "AAAA",
    )

    private fun ctx(
        platform: Int = 1500,
        installed: Map<String, Int> = emptyMap(),
        perms: List<String> = appPerms,
    ) = PkgCompat.Context(platform, perms, installed)

    private fun refused(d: PkgCompat.Decision): List<String> {
        assertTrue("اتقبلت وهي المفروض تترفض", d is PkgCompat.Decision.Refused)
        return (d as PkgCompat.Decision.Refused).reasons
    }

    @Test
    fun aCleanPackageIsAllowed() {
        val d = PkgCompat.check(manifest(permissions = listOf("android.permission.INTERNET")), PkgSign.Result.Ok, ctx())
        assertTrue(PkgCompat.describe(d), d is PkgCompat.Decision.Allowed)
    }

    @Test
    fun aBadSignatureRefusesEvenWhenEverythingElseFits() {
        val reasons = refused(PkgCompat.check(manifest(), PkgSign.Result.Bad("التوقيع مش مطابق"), ctx()))
        assertEquals(1, reasons.size)
        assertTrue(reasons[0].contains("التوقيع"))
    }

    @Test
    fun aPackageForANewerAppIsRefused() {
        val reasons = refused(PkgCompat.check(manifest(minPlatform = 1600), PkgSign.Result.Ok, ctx(platform = 1500)))
        assertTrue(reasons[0].contains("1600"))
        assertTrue(reasons[0].contains("1500"))
    }

    @Test
    fun anUnknownTypeIsRefused() {
        val m = manifest(id = "plugin.orbit", type = "plugin")
        val reasons = refused(PkgCompat.check(m, PkgSign.Result.Ok, ctx()))
        assertTrue(reasons.any { it.contains("نوع الحزمة مش مدعوم") })
    }

    @Test
    fun aPermissionTheAppDoesNotDeclareIsRefused() {
        val m = manifest(permissions = listOf("android.permission.READ_SMS"))
        val reasons = refused(PkgCompat.check(m, PkgSign.Result.Ok, ctx()))
        assertTrue(reasons[0].contains("READ_SMS"))
    }

    @Test
    fun aMissingDependencyIsRefused() {
        val m = manifest(deps = listOf(PkgDep("core.base", 2)))
        val reasons = refused(PkgCompat.check(m, PkgSign.Result.Ok, ctx()))
        assertTrue(reasons[0].contains("core.base"))
    }

    @Test
    fun anOldDependencyIsRefused() {
        val m = manifest(deps = listOf(PkgDep("core.base", 2)))
        val reasons = refused(PkgCompat.check(m, PkgSign.Result.Ok, ctx(installed = mapOf("core.base" to 1))))
        assertTrue(reasons[0].contains("نسخته 1"))
    }

    @Test
    fun aSatisfiedDependencyPasses() {
        val m = manifest(deps = listOf(PkgDep("core.base", 2)))
        val d = PkgCompat.check(m, PkgSign.Result.Ok, ctx(installed = mapOf("core.base" to 2)))
        assertTrue(PkgCompat.describe(d), d is PkgCompat.Decision.Allowed)
    }

    @Test
    fun installingTheSameVersionAgainIsRefused() {
        val reasons = refused(PkgCompat.check(manifest(version = 3), PkgSign.Result.Ok, ctx(installed = mapOf("design.orbit" to 3))))
        assertTrue(reasons[0].contains("متسطّبة بالفعل"))
    }

    @Test
    fun goingBackwardsNeedsAnExplicitRequest() {
        val reasons = refused(PkgCompat.check(manifest(version = 2), PkgSign.Result.Ok, ctx(installed = mapOf("design.orbit" to 5))))
        assertTrue(reasons[0].contains("الرجوع لورا"))
    }

    @Test
    fun upgradingOverAnOlderVersionIsFine() {
        val d = PkgCompat.check(manifest(version = 4), PkgSign.Result.Ok, ctx(installed = mapOf("design.orbit" to 3)))
        assertTrue(PkgCompat.describe(d), d is PkgCompat.Decision.Allowed)
    }

    @Test
    fun anOversizedPackageIsRefused() {
        val m = manifest(bytes = PkgCompat.MAX_TOTAL_BYTES + 1)
        val reasons = refused(PkgCompat.check(m, PkgSign.Result.Ok, ctx()))
        assertTrue(reasons[0].contains("حجم الحزمة"))
    }

    @Test
    fun everyProblemIsReportedAtOnce() {
        val m = manifest(
            minPlatform = 9999,
            permissions = listOf("android.permission.READ_SMS"),
            deps = listOf(PkgDep("core.base", 5)),
            version = 1,
        )
        val reasons = refused(PkgCompat.check(m, PkgSign.Result.Bad("بايظ"), ctx(platform = 1000, installed = mapOf("design.orbit" to 1))))
        // التوقيع + المنصة + الصلاحية + الاعتماد + نفس النسخة = ٥ أسباب
        assertEquals(reasons.joinToString(" · "), 5, reasons.size)
    }

    @Test
    fun theSentenceForTheOwnerIsOneLine() {
        assertTrue(PkgCompat.describe(PkgCompat.Decision.Allowed).contains("متوافقة"))
        val refused = PkgCompat.describe(PkgCompat.Decision.Refused(listOf("سبب أول", "سبب تاني")))
        assertTrue(refused.contains("سبب أول") && refused.contains("سبب تاني"))
        assertTrue("لازم تكون سطر واحد", !refused.contains("\n"))
    }
}
