package com.builder.htmlapp.packs

import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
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
 * الاختبار الأخير end-to-end على JVM: **ملفات SQLite حقيقية** بجدول كتب وبيانات مصنوعة، سيرفر HTTP
 * على 127.0.0.1، قياس الحجم والبصمة على الملفات الحقيقية، تنزيل، تفعيل، ختم، واستعلام SELECT فعلي. **مش** تشغيل على تليفون.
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
        assertFalse("مجلد التجهيز فضل", PackTrusted.stagingDir(File(PackInstall.dir(dir, "sample_pack"), "v1")).exists())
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
        assertFalse(PackTrusted.stagingDir(File(PackInstall.dir(dir, "sample_pack"), "v1")).exists())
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
        assertFalse(PackTrusted.stagingDir(File(PackInstall.dir(dir, "sample_pack"), "v1")).exists())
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
        val active = PackInstall.activeDir(target)
        assertNotNull(active)
        File(active, "a.txt").writeText("xxxx")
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
        val v1 = File(target, "v1")
        v1.mkdirs()
        File(target, PackInstall.POINTER).writeText("v1\n")
        File(v1, PackInstall.STAMP).writeText("id=sample_pack\nversion=not-a-number\n")
        assertNull(PackInstall.stamp(target))
    }

    /** بيعمل ملف SQLite حقيقي فيه جدول كتب وجدول فصول ببيانات مصنوعة. */
    private fun makeBookDb(
        file: File,
        books: List<Pair<String, String>>,
        chapters: List<Triple<Int, String, String>>,
    ) {
        java.sql.DriverManager.getConnection("jdbc:sqlite:" + file.absolutePath).use { c ->
            c.createStatement().use { st ->
                st.executeUpdate("CREATE TABLE books (id INTEGER PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL)")
                st.executeUpdate(
                    "CREATE TABLE chapters (id INTEGER PRIMARY KEY, book_id INTEGER NOT NULL, " +
                        "title TEXT NOT NULL, body TEXT NOT NULL)"
                )
            }
            c.prepareStatement("INSERT INTO books (id, title, body) VALUES (?, ?, ?)").use { ps ->
                books.forEachIndexed { i, row ->
                    ps.setInt(1, i + 1)
                    ps.setString(2, row.first)
                    ps.setString(3, row.second)
                    ps.executeUpdate()
                }
            }
            c.prepareStatement("INSERT INTO chapters (id, book_id, title, body) VALUES (?, ?, ?, ?)").use { ps ->
                chapters.forEachIndexed { i, row ->
                    ps.setInt(1, i + 1)
                    ps.setInt(2, row.first)
                    ps.setString(3, row.second)
                    ps.setString(4, row.third)
                    ps.executeUpdate()
                }
            }
        }
    }

    /** استعلام حقيقي على الكتب في الملف المثبت. */
    private fun readBooks(file: File): List<Pair<String, String>> =
        java.sql.DriverManager.getConnection("jdbc:sqlite:" + file.absolutePath).use { c ->
            c.createStatement().use { st ->
                st.executeQuery("SELECT title, body FROM books ORDER BY id").use { rs ->
                    val out = ArrayList<Pair<String, String>>()
                    while (rs.next()) out.add(rs.getString(1) to rs.getString(2))
                    out
                }
            }
        }

    /** استعلام حقيقي على الفصول في الملف المثبت، مرتبة بالـid. */
    private fun readChapters(file: File): List<Triple<Int, String, String>> =
        java.sql.DriverManager.getConnection("jdbc:sqlite:" + file.absolutePath).use { c ->
            c.createStatement().use { st ->
                st.executeQuery("SELECT book_id, title, body FROM chapters ORDER BY id").use { rs ->
                    val out = ArrayList<Triple<Int, String, String>>()
                    while (rs.next()) out.add(Triple(rs.getInt(1), rs.getString(2), rs.getString(3)))
                    out
                }
            }
        }

    @Test fun endToEndMultiFileSqlitePackOverLocalHttp() {
        /* بيانات كتب **مصنوعة**: مفيش أي كتاب حقيقي، ومفيش أي رابط تنزيل حقيقي.
           الملفات دي قواعد SQLite فعلية، فيها جدولين: books وchapters، والاستعلام عليهم حقيقي. */
        val books = linkedMapOf(
            "books_a.db" to listOf("مقدمة" to "صفحة تجريبية أ", "فصل أول" to "نص مصنوع أ٢"),
            "books_b.db" to listOf("مقدمة" to "صفحة تجريبية ب"),
            "books_c.db" to listOf("خاتمة" to "صفحة تجريبية ج", "ملحق" to "نص مصنوع ج٢"),
        )
        /* فصول مصنوعة، كل فصل مربوط بكتاب برقمه. */
        val chapters = linkedMapOf(
            "books_a.db" to listOf(
                Triple(1, "الباب الأول", "نص الفصل الأول"),
                Triple(2, "الباب التاني", "نص الفصل التاني"),
            ),
            "books_b.db" to listOf(Triple(1, "مدخل", "نص المدخل")),
            "books_c.db" to listOf(
                Triple(1, "خاتمة الكتاب", "نص الخاتمة"),
                Triple(2, "ملحق", "نص الملحق"),
            ),
        )
        val source = tmp()
        books.forEach { (name, rows) -> makeBookDb(File(source, name), rows, chapters.getValue(name)) }

        /* القياس على الملفات الحقيقية اللي على القرص، مش مكتوب بالإيد. */
        val files = books.keys.map { name ->
            val f = File(source, name)
            val m = PackTrusted.measure(f)
            assertNotNull("القياس الموثوق فشل على " + name, m)
            PackFile(name, "https://packs.example.org/" + name, m!!.size, m.sha256)
        }
        val pack = PackSpec("books_demo", "كتب تجريبية", "packs.example.org", files, 1317, 1)
        assertNull(PackCatalog.problem(pack))

        /* المصدر المحلي: سيرفر HTTP صغير على 127.0.0.1 بس.
           java.net.ServerSocket مش com.sun.net.httpserver — التاني مش موجود في كومبايل تستات أندرويد. */
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val serving = thread(isDaemon = true) {
            try {
                while (!server.isClosed) {
                    val socket = server.accept()
                    socket.use { s ->
                        val input = s.getInputStream().bufferedReader()
                        val requestLine = input.readLine() ?: ""
                        while (true) { val h = input.readLine() ?: break; if (h.isEmpty()) break }
                        val name = requestLine.split(' ').getOrNull(1)?.trimStart('/') ?: ""
                        val f = File(source, name)
                        val out = s.getOutputStream()
                        if (f.isFile) {
                            val bytes = f.readBytes()
                            out.write(("HTTP/1.1 200 OK\r\nContent-Length: " + bytes.size +
                                "\r\nConnection: close\r\n\r\n").toByteArray())
                            out.write(bytes)
                        } else {
                            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        }
                        out.flush()
                    }
                }
            } catch (e: Exception) {
                /* السيرفر بيتقفل في الآخر؛ الاستثناء هنا مش فشل تست. */
            }
        }
        try {
            val port = server.localPort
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
            val active = PackInstall.activeDir(target)
            assertNotNull("مفيش نسخة نشطة بعد التثبيت", active)

            /* القراءة من جوه الكود بعد التثبيت: بترجع المحتوى الموثّق بالبصمة. */
            assertNotNull(PackInstall.contents(target, "books_demo"))
            /* نفس الملفات المثبتة بتتقاس بالواجهة الموثوقة، والقياس لازم يطابق التعريف. */
            files.forEach { f ->
                val m = PackTrusted.measure(File(active, f.name))
                assertEquals("حجم " + f.name + " بعد التثبيت", f.sizeBytes, m?.size)
                assertEquals("بصمة " + f.name + " بعد التثبيت", f.sha256, m?.sha256)
            }

            /* استعلام SQL حقيقي على الملف المثبت نفسه، ومقارنة الصفوف بالبيانات المصنوعة. */
            books.forEach { (name, rows) ->
                val installed = File(active, name)
                assertTrue("ملف القاعدة مش موجود: " + name, installed.isFile)
                assertEquals("الكتب اللي رجعت من " + name + " مش هي اللي اتحطت", rows, readBooks(installed))
                assertEquals("الفصول اللي رجعت من " + name + " مش هي اللي اتحطت",
                    chapters.getValue(name), readChapters(installed))
            }
            assertEquals(3, PackInstall.stamp(target)?.files?.size)
        } finally {
            server.close()
            serving.join(2000)
        }
    }

    @Test fun trustedMeasureReadsTheFileItself() {
        val f = File(tmp(), "a.txt")
        f.writeText("abcd")
        val m = PackTrusted.measure(f)
        assertNotNull(m)
        assertEquals(4L, m!!.size)
        assertEquals(sha("abcd"), m.sha256)
        assertNull(PackTrusted.measure(File(tmp(), "missing.txt")))
    }

    @Test fun trustedActivateRefusesWhenTheFileChangedAfterMeasuring() {
        val dir = tmp()
        val from = File(dir, "new.bin")
        from.writeText("abcd")
        val to = File(dir, "live.bin")
        to.writeText("النسخة الشغالة")

        val measured = PackTrusted.measure(from)
        assertNotNull(measured)
        /* اتغيّر بعد القياس وقبل التفعيل — حتى لو نفس الحجم. */
        from.writeText("wxyz")

        val r = PackTrusted.activate(measured!!, from, to)
        assertTrue("التفعيل عدّى والملف اتغيّر", r is PackTrusted.Activate.Refused)
        assertEquals("النسخة الشغالة اتغيّرت", "النسخة الشغالة", to.readText())
        assertTrue(from.isFile)
    }

    @Test fun trustedActivateKeepsTheOldCopyWhenTheNewFileIsGone() {
        val dir = tmp()
        val to = File(dir, "live.bin")
        to.writeText("النسخة الشغالة")
        val from = File(dir, "new.bin")
        from.writeText("abcd")
        val measured = PackTrusted.measure(from)!!
        assertTrue(from.delete())

        val r = PackTrusted.activate(measured, from, to)
        assertTrue(r is PackTrusted.Activate.Refused)
        assertEquals("النسخة الشغالة اتمسحت أو اتغيّرت", "النسخة الشغالة", to.readText())
    }

    @Test fun trustedActivateMovesTheVerifiedFileIntoPlace() {
        val dir = tmp()
        val from = File(dir, "new.bin")
        from.writeText("abcd")
        val to = File(dir, "live.bin")
        to.writeText("قديمة")
        val measured = PackTrusted.measure(from)!!

        assertTrue(PackTrusted.activate(measured, from, to) is PackTrusted.Activate.Done)
        assertEquals("abcd", to.readText())
        /* التفعيل بقى على نسخة تجهيز: المصدر بيفضل مكانه، والمنقول هو اللي بيتقاس ويتحط. */
        assertTrue("المصدر اتمسح رغم إن التفعيل بالنقل من نسخة تجهيز", from.exists())
        assertFalse("نسخة قديمة اتسابت", File(dir, "live.bin.old").exists())
        assertFalse("ملف تجهيز اتساب", File(PackTrusted.stagingDir(to), "live.bin").exists())
    }

    /** غلاف بيعدّ كل عملية بتلمس مسار معيّن، عشان «ما اتفتحش» تبقى دليل مش استنتاج. */
    private class WatchIo(private val watched: File) : PackTrusted.Io {
        val touches = ArrayList<String>()
        private fun note(op: String, f: File) {
            if (f.absolutePath == watched.absolutePath) touches.add(op)
        }
        override fun isFile(f: File): Boolean { note("isFile", f); return PackTrusted.RealIo.isFile(f) }
        override fun isDir(f: File): Boolean { note("isDir", f); return PackTrusted.RealIo.isDir(f) }
        override fun list(f: File): Array<File> = PackTrusted.RealIo.list(f)
        override fun writeText(f: File, text: String) { note("writeText", f); PackTrusted.RealIo.writeText(f, text) }
        override fun readText(f: File): String? = PackTrusted.RealIo.readText(f)
        override fun measure(f: File): PackTrusted.Measure? { note("measure", f); return PackTrusted.RealIo.measure(f) }
        override fun copy(from: File, to: File) {
            note("copy", from); note("copy", to); PackTrusted.RealIo.copy(from, to)
        }
        override fun rename(from: File, to: File): Boolean {
            note("rename", from); note("rename", to); return PackTrusted.RealIo.rename(from, to)
        }
        override fun delete(f: File): Boolean { note("delete", f); return PackTrusted.RealIo.delete(f) }
        override fun mkdirs(d: File): Boolean = PackTrusted.RealIo.mkdirs(d)
    }

    private fun stamp(f: File): String {
        val a = java.nio.file.Files.readAttributes(
            f.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java)
        return "key=" + a.fileKey() + ";mtime=" + a.lastModifiedTime().toMillis() + ";size=" + a.size()
    }

    @Test fun trustedCommitFailsWhenTheStagedArtifactChangesAfterMeasuring() {
        /* الاختبار الحدي: بدّل ملف التجهيز بعد القياس وقبل النقل.
           المطلوب: رفض، **وإثبات إن مسار التشغيل ما اتفتحش ولا اتغيّر** — بالعدّاد مش بالبايت بس. */
        val dir = tmp()
        val from = File(dir, "new.bin")
        from.writeText("abcd")
        val to = File(dir, "live.bin")
        to.writeText("النسخة الشغالة")

        val beforeBytes = to.readBytes()
        val beforeStamp = stamp(to)
        val io = WatchIo(to)

        val measured = PackTrusted.measure(from)!!
        val prepared = PackTrusted.stage(measured, from, to, io)
        assertTrue(prepared is PackTrusted.Prepared.Ready)
        val stage = (prepared as PackTrusted.Prepared.Ready).stage
        /* ملف التجهيز بره مسار التشغيل. */
        assertFalse("التجهيز حصل جنب الهدف", stage.staging.parentFile == to.parentFile)

        /* بعد القياس وقبل النقل بالظبط. */
        stage.staging.writeText("wxyz")

        val r = PackTrusted.commit(stage, io)
        assertTrue("التفعيل عدّى والملف اتبدّل بعد القياس", r is PackTrusted.Activate.Refused)
        assertTrue((r as PackTrusted.Activate.Refused).why.contains("اتغيّر"))

        /* الدليل: صفر عملية على مسار التشغيل في الرفض. */
        assertEquals("مسار التشغيل اتلمس في الرفض: " + io.touches, 0, io.touches.size)
        assertArrayEquals("بايتات مسار التشغيل اتغيّرت", beforeBytes, to.readBytes())
        assertEquals("inode/mtime/حجم مسار التشغيل اتغيّروا", beforeStamp, stamp(to))
    }

    @Test fun trustedStageCopiesAndMeasuresWithoutReopeningTheSource() {
        /* المصدر بيتقفل بعد التجهيز: تبديل مسار المصدر بعد القياس مابيغيّرش اللي هيتنقل،
           والمنقول بيتقاس تاني بعد النقل. ده مش إثبات للشرط الأول — ده سلوك مقصود ومختلف. */
        val dir = tmp()
        val from = File(dir, "new.bin")
        from.writeText("abcd")
        val to = File(dir, "live.bin")
        val measured = PackTrusted.measure(from)!!

        val prepared = PackTrusted.stage(measured, from, to)
        assertTrue(prepared is PackTrusted.Prepared.Ready)
        val stage = (prepared as PackTrusted.Prepared.Ready).stage
        from.writeText("تبديل بعد القياس")

        assertTrue(PackTrusted.commit(stage) is PackTrusted.Activate.Done)
        assertEquals("المنقول لازم يكون نسخة التجهيز اللي اتقاست", "abcd", to.readText())
    }

    /** غلاف بيعدّ **الكتابات** جوه مسار معيّن، عشان «صفر كتابة بعد التفعيل» تبقى دليل مش استنتاج. */
    private class WriteWatchIo(private val inside: File) : PackTrusted.Io {
        val writes = ArrayList<String>()
        private fun note(op: String, f: File) {
            val p = f.absolutePath
            if (p == inside.absolutePath || p.startsWith(inside.absolutePath + File.separator)) {
                writes.add(op + ":" + f.name)
            }
        }
        override fun isFile(f: File): Boolean = PackTrusted.RealIo.isFile(f)
        override fun isDir(f: File): Boolean = PackTrusted.RealIo.isDir(f)
        override fun list(f: File): Array<File> = PackTrusted.RealIo.list(f)
        override fun measure(f: File): PackTrusted.Measure? = PackTrusted.RealIo.measure(f)
        override fun copy(from: File, to: File) { note("copy", to); PackTrusted.RealIo.copy(from, to) }
        override fun rename(from: File, to: File): Boolean { note("rename", to); return PackTrusted.RealIo.rename(from, to) }
        override fun delete(f: File): Boolean { note("delete", f); return PackTrusted.RealIo.delete(f) }
        override fun mkdirs(d: File): Boolean { note("mkdirs", d); return PackTrusted.RealIo.mkdirs(d) }
        override fun writeText(f: File, text: String) { note("writeText", f); PackTrusted.RealIo.writeText(f, text) }
        override fun readText(f: File): String? = PackTrusted.RealIo.readText(f)
    }

    private fun specV(version: Int, body: String) = PackSpec(
        id = "sample_pack", titleAr = "حزمة تجربة", host = "packs.example.org",
        files = listOf(PackFile("a.txt", "https://packs.example.org/a.txt",
            body.toByteArray().size.toLong(), sha(body))),
        minNative = 1317, version = version,
    )

    private fun writingOne(body: String) =
        { _: String, dest: File, _: Long, _: String, _: (Long) -> Unit ->
            dest.writeText(body); PackInstall.Fetch.Ok
        }

    @Test fun nothingIsWrittenInsideThePackDirAfterActivation() {
        val dir = tmp()
        val packDir = PackInstall.dir(dir, "sample_pack")
        val io = WriteWatchIo(packDir)
        val r = PackInstall.install(specV(1, "abcd"), dir, true, { Long.MAX_VALUE },
            writingOne("abcd"), {}, io)
        assertTrue(r is PackInstall.Result.Installed)
        /* آخر كتابة لازم تكون المؤشر (النقلة الواحدة)، وبعدها مفيش أي كتابة جوه مجلد الحزمة. */
        val last = io.writes.lastOrNull() ?: ""
        assertEquals("آخر كتابة مش على المؤشر: " + io.writes, "rename:" + PackInstall.POINTER, last)
        assertEquals("فيه كتابة بعد المؤشر: " + io.writes, 1, io.writes.count { it.endsWith(PackInstall.POINTER) })
        /* والختم مكانه جوه النسخة، مش في التجهيز اللي بره. */
        val active = PackInstall.activeDir(packDir)
        assertNotNull(active)
        assertTrue(File(active, PackInstall.STAMP).isFile)
    }

    @Test fun upgradeSwitchesThePointerWithASingleMoveOverANonEmptyTarget() {
        val dir = tmp()
        val packDir = PackInstall.dir(dir, "sample_pack")
        assertTrue(PackInstall.install(specV(1, "abcd"), dir, true, { Long.MAX_VALUE }, writingOne("abcd"))
            is PackInstall.Result.Installed)
        assertEquals("v1", PackInstall.activeVersion(packDir))
        assertTrue("النسخة الأولى مش موجودة", File(packDir, "v1").isDirectory)
        assertTrue("النسخة الأولى فاضية", File(packDir, "v1").listFiles()!!.isNotEmpty())

        val io = WriteWatchIo(packDir)
        val r = PackInstall.install(specV(2, "wxyz"), dir, true, { Long.MAX_VALUE }, writingOne("wxyz"), {}, io)
        assertTrue("الترقية فشلت: " + r, r is PackInstall.Result.Installed)
        assertEquals("v2", PackInstall.activeVersion(packDir))
        assertEquals(mapOf("a.txt" to "wxyz"), PackInstall.contents(packDir, "sample_pack"))
        /* نقلة واحدة على المؤشر هي التفعيل. */
        assertEquals("نقلات على المؤشر: " + io.writes, 1, io.writes.count { it == "rename:" + PackInstall.POINTER })
        /* النسخة اللي كانت نشطة وقت الترقية مابتتمسحش قبل المؤشر (دي كانت الحي وقتها)،
           وبتتنضف في التثبيت اللي بعده — التنضيف دايًا قبل التفعيل، مش بعده. */
        assertTrue("النسخة القديمة اتمسحت وهي لسه حية", File(packDir, "v1").exists())
        assertTrue(PackInstall.install(specV(3, "lmno"), dir, true, { Long.MAX_VALUE }, writingOne("lmno"))
            is PackInstall.Result.Installed)
        assertEquals("v3", PackInstall.activeVersion(packDir))
        assertFalse("النسخة القديمة (v1) ماتنضفتش في التثبيت اللي بعده", File(packDir, "v1").exists())
        assertTrue("النسخة اللي كانت نشطة اتسمحت قبل التفعيل", File(packDir, "v2").exists())
    }
}
