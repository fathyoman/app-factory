package com.builder.htmlapp.packs

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * قواعد التثبيت اللي مينفعش تتكسر:
 *  - من غير دوسة مفيش تنزيل ولا كتابة.
 *  - التعريف الغلط بيترفض قبل أي بايت.
 *  - الرفض أو الفشل بيسيب اللي كان مثبت زي ما هو (مفيش نص-تثبيت).
 *  - الحجم والبصمة بيتحسبوا على الملف اللي على الجهاز، مش على كلام اللي نزّل.
 *  - الحزمة متعددة الملفات بتتفعّل مرة واحدة بعد ما كل ملف يتحقق.
 *  - القراءة من جوه الكود بترجع المحتوى بعد ما تتأكد من البصمة.
 *
 * الاختبار الأخير end-to-end على JVM: ملفات مصنوعة، سيرفر HTTP على 127.0.0.1، قياس الحجم
 * والبصمة، تنزيل حقيقي، تفعيل، ختم، وقراءة. **مش** تشغيل على تليفون.
 */
class PackInstallTest {

    private fun tmp(): File = Files.createTempDirectory("packs").toFile()

    private fun sha(text: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest(text.toByteArray()).joinToString("") { b -> String.format("%02x", b) }
    }

    private fun file(name: String, text: String, host: String = "packs.example.org") =
        PackFile(name, "https://" + host + "/" + name, text.toByteArray().size.toLong(), sha(text))

    private fun spec(vararg files: PackFile, version: Int = 1) = PackSpec(
        id = "sample_pack", titleAr = "حزمة تجربة", host = "packs.example.org",
        files = files.toList(), minNative = 1317, version = version,
    )

    /** اللي بينزّل في الاختبارات: بيكتب المحتوى المطلوب في الملف ويعتبره تمام. */
    private fun writing(vararg bodies: Pair<String, String>) =
        { url: String, dest: File, _: Long, _: String, _: (Long) -> Unit ->
            val name = url.substringAfterLast('/')
            val body = bodies.firstOrNull { it.first == name }?.second
            if (body == null) PackInstall.Fetch.Failed("مفيش محتوى للاختبار: " + name)
            else { dest.writeText(body); PackInstall.Fetch.Ok }
        }

    @Test fun withoutATapNothingIsDownloaded() {
        val dir = tmp()
        var called = false
        val r = PackInstall.install(spec(file("a.txt", "abcd")), dir, confirmed = false,
            freeBytes = { Long.MAX_VALUE },
            fetch = { _, _, _, _, _ -> called = true; PackInstall.Fetch.Ok })
        assertTrue(r is PackInstall.Result.Refused)
        assertFalse("اتنزّل بايت من غير موافقة", called)
        assertFalse(PackInstall.dir(dir, "sample_pack").exists())
    }

    @Test fun aBadSpecIsRefusedBeforeTheNetwork() {
        val bad = PackFile("a.txt", "http://packs.example.org/a.txt", 4L, sha("abcd"))
        val r = PackInstall.install(spec(bad), tmp(), confirmed = true, freeBytes = { Long.MAX_VALUE },
            fetch = { _, _, _, _, _ -> PackInstall.Fetch.Ok })
        assertTrue(r is PackInstall.Result.Refused)
        assertTrue((r as PackInstall.Result.Refused).why.contains("https"))
    }

    @Test fun aMultiFileInstallActivatesOnceAndStampsEveryFile() {
        val dir = tmp()
        val r = PackInstall.install(
            spec(file("a.txt", "abcd"), file("b.txt", "efgh"), file("c.txt", "ijkl")),
            dir, true, { Long.MAX_VALUE }, writing("a.txt" to "abcd", "b.txt" to "efgh", "c.txt" to "ijkl"))
        assertTrue(r is PackInstall.Result.Installed)
        val target = PackInstall.dir(dir, "sample_pack")
        assertTrue(target.isDirectory)
        assertFalse("مجلد التجهيز فضل", File(dir, "sample_pack.staging").exists())
        val st = PackInstall.stamp(target)
        assertEquals(3, st?.files?.size)
        assertEquals(1, st?.version)
        assertEquals(mapOf("a.txt" to "abcd", "b.txt" to "efgh", "c.txt" to "ijkl"),
            PackInstall.contents(target, "sample_pack"))
    }

    @Test fun oneBadFileLeavesTheWholePackOut() {
        val dir = tmp()
        val bad = PackFile("b.txt", "https://packs.example.org/b.txt", 4L, sha("zzzz"))
        val r = PackInstall.install(spec(file("a.txt", "abcd"), bad), dir, true, { Long.MAX_VALUE },
            writing("a.txt" to "abcd", "b.txt" to "efgh"))
        assertTrue(r is PackInstall.Result.Failed)
        assertFalse("الحزمة اتحطت وفيها ملف بصمته غلط", PackInstall.dir(dir, "sample_pack").exists())
        assertFalse(File(dir, "sample_pack.staging").exists())
    }

