package com.builder.htmlapp;

import android.app.Activity;
import android.media.AudioTrack;
import android.webkit.WebView;
import com.k2fsa.sherpa.onnx.OfflineTts;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;

/**
 * Desktop checks for native-tts/NativeTts.java, run without a phone and without the sherpa runtime.
 *
 * What it can prove here: the hash gate, the promote-only-verified rule, the extraction gate, the
 * voice table, that the chosen voice reaches the engine, and that synthesis never runs twice at once.
 * What it cannot prove: real audio, real timing, real memory, real device behaviour. Those stay
 * unproven until the APK runs on the phone.
 *
 * A small .tar.bz2 fixture is passed as the first argument so the tar reader is exercised on bytes
 * it did not produce: nested entries, a ustar prefix name, and an entry that tries to climb out of
 * the staging directory.
 */
public class NativeTtsCheck {

    static int passed = 0;
    static int failed = 0;
    static final List<String> failures = new ArrayList<String>();
    static String tarFixture = null;

    public static void main(String[] args) throws Exception {
        if (args.length > 0) { tarFixture = args[0]; }

        piperPinsAreMeasured();
        supertonicPinsAreMeasured();
        voiceTableIsTheTenPresets();
        hashNeedsTheBytes();
        promoteOnlyVerified();
        streamThatDiesLeavesNothing();
        filesOkNeedsPinnedTokens();
        synthesisNeverOverlaps();
        releaseFreesAndAllowsReload();
        stopCancelsInFlight();
        longTextPlaysEveryPartAndTheTail();
        activityDestroyReleases();
        filesOkNeedsTheEspeakMarker();
        unpackRefusesTruncatedZip();
        unpackRepairsPhontabOnly();
        unpackCleansStaleStaging();
        supertonicFilesNeedTheMarkerAndTheSizes();
        voiceChoiceReachesTheEngine();
        packageVerificationRefusesOtherBytes();
        tarReaderLandsInsideTheStagingDirectory();
        tarReaderHonoursTheUstarPrefix();
        packageRootFindsTheDirectoryThatHoldsEveryFile();

        System.out.println();
        System.out.println("RESULT: " + passed + " passed, " + failed + " failed");
        for (String f : failures) { System.out.println("  FAILED: " + f); }
        if (failed > 0) { System.exit(1); }
    }

    // ---------- harness ----------

    static void ok(String name, boolean cond, String detail) {
        if (cond) { passed++; System.out.println("PASS " + name); }
        else { failed++; failures.add(name + " (" + detail + ")"); System.out.println("FAIL " + name + " (" + detail + ")"); }
    }

    static File tempDir(String tag) throws IOException {
        File d = File.createTempFile("nova-" + tag, "");
        d.delete();
        d.mkdirs();
        return d;
    }

    static Activity activity(File dir) {
        Activity a = new Activity();
        a.filesDir = dir;
        return a;
    }

    /** The default engine, which is Supertonic. */
    static NativeTts tts(File dir) { return new NativeTts(activity(dir), new WebView()); }

    /** The legacy Piper engine, reachable through the bridge but not offered in the UI. */
    static NativeTts piper(File dir) {
        NativeTts n = new NativeTts(activity(dir), new WebView());
        n.setEngine(NativeTts.ENGINE_PIPER);
        return n;
    }

    static Object priv(NativeTts n, String name) throws Exception {
        Method m = NativeTts.class.getDeclaredMethod(name);
        m.setAccessible(true);
        return m.invoke(n);
    }

    static void callPriv(NativeTts n, String name) throws Exception {
        Method m = NativeTts.class.getDeclaredMethod(name);
        m.setAccessible(true);
        try { m.invoke(n); }
        catch (InvocationTargetException e) { throw (e.getCause() instanceof Exception) ? (Exception) e.getCause() : e; }
    }

    static void set(NativeTts n, String field, Object v) throws Exception {
        Field f = NativeTts.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(n, v);
    }

    static Object get(NativeTts n, String field) throws Exception {
        Field f = NativeTts.class.getDeclaredField(field);
        f.setAccessible(true);
        return f.get(n);
    }

    static Object staticField(String name) throws Exception {
        Field f = NativeTts.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    static String[] stFiles() throws Exception { return (String[]) staticField("ST_FILES"); }
    static long[] stSizes() throws Exception { return (long[]) staticField("ST_SIZES"); }
    static String[] stShas() throws Exception { return (String[]) staticField("ST_SHA256"); }

    static String hex(byte[] b) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StringBuilder s = new StringBuilder();
        for (byte x : md.digest(b)) { s.append(String.format("%02x", x & 0xff)); }
        return s.toString();
    }

