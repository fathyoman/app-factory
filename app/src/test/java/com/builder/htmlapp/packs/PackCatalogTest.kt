package com.builder.htmlapp.packs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** التعريف بيتفحص قبل أي تنزيل: مضيف، رابط، بصمة، حجم، نسخ. */
class PackCatalogTest {

    private val goodFile = PackFile(
        name = "a.txt", url = "https://packs.example.org/a.txt", sizeBytes = 1024L,
        sha256 = "88d4266fd4e6338d13b845fcf289579d209c897823b9217da3e161936f031589",
    )

    private val good = PackSpec(
        id = "sample_pack", titleAr = "حزمة تجربة", host = "packs.example.org",
        files = listOf(goodFile), minNative = 1317, version = 3,
    )

    @Test fun aCompleteDefinitionPasses() {
        assertNull(PackCatalog.problem(good))
    }

    @Test fun everyBrokenFieldHasItsOwnReason() {
        assertNotNull(PackCatalog.problem(good.copy(id = "Sample")))
        assertNotNull(PackCatalog.problem(good.copy(titleAr = " ")))
        assertNotNull(PackCatalog.problem(good.copy(host = "packs.example.org/x")))
        assertNotNull(PackCatalog.problem(good.copy(files = listOf(goodFile.copy(url = "https://elsewhere.example.org/a.txt")))))
        assertNotNull(PackCatalog.problem(good.copy(files = listOf(goodFile.copy(sha256 = "abc")))))
        assertNotNull(PackCatalog.problem(good.copy(files = listOf(goodFile.copy(sha256 = goodFile.sha256.uppercase())))))
        assertNotNull(PackCatalog.problem(good.copy(files = listOf(goodFile.copy(sizeBytes = 0)))))
        assertNotNull(PackCatalog.problem(good.copy(version = 0)))
        assertNotNull(PackCatalog.problem(good.copy(minNative = 0)))
        assertNotNull(PackCatalog.problem(good.copy(files = emptyList())))
        assertNotNull(PackCatalog.problem(good.copy(files = listOf(goodFile, goodFile))))
        assertNotNull(PackCatalog.problem(good.copy(files = listOf(goodFile.copy(name = "../x")))))
        assertNotNull(PackCatalog.problem(good.copy(files = listOf(goodFile.copy(name = "a/b.txt")))))
        assertNotNull(PackCatalog.problem(good.copy(
            files = List(PackCatalog.MAX_FILES + 1) { goodFile.copy(name = "f" + it + ".txt") })))
    }

    @Test fun lookupById() {
        val list = listOf(good)
        assertEquals("حزمة تجربة", PackCatalog.find("sample_pack", list)?.titleAr)
        assertNull(PackCatalog.find("other", list))
        assertNull(PackCatalog.firstProblem(list))
        assertEquals("BAD", PackCatalog.firstProblem(list + good.copy(id = "BAD"))?.first?.id)
    }
}