    @Test fun aFailedUpgradeLeavesTheOldPackReadable() {
        val dir = tmp()
        val v1 = spec(file("a.txt", "abcd"), file("b.txt", "efgh"))
        assertTrue(PackInstall.install(v1, dir, true, { Long.MAX_VALUE },
            writing("a.txt" to "abcd", "b.txt" to "efgh")) is PackInstall.Result.Installed)
        val before = PackInstall.contents(PackInstall.dir(dir, "sample_pack"), "sample_pack")
        assertNotNull(before)

        // ترقية: الملف التاني بينزل نص-نص وبعدين التنزيل يفشل.
        val v2 = spec(file("a.txt", "wxyz"), file("b.txt", "qrst"), version = 2)
        val r = PackInstall.install(v2, dir, true, { Long.MAX_VALUE },
            { url, dest, _, _, _ ->
                val name = url.substringAfterLast('/')
                if (name == "a.txt") { dest.writeText("wxyz"); PackInstall.Fetch.Ok }
                else { dest.writeText("qr"); PackInstall.Fetch.Failed("الاتصال قطع في النص") }
            })
        assertTrue(r is PackInstall.Result.Failed)
        assertEquals("الحزمة القديمة اتغيّرت بعد فشل الترقية", before,
            PackInstall.contents(PackInstall.dir(dir, "sample_pack"), "sample_pack"))
        assertEquals("الختم اتغيّر بعد فشل الترقية", 1, PackInstall.stamp(PackInstall.dir(dir, "sample_pack"))?.version)
        assertFalse(File(dir, "sample_pack.staging").exists())
        assertFalse("نسخة قديمة اتسابت", File(dir, "sample_pack.old").exists())
    }

    @Test fun installingTheSamePackAgainDoesNotDownload() {
        val dir = tmp()
        val s = spec(file("a.txt", "abcd"))
        assertTrue(PackInstall.install(s, dir, true, { Long.MAX_VALUE }, writing("a.txt" to "abcd"))
            is PackInstall.Result.Installed)
        var called = false
        val r = PackInstall.install(s, dir, true, { Long.MAX_VALUE },
            { _, _, _, _, _ -> called = true; PackInstall.Fetch.Ok })
        assertTrue(r is PackInstall.Result.AlreadyInstalled)
        assertFalse("نزّل تاني حزمة موجودة", called)
    }

    @Test fun aTamperedFileIsNotReadable() {
        val dir = tmp()
        assertTrue(PackInstall.install(spec(file("a.txt", "abcd")), dir, true, { Long.MAX_VALUE },
            writing("a.txt" to "abcd")) is PackInstall.Result.Installed)
        val target = PackInstall.dir(dir, "sample_pack")
        File(target, "a.txt").writeText("xxxx")
        assertNull("ملف متغيّر بعد التثبيت اتقرا", PackInstall.contents(target, "sample_pack"))
    }

    @Test fun aSecondInstallWhileOneRunsIsRefused() {
        val dir = tmp()
        val held = PackLocks.acquire("sample_pack")
        val r = PackInstall.install(spec(file("a.txt", "abcd")), dir, true, { Long.MAX_VALUE },
            writing("a.txt" to "abcd"))
        assertTrue(r is PackInstall.Result.Refused)
        held?.close()
        assertTrue(PackInstall.install(spec(file("a.txt", "abcd")), dir, true, { Long.MAX_VALUE },
            writing("a.txt" to "abcd")) is PackInstall.Result.Installed)
    }

    @Test fun aCorruptStampCountsAsNoInstall() {
        val dir = tmp()
        val target = PackInstall.dir(dir, "sample_pack")
        target.mkdirs()
        File(target, PackInstall.STAMP).writeText("id=sample_pack\nversion=not-a-number\n")
        assertNull(PackInstall.stamp(target))
    }

    @Test fun endToEndMultiFilePackOverLocalHttp() {
        /* بيانات كتب **مصنوعة**: مفيش أي كتاب حقيقي، ومفيش أي رابط تنزيل حقيقي. */
        val books = linkedMapOf(
            "book_a.txt" to "صفحة تجريبية أ\nسطر تاني\n",
            "book_b.txt" to "صفحة تجريبية ب\n",
            "book_c.txt" to "صفحة تجريبية ج\nسطر كمان\n",
        )
        val source = tmp()
        books.forEach { (name, text) -> File(source, name).writeText(text) }

        /* القياس: الحجم والبصمة بيتقاسوا على الملفات اللي على القرص، مش مكتوبين بالإيد. */
        val files = books.keys.map { name ->
            val f = File(source, name)
            PackFile(name, "https://packs.example.org/" + name, f.length(), PackInstall.sha256(f)!!)
        }
        val pack = PackSpec("books_demo", "كتب تجريبية", "packs.example.org", files, 1317, 1)
        assertNull(PackCatalog.problem(pack))

        /* المصدر المحلي: سيرفر HTTP على 127.0.0.1 بس. */
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val name = ex.requestURI.path.trimStart('/')
            val f = File(source, name)
            if (f.isFile) {
                val bytes = f.readBytes()
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            } else {
                ex.sendResponseHeaders(404, -1)
                ex.close()
            }
        }
        server.start()
        try {
            val port = server.address.port
            val dir = tmp()
            /* التنزيل بيمشي HTTP حقيقي، بس على السيرفر المحلي. الرابط في التعريف بيفضل https
               لأن قاعدة الإنتاج بترفض أي مصدر غير https، والـfetch هو اللي بيربط الاتنين. */
            val r = PackInstall.install(pack, dir, true, { Long.MAX_VALUE },
                { url, dest, _, _, _ ->
                    val name = url.substringAfterLast('/')
                    val got = java.net.URL("http://127.0.0.1:" + port + "/" + name)
                        .openConnection().getInputStream()
                    got.use { input -> dest.outputStream().use { out -> input.copyTo(out) } }
                    PackInstall.Fetch.Ok
                })
            assertTrue("التثبيت فشل: " + r, r is PackInstall.Result.Installed)
            val target = PackInstall.dir(dir, "books_demo")
            /* القراءة من جوه الكود: بترجع المحتوى بعد التأكد من البصمة. */
            val read = PackInstall.contents(target, "books_demo")
            assertNotNull(read)
            assertEquals(books, read)
            assertEquals(3, PackInstall.stamp(target)?.files?.size)
        } finally {
            server.stop(0)
        }
    }
}