    static void write(File f, byte[] b) throws IOException {
        f.getParentFile().mkdirs();
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(b); } finally { o.close(); }
    }

    static void sparse(File f, long len) throws IOException {
        f.getParentFile().mkdirs();
        RandomAccessFile r = new RandomAccessFile(f, "rw");
        try { r.setLength(len); } finally { r.close(); }
    }

    static byte[] bytes(int n, int v) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) { b[i] = (byte) v; }
        return b;
    }

    static byte[] zip(String[][] entries) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ZipOutputStream zo = new ZipOutputStream(bo);
        for (String[] e : entries) {
            zo.putNextEntry(new ZipEntry(e[0]));
            zo.write(e[1].getBytes("UTF-8"));
            zo.closeEntry();
        }
        zo.close();
        return bo.toByteArray();
    }

    static final String[] ESP_FILES = {"ar_dict", "phondata", "phonindex", "phontab", "intonations"};

    static byte[] espeakZip(String[] names) throws IOException {
        String[][] e = new String[names.length][];
        for (int i = 0; i < names.length; i++) { e[i] = new String[]{"espeak-ng-data/" + names[i], "data-" + names[i]}; }
        return zip(e);
    }

    /** The layout a finished Piper install leaves behind. */
    static File base(File dir) { return new File(dir, "dii18"); }

    static void piperFixture(File dir) throws Exception {
        File dir2 = base(dir);
        dir2.mkdirs();
        sparse(new File(dir2, "ar_JO-SA_dii-high.onnx"), 18566251L);
        write(new File(dir2, "tokens.txt"), bytes(970, 0x41));
        File esp = new File(dir2, "espeak-ng-data");
        for (String k : ESP_FILES) { write(new File(esp, k), ("data-" + k).getBytes("UTF-8")); }
        write(new File(esp, ".complete"), "test".getBytes("UTF-8"));
    }

    /** The layout a finished Supertonic install leaves behind: seven files at their pinned lengths
        plus the completion marker. The bytes are not the real model, so the hash gate refuses them;
        the length and marker gates are what these tests are about. */
    static void stFixture(File dir) throws Exception {
        File tree = new File(base(dir), "st3");
        tree.mkdirs();
        String[] names = stFiles();
        long[] sizes = stSizes();
        for (int i = 0; i < names.length; i++) { sparse(new File(tree, names[i]), sizes[i]); }
        write(new File(tree, ".complete"), "pkg\n".getBytes("UTF-8"));
    }

    // ---------- Task 1: integrity ----------

    static void piperPinsAreMeasured() {
        try {
            String revision = (String) staticField("REVISION");
            String url = (String) staticField("BASE");
            long modelSize = ((Long) staticField("MODEL_SIZE")).longValue();
            long tokensSize = ((Long) staticField("TOKENS_SIZE")).longValue();
            boolean pinned = revision.matches("[0-9a-f]{40}");
            boolean urlPinned = url.contains("/resolve/" + revision + "/") && !url.contains("/resolve/main/");
            ok("piper pins: the download URL carries the commit, not a branch", pinned && urlPinned, url);
            ok("piper pins: the model size is the measured 18566251", modelSize == 18566251L, String.valueOf(modelSize));
            ok("piper pins: the tokens size is the measured 970", tokensSize == 970L, String.valueOf(tokensSize));
        } catch (Throwable t) { ok("piper pins: readable", false, t.toString()); }
    }

    static void supertonicPinsAreMeasured() {
        try {
            String name = (String) staticField("ST_PKG");
            String url = (String) staticField("ST_PKG_URL");
            long size = ((Long) staticField("ST_PKG_SIZE")).longValue();
            String sha = (String) staticField("ST_PKG_SHA256");
            String[] names = stFiles();
            long[] sizes = stSizes();
            String[] shas = stShas();
            ok("supertonic pins: the package is the one measured here", "sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2".equals(name), name);
            ok("supertonic pins: the URL is the pinned release asset, not a branch", url.endsWith("/tts-models/" + name) && url.startsWith("https://github.com/k2-fsa/sherpa-onnx/releases/download/"), url);
            ok("supertonic pins: the package size is the measured 128774318", size == 128774318L, String.valueOf(size));
            ok("supertonic pins: the package hash is a full sha256", sha != null && sha.matches("[0-9a-f]{64}"), String.valueOf(sha));
            ok("supertonic pins: seven files, each with a size and a hash",
                names.length == 7 && sizes.length == 7 && shas.length == 7, names.length + "/" + sizes.length + "/" + shas.length);
            long sum = 0;
            boolean hashed = true;
            for (int i = 0; i < names.length; i++) {
                sum += sizes[i];
                if (shas[i] == null || !shas[i].matches("[0-9a-f]{64}")) { hashed = false; }
            }
            ok("supertonic pins: every file hash is a full sha256", hashed, "a hash is short");
            ok("supertonic pins: the unpacked tree is the measured 145295768 bytes", sum == 145295768L, String.valueOf(sum));
        } catch (Throwable t) { ok("supertonic pins: readable", false, t.toString()); }
    }

    static void voiceTableIsTheTenPresets() {
        try {
            String[] names = NativeTts.VOICE_NAMES;
            int n = NativeTts.ST_VOICES;
            String[] want = {"F1", "F2", "F3", "F4", "F5", "M1", "M2", "M3", "M4", "M5"};
            boolean same = names.length == want.length;
            for (int i = 0; same && i < want.length; i++) { same = want[i].equals(names[i]); }
            ok("voices: ten names, F1-F5 then M1-M5 in sid order", same, java.util.Arrays.toString(names));
            ok("voices: the count matches the table", n == 10, String.valueOf(n));
            NativeTts t = tts(tempDir("voices"));
            String status = t.status();
            ok("voices: status lists all ten with their sids",
                status.contains("\"voices\":[{\"sid\":0,\"name\":\"F1\"}") && status.contains("{\"sid\":9,\"name\":\"M5\"}"), status);
            ok("voices: a fresh instance starts on the first voice", status.contains("\"voice\":0"), status);
            ok("voices: the default engine is Supertonic", status.contains("\"engine\":\"st\""), status);
        } catch (Throwable t) { ok("voices: readable", false, t.toString()); }
    }

    static void hashNeedsTheBytes() throws Exception {
        File d = tempDir("hash");
        File good = new File(d, "good.bin");
        File evil = new File(d, "evil.bin");
        write(good, bytes(4096, 0x11));
        write(evil, bytes(4096, 0x22));
        String sha = hex(bytes(4096, 0x11));
        ok("hash: the pinned bytes pass", NativeTts.matches(good, 4096, sha), "matches(good)");
        ok("hash: the same length with other bytes fails", !NativeTts.matches(evil, 4096, sha), "matches(evil)");
        File shortFile = new File(d, "short.bin");
        write(shortFile, bytes(100, 0x11));
        ok("hash: a short file fails", !NativeTts.matches(shortFile, 4096, sha), "matches(short)");
        ok("hash: a missing file fails", !NativeTts.matches(new File(d, "nope"), 4096, sha), "matches(missing)");
    }

    static void promoteOnlyVerified() throws Exception {
        File d = tempDir("promote");
        NativeTts n = tts(d);
        File out = new File(d, "tokens.txt");
        File tmp = new File(d, "tokens.txt.tmp");
        byte[] good = bytes(970, 0x33);
        String sha = hex(good);
        n.installVerified(new ByteArrayInputStream(good), tmp, out, 970, sha);
        ok("promote: verified bytes land under the final name", out.isFile() && out.length() == 970, "out");
        ok("promote: the temporary file is gone", !tmp.exists(), "tmp");

        File out2 = new File(d, "model.onnx");
        File tmp2 = new File(d, "model.onnx.tmp");
        boolean threw = false;
        try { n.installVerified(new ByteArrayInputStream(bytes(970, 0x44)), tmp2, out2, 970, sha); }
        catch (Exception e) { threw = true; }
        ok("promote: a hash mismatch is refused", threw, "no exception");
        ok("promote: nothing appears under the final name", !out2.exists(), "out2 exists");
        ok("promote: the rejected temporary file is deleted", !tmp2.exists(), "tmp2 exists");
    }

    static void streamThatDiesLeavesNothing() throws Exception {
        File d = tempDir("die");
        NativeTts n = tts(d);
        File out = new File(d, "model.onnx");
        File tmp = new File(d, "model.onnx.tmp");
        InputStream dying = new InputStream() {
            int left = 500;
            public int read() throws IOException {
                if (left-- <= 0) { throw new IOException("connection reset"); }
                return 0x7;
            }
        };
        boolean threw = false;
        try { n.installVerified(dying, tmp, out, 18566251L, hex(bytes(10, 1))); }
        catch (Exception e) { threw = true; }
        ok("interrupted download: the failure is reported", threw, "no exception");
        ok("interrupted download: no file looks ready", !out.exists(), "out exists");
        ok("interrupted download: the temporary file is deleted", !tmp.exists(), "tmp exists");
    }

    static void filesOkNeedsPinnedTokens() throws Exception {
        File d = tempDir("files");
        piperFixture(d);
        NativeTts n = piper(d);
        ok("files: a complete Piper install is ready", Boolean.TRUE.equals(priv(n, "filesOk")), "filesOk");
        write(new File(base(d), "tokens.txt"), bytes(900, 0x41));
        ok("files: tokens of the wrong length are not ready", !Boolean.TRUE.equals(priv(n, "filesOk")), "filesOk");
    }

    // ---------- Task 3: extraction ----------

    // ---------- Task 2: serialized synthesis and release ----------

    static void arm(NativeTts n, long synthMs) throws Exception {
        OfflineTts.synthMs = synthMs;
        set(n, "tts", new OfflineTts(com.k2fsa.sherpa.onnx.OfflineTtsConfig.builder()
                .setModel(com.k2fsa.sherpa.onnx.OfflineTtsModelConfig.builder().build()).build()));
        set(n, "ready", Boolean.TRUE);
    }

    static boolean waitFor(java.util.concurrent.Callable<Boolean> c, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (Boolean.TRUE.equals(c.call())) { return true; }
            Thread.sleep(25);
        }
        return false;
    }

    static void synthesisNeverOverlaps() throws Exception {
        /* Two requests, the second made while the first is already inside the engine. Both must play,
           one after the other, and the engine must never see them together. */
        File d = tempDir("serial");
        NativeTts n = tts(d);
        arm(n, 250);
        OfflineTts.calls.set(0);
        OfflineTts.maxInside.set(0);
        AudioTrack.maxLive.set(0);
        n.speak("أهلا بيك.", 1.0f);
        waitFor(() -> OfflineTts.calls.get() >= 1, 5000);
        n.speak("إزيك يا فتحي.", 1.0f);
        boolean done = waitFor(() -> OfflineTts.calls.get() >= 2 && OfflineTts.inside.get() == 0, 15000);
        ok("serial: a second request made during playback plays after it", done, "calls=" + OfflineTts.calls.get());
        ok("serial: the engine never saw two calls at once", OfflineTts.maxInside.get() == 1, "maxInside=" + OfflineTts.maxInside.get());
        ok("serial: never two audio tracks at once", AudioTrack.maxLive.get() <= 1, "maxLive=" + AudioTrack.maxLive.get());
    }

    static void releaseFreesAndAllowsReload() throws Exception {
        File d = tempDir("release");
        NativeTts n = tts(d);
        arm(n, 0);
        int before = OfflineTts.releases.get();
        n.speak("جملة.", 1.0f);
        waitFor(() -> OfflineTts.inside.get() == 0, 5000);
        n.release();
        ok("release: the sherpa engine is freed", OfflineTts.releases.get() == before + 1, "releases=" + OfflineTts.releases.get());
        ok("release: the app no longer claims to be ready", !Boolean.TRUE.equals(get(n, "ready")), "ready");
        n.speak("بعد الإغلاق.", 1.0f);
        ok("release: speaking after release says it is not ready", String.valueOf(get(n, "err")).contains("not ready"), String.valueOf(get(n, "err")));
        arm(n, 0);
        int calls = OfflineTts.calls.get();
        n.speak("تاني.", 1.0f);
        ok("release: a reload speaks again", waitFor(() -> OfflineTts.calls.get() > calls, 5000), "calls=" + OfflineTts.calls.get());
    }

    static void stopCancelsInFlight() throws Exception {
        File d = tempDir("stop");
        NativeTts n = tts(d);
        arm(n, 120);
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 12; i++) { longText.append("جملة رقم ").append(i).append(". "); }
        OfflineTts.calls.set(0);
        n.speak(longText.toString(), 1.0f);
        waitFor(() -> OfflineTts.calls.get() >= 2, 5000);
        n.stop();
        int atStop = OfflineTts.calls.get();
        Thread.sleep(900);
        int after = OfflineTts.calls.get();
        ok("stop: no new chunk is synthesized after stop", after <= atStop + 1, "atStop=" + atStop + " after=" + after);
        ok("stop: the app reports that it stopped speaking", !Boolean.TRUE.equals(get(n, "speaking")), "speaking");
    }

    static void longTextPlaysEveryPartAndTheTail() throws Exception {
        /* A long reply is many parts. Two things have to hold: the first part is heard while the rest
           is still being synthesized (no silent gap per part), and the track is released only after
           its last sample played (no cut tail). Both are counted, not timed. */
        File d = tempDir("longtail");
        NativeTts n = tts(d);
        arm(n, 0);
        OfflineTts.synthMs = 120;
        StringBuilder sb = new StringBuilder();
        final int parts = 8;
        for (int i = 0; i < parts; i++) { sb.append("جملة رقم ").append(i).append(". "); }
        OfflineTts.calls.set(0);
        OfflineTts.maxInside.set(0);
        AudioTrack.maxLive.set(0);
        AudioTrack.headAtRelease.set(-1);
        final int liveBefore = AudioTrack.live.get();
        n.speak(sb.toString(), 1.0f);
        boolean pipelined = waitFor(() -> {
            try { return ((Number) get(n, "played")).longValue() > 0 && OfflineTts.calls.get() < parts; }
            catch (Exception e) { return false; }
        }, 8000);
        ok("long text: the first part plays before the last part is synthesized", pipelined,
            "calls=" + OfflineTts.calls.get() + " played=" + get(n, "played"));
        boolean done = waitFor(() -> {
            try { return !Boolean.TRUE.equals(get(n, "speaking")) && OfflineTts.calls.get() >= parts; }
            catch (Exception e) { return false; }
        }, 30000);
        ok("long text: the utterance returns after every part", done, "calls=" + OfflineTts.calls.get());
        ok("long text: every part was synthesized", OfflineTts.calls.get() == parts, "calls=" + OfflineTts.calls.get());
        ok("long text: the engine never saw two calls at once", OfflineTts.maxInside.get() == 1, "maxInside=" + OfflineTts.maxInside.get());
        long played = ((Number) get(n, "played")).longValue();
        ok("long text: every sample was written to the track", played == (long) parts * 22050, "played=" + played);
        ok("long text: the status names the last part", String.valueOf(get(n, "lastChunk")).equals("chunk " + parts + "/" + parts),
            String.valueOf(get(n, "lastChunk")));
        ok("long text: nothing frees the track while the tail may still be playing",
            AudioTrack.headAtRelease.get() == -1 && AudioTrack.live.get() == liveBefore + 1,
            "headAtRelease=" + AudioTrack.headAtRelease.get() + " live=" + AudioTrack.live.get() + " before=" + liveBefore);
        int calls0 = OfflineTts.calls.get();
        n.speak("جملة أخيرة.", 1.0f);
        final int calls1 = calls0;
        waitFor(() -> { try { return !Boolean.TRUE.equals(get(n, "speaking")) && OfflineTts.calls.get() > calls1; }
                        catch (Exception e) { return false; } }, 15000);
        ok("long text: the finished track is released when the next utterance starts, after every sample played",
            AudioTrack.headAtRelease.get() == (int) played,
            "headAtRelease=" + AudioTrack.headAtRelease.get() + " played=" + played);

        OfflineTts.synthMs = 0;
    }

    static void activityDestroyReleases() throws Exception {
        File d = tempDir("destroy");
        Activity a = activity(d);
        NativeTts n = new NativeTts(a, new WebView());
        arm(n, 0);
        int before = OfflineTts.releases.get();
        a.application.destroy(a);
        ok("lifecycle: destroying the screen frees the engine", OfflineTts.releases.get() == before + 1, "releases=" + OfflineTts.releases.get());
    }

    // ---------- Task 3: speech data extraction ----------

    static void filesOkNeedsTheEspeakMarker() throws Exception {
        File d = tempDir("esp");
        piperFixture(d);
        NativeTts n = piper(d);
        File marker = new File(base(d), "espeak-ng-data/.complete");
        File saved = new File(base(d), "marker.saved");
        marker.renameTo(saved);
        ok("esp: a tree without the completion marker is not ready", !Boolean.TRUE.equals(priv(n, "espOk")), "espOk");
        saved.renameTo(marker);

        File ar = new File(base(d), "espeak-ng-data/ar_dict");
        File arSaved = new File(base(d), "ar.saved");
        ar.renameTo(arSaved);
        ok("esp: a missing required file is not ready", !Boolean.TRUE.equals(priv(n, "espOk")), "espOk");
        arSaved.renameTo(ar);

        File zero = new File(base(d), "espeak-ng-data/intonations");
        zero.delete();
        write(zero, new byte[0]);
        ok("esp: a zero-length required file is not ready", !Boolean.TRUE.equals(priv(n, "espOk")), "espOk");
        write(zero, "data-intonations".getBytes("UTF-8"));
        ok("esp: a complete tree is ready", Boolean.TRUE.equals(priv(n, "espOk")), "espOk");
    }

    static void unpackRefusesTruncatedZip() throws Exception {
        File d = tempDir("trunc");
        Activity a = activity(d);
        a.assets.files.put("nabra-esp.zip", espeakZip(new String[]{"phontab", "phondata", "phonindex", "intonations"}));
        NativeTts n = new NativeTts(a, new WebView());
        boolean threw = false;
        try { callPriv(n, "unpackEspeak"); } catch (Exception e) { threw = true; }
        ok("extract: a zip missing ar_dict is refused", threw, "no exception");
        ok("extract: no live tree is published", !new File(base(d), "espeak-ng-data").exists(), "live exists");
        ok("extract: nothing is left behind", !new File(base(d), ".esp-staging").exists(), "staging exists");
        ok("extract: the app does not claim the data is ready", !Boolean.TRUE.equals(priv(n, "espOk")), "espOk");
    }

    static void unpackRepairsPhontabOnly() throws Exception {
        File d = tempDir("repair");
        Activity a = activity(d);
        base(d).mkdirs();
        File esp = new File(base(d), "espeak-ng-data");
        write(new File(esp, "phontab"), "half-extracted".getBytes("UTF-8"));
        a.assets.files.put("nabra-esp.zip", espeakZip(ESP_FILES));
        NativeTts n = new NativeTts(a, new WebView());
        callPriv(n, "unpackEspeak");
        ok("extract: a phontab-only directory is rebuilt", Boolean.TRUE.equals(priv(n, "espOk")), "espOk");
        ok("extract: the completion marker is written", new File(base(d), "espeak-ng-data/.complete").isFile(), "marker");
    }

    static void unpackCleansStaleStaging() throws Exception {
        File d = tempDir("stale");
        Activity a = activity(d);
        base(d).mkdirs();
        write(new File(base(d), ".esp-staging/espeak-ng-data/phontab"), "junk".getBytes("UTF-8"));
        a.assets.files.put("nabra-esp.zip", espeakZip(ESP_FILES));
        NativeTts n = new NativeTts(a, new WebView());
        callPriv(n, "unpackEspeak");
        ok("extract: a stale staging directory is replaced", !new File(base(d), ".esp-staging").exists(), "staging exists");
        ok("extract: the fresh tree is complete", Boolean.TRUE.equals(priv(n, "espOk")), "espOk");
    }

    // ---------- Task 4: the Supertonic package ----------

    static void supertonicFilesNeedTheMarkerAndTheSizes() throws Exception {
        File d = tempDir("stfiles");
        stFixture(d);
        NativeTts n = tts(d);
        ok("package: a complete Supertonic tree is ready", Boolean.TRUE.equals(priv(n, "filesOk")), "filesOk");
        ok("package: the status names all seven files", String.valueOf(priv(n, "stInfo")).contains("voice.bin:y"),
            String.valueOf(priv(n, "stInfo")));

        File marker = new File(base(d), "st3/.complete");
        File saved = new File(base(d), "marker.saved");
        marker.renameTo(saved);
        ok("package: a tree without the completion marker is not ready", !Boolean.TRUE.equals(priv(n, "filesOk")), "filesOk");
        saved.renameTo(marker);

        String[] names = stFiles();
        File victim = new File(base(d), "st3/" + names[4]);
        long good = victim.length();
        sparse(victim, good - 1);
        ok("package: a file of the wrong length is not ready", !Boolean.TRUE.equals(priv(n, "filesOk")), "filesOk");
        sparse(victim, good);
        ok("package: the repaired tree is ready again", Boolean.TRUE.equals(priv(n, "filesOk")), "filesOk");
    }

    static void voiceChoiceReachesTheEngine() throws Exception {
        File d = tempDir("voicepick");
        NativeTts n = tts(d);
        arm(n, 0);
        n.setVoice(99);
        ok("voice: an out-of-range sid is clamped, not passed on", ((Number) get(n, "voice")).intValue() == 9, String.valueOf(get(n, "voice")));
        int before = OfflineTts.calls.get();
        n.speak("اختبار الصوت.", 1.0f);
        ok("voice: the chosen sid reaches generate()",
            waitFor(() -> OfflineTts.calls.get() > before && OfflineTts.lastSid == 9, 5000), "lastSid=" + OfflineTts.lastSid);
        n.setVoice(-4);
        ok("voice: a negative sid is clamped to the first voice", ((Number) get(n, "voice")).intValue() == 0, String.valueOf(get(n, "voice")));
        int calls = OfflineTts.calls.get();
        n.speak("صوت تاني.", 1.0f);
        ok("voice: the new sid reaches the next utterance",
            waitFor(() -> OfflineTts.calls.get() > calls && OfflineTts.lastSid == 0, 5000), "lastSid=" + OfflineTts.lastSid);
    }

    static void packageVerificationRefusesOtherBytes() throws Exception {
        /* The fixture has the right lengths and the wrong bytes. The engine must refuse to load it,
           which is the whole point of pinning seven hashes instead of trusting the tarball name. */
        File d = tempDir("stverify");
        stFixture(d);
        NativeTts n = tts(d);
        callPriv(n, "doInit");
        String err = String.valueOf(get(n, "err"));
        ok("package: bytes that do not match the pins are refused", err.contains("does not match its pin"), err);
        ok("package: nothing is published as ready", !Boolean.TRUE.equals(get(n, "ready")), "ready");
    }

    static void tarReaderLandsInsideTheStagingDirectory() throws Exception {
        if (tarFixture == null) { ok("tar: fixture supplied", false, "no fixture argument"); return; }
        File out = tempDir("untar");
        InputStream in = new BZip2CompressorInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(tarFixture)));
        try { NativeTts.untar(in, out); } finally { in.close(); }
        ok("tar: a normal entry lands with its bytes", new File(out, "pkg/hello.txt").isFile()
            && new File(out, "pkg/hello.txt").length() == 6, "hello.txt");
        ok("tar: an entry that climbs out of the staging directory is dropped",
            !new File(out.getParentFile(), "escape.txt").exists() && !new File(out, "../escape.txt").exists(), "escaped");
    }

    static void tarReaderHonoursTheUstarPrefix() throws Exception {
        if (tarFixture == null) { ok("tar: fixture supplied", false, "no fixture argument"); return; }
        File out = tempDir("untar2");
        InputStream in = new BZip2CompressorInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(tarFixture)));
        try { NativeTts.untar(in, out); } finally { in.close(); }
        File dir = new File(out, "pkg/" + repeat("x", 80));
        File f = new File(dir, "deep.txt");
        ok("tar: a name split across the ustar prefix field is reassembled", f.isFile() && f.length() == 7, f.getPath());
    }


    static void packageRootFindsTheDirectoryThatHoldsEveryFile() throws Exception {
        /* The real package keeps the seven files inside sherpa-onnx-supertonic-3-tts-int8-<date>/, so the
           installer has to find that directory rather than assume the files land at the top. */
        File d = tempDir("pkgroot");
        File tree = new File(d, "sherpa-onnx-supertonic-3-tts-int8-2026-05-11");
        tree.mkdirs();
        String[] names = stFiles();
        long[] sizes = stSizes();
        for (int i = 0; i < names.length; i++) { sparse(new File(tree, names[i]), sizes[i]); }
        write(new File(d, "README.md"), "junk".getBytes("UTF-8"));
        File found = NativeTts.packageRoot(d, names);
        ok("package: the tree is the directory that holds all seven files",
            found != null && found.getName().equals("sherpa-onnx-supertonic-3-tts-int8-2026-05-11"), String.valueOf(found));
        File empty = tempDir("pkgroot2");
        ok("package: a directory without the files resolves to nothing", NativeTts.packageRoot(empty, names) == null, "not null");
        File flat = tempDir("pkgroot3");
        for (int i = 0; i < names.length; i++) { sparse(new File(flat, names[i]), sizes[i]); }
        ok("package: files at the top level are found too", flat.equals(NativeTts.packageRoot(flat, names)), "flat");
    }

    static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) { b.append(s); }
        return b.toString();
    }
}
