package com.builder.htmlapp;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.List;

import org.junit.Test;

/**
 * المسار اللي الموديل كتبه: بيتحوّل ولا بيتاخد زي ما هو.
 *
 * <p>ده اختبار على الـJVM من غير أندرويد (الفصل نفسه java.io بس). اللي مابيتأكدش منه: إن الملف
 * موجود على تليفون فتحي. ده بييجي من نظام الملفات، والاختبار بيستخدم مجلدات مؤقتة بدل التخزين.
 */
public class NovaFilePathsTest {

    @Test public void sdcardAliasBecomesTheRealStorage() {
        assertEquals("/storage/emulated/0/Download/a.txt",
            NovaFilePaths.expand("/sdcard/Download/a.txt"));
        assertEquals("/storage/emulated/0/x.txt", NovaFilePaths.expand("/mnt/sdcard/x.txt"));
        assertEquals("/storage/emulated/0/y", NovaFilePaths.expand("/storage/self/primary/y"));
    }

    @Test public void trailingSlashIsDroppedSoADirectoryIsStillADirectory() {
        assertEquals("/storage/emulated/0/Download",
            NovaFilePaths.expand("/storage/emulated/0/Download/"));
        /* ده اللي فتحي جرّبه: مجلد التنزيلات بنفس الشكل اللي أندرويد بيعرضه. */
        assertEquals("/storage/emulated/0/Download",
            NovaFilePaths.expand("/sdcard/Download/"));
    }

    @Test public void aBareNameStaysBareForTheCandidateList() {
        assertEquals("persona.json", NovaFilePaths.expand("  persona.json  "));
    }

    @Test public void windowsSeparatorsBecomePathSeparators() {
        assertEquals("Download/notes.txt", NovaFilePaths.expand("Download\\notes.txt"));
    }

    @Test public void repeatedSlashesCollapse() {
        assertEquals("/storage/emulated/0/a.txt", NovaFilePaths.expand("//storage//emulated//0/a.txt"));
    }

    @Test public void contentUrisAreRecognisedAndNotTreatedAsPaths() {
        assertTrue(NovaFilePaths.isContentUri("content://com.android.providers.media.documents/document/123"));
        assertTrue(NovaFilePaths.isContentUri("file:///storage/emulated/0/a.txt"));
        assertFalse(NovaFilePaths.isContentUri("/storage/emulated/0/a.txt"));
        assertFalse(NovaFilePaths.isContentUri(""));
        assertFalse(NovaFilePaths.isContentUri(null));
    }

    @Test public void anAbsolutePathIsTriedExactlyOnce() {
        String[] c = NovaFilePaths.candidates("/storage/emulated/0/Download/a.txt",
            "/storage/emulated/0/Download", "/data/user/0/com.fathyoman.aiagent/files");
        assertArrayEquals(new String[] { "/storage/emulated/0/Download/a.txt" }, c);
    }

    @Test public void aBareNameIsTriedInDownloadsThenTheAppThenSharedStorage() {
        String[] c = NovaFilePaths.candidates("notes.txt",
            "/storage/emulated/0/Download/", "/data/user/0/com.fathyoman.aiagent/files");
        assertArrayEquals(new String[] {
            "/storage/emulated/0/Download/notes.txt",
            "/data/user/0/com.fathyoman.aiagent/files/notes.txt",
            "/storage/emulated/0/notes.txt"
        }, c);
    }

    @Test public void anEmptyPathHasNoCandidates() {
        assertEquals(0, NovaFilePaths.candidates("   ", "/d", "/a").length);
    }

    @Test public void theFirstExistingCandidateWinsAndNoneMeansNull() throws Exception {
        File dir = File.createTempFile("nova-paths", "");
        assertTrue(dir.delete());
        assertTrue(dir.mkdirs());
        File real = new File(dir, "notes.txt");
        assertTrue(real.createNewFile());
        String[] c = { new File(dir, "missing.txt").getAbsolutePath(), real.getAbsolutePath() };
        File got = NovaFilePaths.firstExisting(c);
        assertNotNull(got);
        assertEquals(real.getAbsolutePath(), got.getAbsolutePath());
        assertNull(NovaFilePaths.firstExisting(new String[] { new File(dir, "nope.txt").getAbsolutePath() }));
        assertNull(NovaFilePaths.firstExisting(new String[0]));
        assertNull(NovaFilePaths.firstExisting(null));
        assertTrue(real.delete());
        assertTrue(dir.delete());
    }

    @Test public void aDirectoryListingNamesItsContentsAndMarksFolders() throws Exception {
        File dir = File.createTempFile("nova-list", "");
        assertTrue(dir.delete());
        assertTrue(dir.mkdirs());
        assertTrue(new File(dir, "b.txt").createNewFile());
        assertTrue(new File(dir, "a.txt").createNewFile());
        assertTrue(new File(dir, "sub").mkdirs());
        List<String> names = NovaFilePaths.listNames(dir, 10);
        assertEquals(3, names.size());
        assertEquals("a.txt", names.get(0));
        assertEquals("b.txt", names.get(1));
        assertEquals("sub/", names.get(2));
        assertEquals(1, NovaFilePaths.listNames(dir, 1).size());
        assertTrue(NovaFilePaths.listNames(new File(dir, "nope"), 10).isEmpty());
        assertTrue(NovaFilePaths.join(names, " · ").contains("a.txt"));
    }

    /** ٢٨ ديسمبر: ملف جوه التطبيق (assets) مبيتطلبش صلاحية تخزين، والصلاحية للتخزين بس. */
    @Test public void aFileInsideTheAppNeedsNoStoragePermission() {
        assertFalse(NovaFilePaths.needsStoragePermission("www/nova-skills.js", false, false, true, false));
        assertFalse(NovaFilePaths.needsStoragePermission("www/nova-core/intent-engine.js", false, false, true, false));
        assertTrue(NovaFilePaths.needsStoragePermission("Download/notes.txt", false, false, false, false));
        assertFalse(NovaFilePaths.needsStoragePermission("Download/notes.txt", false, false, false, true));
        assertFalse(NovaFilePaths.needsStoragePermission("/data/user/0/com.builder.htmlapp/files/x.txt", false, true, false, false));
        assertFalse(NovaFilePaths.needsStoragePermission("content://media/external/file/42", true, false, false, false));
        assertFalse(NovaFilePaths.needsStoragePermission("", false, false, false, false));
        assertFalse(NovaFilePaths.needsStoragePermission(null, false, false, false, false));
    }
}
