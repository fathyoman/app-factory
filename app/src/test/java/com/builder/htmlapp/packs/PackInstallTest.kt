package com.builder.htmlapp.packs

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * قواعد التثبيت اللي مينفعش تتكسر:
 *  - من غير دوسة مفيش تنزيل ولا كتابة.
 *  - التعريف الغلط بيترفض قبل أي بايت.
 *  - الرفض أو الفشل بيسيب اللي كان مثبت زي ما هو (مفيش نص-تثبيت).
 *  - الحجم والبصمة بيتحسبوا على الملف اللي على الجهاز، مش على كلام اللي نزّل.
 *  - نفس الحزمة مرتين = مفيش تنزيل تاني.
 */
class PackInstallTest {

    private fun tmp(): File = Files.createTempDirectory("packs").toFile()

    private fun spec(url: String = "https://packs.example.org/a.zip"): PackSpec = PackSpec(
        id = "sample_pack", titleAr = "حزمة تجربة", host = "packs.example.org",
        url = url, sizeBytes = 4L, sha256 = "88d4266fd4e6338d13b845fcf289579d209c897823b9217da3e161936f031589",
        minNative = 1317, version = 1,
    )

    /** نفس البايتات اللي بصمتها في [spec]: "abcd". */
    private fun fetchWriting(bytes: ByteArray = "abcd".toByteArray()) =
        { _: String, dest: File, _: Long, _: String, _: (Long) -> Unit ->
            dest.writeBytes(bytes)
            PackInstall.Fetch.Ok
        }

    @Test fun withoutATapNothingIsDownloaded() {
        val dir = tmp()
        var called = false
        val r = PackInstall.install(spec(), dir, confirmed = false, freeBytes = { Long.MAX_VALUE },
            fetch = { _, _, _, _, _ -> called = true; PackInstall.Fetch.Ok })
        assertTrue(r is PackInstall.Result.Refused)
        assertFalse("اتنزّل بايت من غير موافقة", called)
        assertFalse(File(dir, PackInstall.STAMP).exists())
    }

    @Test fun aBadSpecIsRefusedBeforeTheNetwork() {
        val r = PackInstall.install(spec(url = "http://packs.example.org/a.zip"), tmp(),
            confirmed = true, freeBytes = { Long.MAX_VALUE },
            fetch = { _, _, _, _, _ -> PackInstall.Fetch.Ok })
        assertTrue(r is PackInstall.Result.Refused)
        assertTrue((r as PackInstall.Result.Refused).why.contains("https"))
    }

    @Test fun aGoodInstallWritesTheFileAndTheStamp() {
        val dir = tmp()
        val r = PackInstall.install(spec(), dir, confirmed = true, freeBytes = { Long.MAX_VALUE },
            fetch = fetchWriting())
        assertTrue(r is PackInstall.Result.Installed)
        assertTrue(PackInstall.file(dir, "sample_pack").isFile)
        val st = PackInstall.stamp(dir)
        assertEquals("sample_pack", st?.id)
        assertEquals(1, st?.version)
        assertEquals(spec().sha256, st?.sha256)
        assertFalse("الـ.part فضل على الجهاز", File(dir, "sample_pack.pack.part").exists())
    }

    @Test fun aWrongHashLeavesTheOldInstallAlone() {
        val dir = tmp()
        assertTrue(PackInstall.install(spec(), dir, true, { Long.MAX_VALUE }, fetchWriting())
            is PackInstall.Result.Installed)
        val before = PackInstall.file(dir, "sample_pack").readBytes()

        val bad = spec().copy(version = 2, sha256 = "0".repeat(64))
        val r = PackInstall.install(bad, dir, true, { Long.MAX_VALUE },
            { _, dest, _, _, _ -> dest.writeBytes("wxyz".toByteArray()); PackInstall.Fetch.Ok })
        assertTrue(r is PackInstall.Result.Failed)
        assertEquals("الملف القديم اتغيّر بعد فشل التحقق", String(before), String(PackInstall.file(dir, "sample_pack").readBytes()))
        assertEquals("الختم اتغيّر بعد فشل التحقق", 1, PackInstall.stamp(dir)?.version)
        assertFalse("ملف فاشل اتحوّل لاسم الحزمة", File(dir, "sample_pack.pack.part").exists())
    }

    @Test fun aRefusedFetchWritesNothing() {
        val dir = tmp()
        val r = PackInstall.install(spec(), dir, true, { Long.MAX_VALUE },
            { _, _, _, _, _ -> PackInstall.Fetch.Refused("مساحة مش كفاية") })
        assertTrue(r is PackInstall.Result.Refused)
        assertNull(PackInstall.stamp(dir))
        assertFalse(PackInstall.file(dir, "sample_pack").exists())
    }

    @Test fun installingTheSamePackAgainDoesNotDownload() {
        val dir = tmp()
        assertTrue(PackInstall.install(spec(), dir, true, { Long.MAX_VALUE }, fetchWriting())
            is PackInstall.Result.Installed)
        var called = false
        val r = PackInstall.install(spec(), dir, true, { Long.MAX_VALUE },
            { _, _, _, _, _ -> called = true; PackInstall.Fetch.Ok })
        assertTrue(r is PackInstall.Result.AlreadyInstalled)
        assertFalse("نزّل تاني حزمة موجودة", called)
    }

    @Test fun aSecondInstallWhileOneRunsIsRefused() {
        val dir = tmp()
        val held = PackLocks.acquire("sample_pack")
        val r = PackInstall.install(spec(), dir, true, { Long.MAX_VALUE }, fetchWriting())
        assertTrue(r is PackInstall.Result.Refused)
        held?.close()
        assertTrue(PackInstall.install(spec(), dir, true, { Long.MAX_VALUE }, fetchWriting())
            is PackInstall.Result.Installed)
    }

    @Test fun aCorruptStampCountsAsNoInstall() {
        val dir = tmp()
        File(dir, PackInstall.STAMP).writeText("id=sample_pack\nversion=not-a-number\n")
        assertNull(PackInstall.stamp(dir))
    }
}
