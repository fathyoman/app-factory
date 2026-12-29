package com.builder.htmlapp.localbrain

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * المساحة والتنضيف: الأرقام من الملفات، والمسح مابيلمسش الشغل.
 * (٢٦ ديسمبر: فتحي سأل الستة جيجا بتوع إيه.)
 */
class StoragePlanTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun write(f: File, bytes: Int): File {
        f.parentFile?.mkdirs()
        f.writeBytes(ByteArray(bytes))
        return f
    }

    @Test fun sizes_are_the_sum_of_the_files_not_a_guess() {
        val models = tmp.newFolder("models")
        write(File(models, "gemma-4-E2B-it-gpu.litertlm"), 1000)
        write(File(models, "Qwen3-1.7B.litertlm"), 500)
        val knowledge = tmp.newFolder("knowledge")
        write(File(knowledge, "salma.db"), 2000)
        val map = StoragePlan.sizes(models, knowledge, null, null, null, null, null, null)
        assertEquals(1500L, map["models"]!!.first)
        assertEquals(2, map["models"]!!.second)
        assertEquals(2000L, map["knowledge"]!!.first)
        assertEquals(0L, map["embed"]!!.first)
    }

    @Test fun a_running_download_part_is_never_a_temp() {
        val models = tmp.newFolder("models")
        val part = write(File(models, "gemma.part"), 700)
        assertTrue(StoragePlan.temps(models, null, null, null, null, downloading = false, dbAssembled = false).contains(part))
        assertFalse(StoragePlan.temps(models, null, null, null, null, downloading = true, dbAssembled = false).contains(part))
    }

    @Test fun the_old_copy_the_lock_and_the_catalog_part_are_all_temps() {
        val models = tmp.newFolder("models2")
        /* .old: الملف اللي ModelDownloader بيزحه قبل ما يحط الجديد مكانه.
           .lock: قفل التنزيل. الاتنين بيفضلوا لو التنزيل اتقتل في نصه. */
        val old = write(File(models, "tier.gguf.old"), 500)
        val lock = write(File(models, "tier.gguf.lock"), 20)
        /* موديل الكتالوج بيتنزّل في models/cat/<id>/ والـ.part بتاعه كان بيقعد هناك للأبد. */
        val catDir = File(File(models, "cat"), "qwen3-4b")
        catDir.mkdirs()
        val catPart = write(File(catDir, "Qwen3-4B.gguf.part"), 300)
        val catDone = write(File(catDir, "Qwen3-4B.gguf"), 900)

        val idle = StoragePlan.temps(models, null, null, null, null, downloading = false, dbAssembled = false)
        assertTrue("‎.old مش في المؤقتات", idle.contains(old))
        assertTrue("‎.lock مش في المؤقتات", idle.contains(lock))
        assertTrue("‎part جوه cat مش في المؤقتات", idle.contains(catPart))
        assertFalse("الملف الكامل لموديل الكتالوج مش مؤقت", idle.contains(catDone))

        /* تنزيل شغال: مفيش حاجة من دول بتتمسح — الـ.part بيكمّل منه، والـ.lock مقفول عليه. */
        val busy = StoragePlan.temps(models, null, null, null, null, downloading = true, dbAssembled = false)
        assertFalse("تنزيل شغال: مفيش .part بيتمسح", busy.contains(catPart))
        assertFalse("ولا .lock", busy.contains(lock))
        assertFalse("ولا .old", busy.contains(old))
    }

    @Test fun library_parts_go_only_after_the_database_exists() {
        val knowledge = tmp.newFolder("knowledge")
        val p1 = write(File(knowledge, "part-1.gz"), 300)
        val p2 = write(File(knowledge, "part-2.gz"), 300)
        val dbPart = write(File(knowledge, "salma.db.part"), 100)
        val before = StoragePlan.temps(null, knowledge, null, null, null, downloading = false, dbAssembled = false)
        assertFalse(before.contains(p1))
        assertFalse(before.contains(dbPart))
        val after = StoragePlan.temps(null, knowledge, null, null, null, downloading = false, dbAssembled = true)
        assertTrue(after.contains(p1))
        assertTrue(after.contains(p2))
        assertTrue(after.contains(dbPart))
    }

    @Test fun the_installed_model_and_the_database_are_never_temps() {
        val models = tmp.newFolder("models")
        val model = write(File(models, "gemma-4-E2B-it-gpu.litertlm"), 900)
        val knowledge = tmp.newFolder("knowledge")
        val db = write(File(knowledge, "salma.db"), 400)
        val temps = StoragePlan.temps(models, knowledge, null, null, null, downloading = false, dbAssembled = true)
        assertFalse(temps.contains(model))
        assertFalse(temps.contains(db))
    }

    @Test fun temp_bytes_says_what_will_be_freed_before_the_tap() {
        val models = tmp.newFolder("models")
        write(File(models, "a.part"), 100)
        write(File(models, "b.part"), 250)
        val temps = StoragePlan.temps(models, null, null, null, null, downloading = false, dbAssembled = false)
        assertEquals(350L, StoragePlan.tempBytes(temps))
    }

    @Test fun clean_frees_the_temps_and_keeps_the_working_files() {
        val models = tmp.newFolder("models")
        val part = write(File(models, "x.part"), 400)
        val model = write(File(models, "x.litertlm"), 800)
        val temps = StoragePlan.temps(models, null, null, null, null, downloading = false, dbAssembled = false)
        val (freed, kept) = StoragePlan.clean(temps)
        assertEquals(400L, freed)
        assertTrue(kept.isEmpty())
        assertFalse(part.exists())
        assertTrue(model.exists())
    }

    @Test fun the_engine_cache_is_a_temp_and_the_staged_apk_is_not() {
        val cache = tmp.newFolder("cache")
        val gguf = tmp.newFolder("cache", "gguf")
        write(File(gguf, "k.bin"), 64)
        val litert = tmp.newFolder("cache", "litertlm")
        write(File(litert, "k.bin"), 32)
        val staged = write(File(cache, "apk-gate/staged.apk"), 500)
        val temps = StoragePlan.temps(null, null, cache, null, null, downloading = false, dbAssembled = false)
        assertTrue(temps.contains(gguf))
        assertTrue(temps.contains(litert))
        assertFalse(temps.contains(staged))
    }

    @Test fun an_old_log_is_a_temp_and_a_fresh_one_is_not() {
        val files = tmp.newFolder("files")
        val old = write(File(files, "nova-audit.jsonl"), 200)
        val fresh = write(File(files, "nova-jobs.jsonl"), 300)
        val now = System.currentTimeMillis()
        old.setLastModified(now - 8L * 24 * 60 * 60 * 1000)
        fresh.setLastModified(now - 60_000)
        val temps = StoragePlan.temps(null, null, null, files, null, downloading = false, dbAssembled = false, nowMs = now)
        assertTrue(temps.contains(old))
        assertFalse(temps.contains(fresh))
    }

    @Test fun a_staged_apk_is_a_temp_only_when_it_is_old() {
        val cache = tmp.newFolder("cache")
        val gate = File(cache, "apk-gate").apply { mkdirs() }
        val staged = write(File(gate, "staged.apk"), 500)
        val now = System.currentTimeMillis()
        staged.setLastModified(now - 7L * 60 * 60 * 1000)
        assertTrue(StoragePlan.temps(null, null, cache, null, staged, downloading = false, dbAssembled = false, nowMs = now).contains(staged))
        staged.setLastModified(now - 60_000)
        assertFalse(StoragePlan.temps(null, null, cache, null, staged, downloading = false, dbAssembled = false, nowMs = now).contains(staged))
    }

    @Test fun logs_are_counted_in_their_own_row() {
        val files = tmp.newFolder("files")
        write(File(files, "nova-audit.jsonl"), 120)
        write(File(files, "nova-notes.txt"), 900)
        val map = StoragePlan.sizes(null, null, null, null, emptyList(), null, null, files)
        assertEquals(120L, map["logs"]!!.first)
        assertEquals(1, map["logs"]!!.second)
        assertEquals(900L, map["files"]!!.first)
    }

    @Test fun files_row_excludes_the_named_subfolders_to_avoid_double_counting() {
        val files = tmp.newFolder("files")
        val knowledge = File(files, "knowledge").apply { mkdirs() }
        val embed = File(files, "embed").apply { mkdirs() }
        val sufi = File(files, "sufi").apply { mkdirs() }
        write(File(knowledge, "books.db"), 1000)
        write(File(embed, "asr.bin"), 2000)
        write(File(sufi, "sufi.db"), 3000)
        write(File(files, "settings.json"), 400)
        val map = StoragePlan.sizes(null, knowledge, embed, null, listOf(sufi), null, null, files)
        assertEquals(1000L, map["knowledge"]!!.first)
        assertEquals(2000L, map["embed"]!!.first)
        assertEquals(3000L, map["sufi"]!!.first)
        assertEquals("files row counts only uncategorized files", 400L, map["files"]!!.first)
    }

    @Test fun stale_sufi_backup_is_cleaned_only_after_a_verified_database_exists() {
        val root = tmp.newFolder("sufi")
        val old = write(File(root, "sufi_corpus.db.old"), 500)
        val tmpDb = write(File(root, "sufi_corpus.db.tmp"), 250)
        val current = write(File(root, "sufi_corpus.db"), 1000)
        val unsafe = StoragePlan.temps(null, null, null, null, null,
            downloading = false, dbAssembled = false, sufiRoots = listOf(root), sufiReady = false)
        assertFalse(unsafe.contains(old))
        assertFalse(unsafe.contains(tmpDb))
        val safe = StoragePlan.temps(null, null, null, null, null,
            downloading = false, dbAssembled = false, sufiRoots = listOf(root), sufiReady = true)
        assertTrue(safe.contains(old))
        assertTrue(safe.contains(tmpDb))
        assertFalse(safe.contains(current))
    }

    @Test fun sufi_size_includes_both_roots_without_double_counting_same_path() {
        val internal = tmp.newFolder("internal-sufi")
        val external = tmp.newFolder("external-sufi")
        write(File(internal, "sufi_corpus.db"), 1200)
        write(File(external, "sufi_corpus.db"), 2300)
        assertEquals(3500L, StoragePlan.sizeOfRoots(listOf(internal, external, internal)).first)
    }

    @Test fun sufi_partial_download_is_not_deleted_while_installing() {
        val root = tmp.newFolder("sufi")
        val part = write(File(root, "sufi_corpus.db.gz.part"), 700)
        val old = write(File(root, "sufi_corpus.db.old"), 500)
        val busy = StoragePlan.temps(null, null, null, null, null, downloading = false,
            dbAssembled = false, sufiRoots = listOf(root), sufiReady = true, sufiInstalling = true)
        assertFalse(busy.contains(part))
        assertFalse(busy.contains(old))
        val idle = StoragePlan.temps(null, null, null, null, null, downloading = false,
            dbAssembled = false, sufiRoots = listOf(root), sufiReady = true, sufiInstalling = false)
        assertTrue(idle.contains(part))
        assertTrue(idle.contains(old))
    }

    /* ٢٩ ديسمبر (فتحي): «زر مسح لكل واحدة». التجميع بالجزء هو اللي بيخلي ده ممكن من غير
       ما المسح التجميعي يتغيّر. */
    @Test fun parts_group_each_temp_under_its_own_category() {
        val models = tmp.newFolder("models")
        val cache = tmp.newFolder("cache")
        val files = tmp.newFolder("files")
        val sufi = tmp.newFolder("sufi")
        val apkDir = File(cache, "apk-gate").apply { mkdirs() }
        val part = write(File(models, "qwen.gguf.part"), 900)
        val engine = File(cache, "gguf").apply { mkdirs() }
        write(File(engine, "cache.bin"), 400)
        val apk = write(File(apkDir, "nova.apk"), 700)
        /* الـAPK بيبقى مؤقت بعد ٦ ساعات من غير تثبيت — قبل كده بيتساب. */
        apk.setLastModified(System.currentTimeMillis() - 7L * 60 * 60 * 1000)
        val oldLog = write(File(files, "nova-jobs.jsonl"), 50)
        oldLog.setLastModified(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
        val sufiOld = write(File(sufi, "sufi_corpus.db.old"), 300)

        val temps = StoragePlan.temps(models, null, cache, files, apk, downloading = false,
            dbAssembled = false, sufiRoots = listOf(sufi), sufiReady = true, sufiInstalling = false)
        val groups = StoragePlan.groupParts(temps, models, cache, listOf(sufi), apk)

        assertTrue("بقايا الموديل مش في جزء الموديلات", groups["models"]!!.contains(part))
        assertTrue("كاش المحرك مش في جزء الكاش", groups["cache"]!!.any { it.name == "gguf" })
        assertTrue("الـAPK مش في جزئه", groups["apk"]!!.contains(apk))
        assertTrue("اللوج القديم مش في جزء اللوجات", groups["logs"]!!.contains(oldLog))
        assertTrue("نسخة المكتبة مش في جزء سفي", groups["sufi"]!!.contains(sufiOld))
        /* كل ملف مؤقت في جزء واحد بس — مفيش ازدواج يخلي الحجم يتضاعف في الشاشة. */
        val all = groups.values.flatten()
        assertEquals("ملف اتعدّ مرتين في التجميع", temps.size, all.size)
        assertEquals("مجموع الأجزاء مش مساوي للمؤقت كله", StoragePlan.tempBytes(temps), StoragePlan.tempBytes(all))
    }

    @Test fun deleting_one_part_leaves_the_other_parts_alone() {
        val models = tmp.newFolder("m2")
        val cache = tmp.newFolder("c2")
        val part = write(File(models, "m.gguf.part"), 600)
        val engine = File(cache, "litertlm").apply { mkdirs() }
        write(File(engine, "k.bin"), 500)
        val temps = StoragePlan.temps(models, null, cache, null, null, downloading = false, dbAssembled = false)
        val groups = StoragePlan.groupParts(temps, models, cache, emptyList(), null)
        val (freed, kept) = StoragePlan.clean(groups["cache"]!!)
        assertEquals(500L, freed)
        assertTrue(kept.isEmpty())
        assertTrue("بقايا الموديل اتمسحت مع الكاش", part.exists())
    }
}
