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

/**
 * Desktop checks for native-tts/NativeTts.java, run without a phone and without the sherpa runtime.
 *
 * What it can prove here: the hash gate, the promote-only-verified rule, the extraction gate, and that
 * synthesis never runs twice at once. What it cannot prove: real audio, real timing, real memory, real
 * device behaviour. Those stay unproven until the APK runs on the phone.
 */
public class NativeTtsCheck {

    static int passed = 0;
    static int failed = 0;
    static final List<String> failures = new ArrayList<String>();

    public static void main(String[] args) throws Exception {
        pinsAreMeasured();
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
        verifiedMarkerSkipsRehashButCatchesAChange();
        speakWithoutReadyReportsInsteadOfSilence();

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

    static NativeTts tts(File dir) { return new NativeTts(activity(dir), new WebView()); }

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

    static Object priv2(NativeTts n, String name, Class<?>[] types, Object[] args) throws Exception {
        Method m = NativeTts.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(n, args);
    }

    static void callPriv2(NativeTts n, String name, Class<?>[] types, Object[] args) throws Exception {
        Method m = NativeTts.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        try { m.invoke(n, args); }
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

    /** The layout a finished install leaves behind: model at the pinned size, tokens at the pinned size,
        and a complete espeak tree with its marker. */
    static File base(File dir) { return new File(dir, "dii18"); }

    static void readyFixture(File dir) throws Exception {
        File dir2 = base(dir);
        dir2.mkdirs();
        File m = new File(dir2, "ar_JO-SA_dii-high.onnx");
        RandomAccessFile r = new RandomAccessFile(m, "rw");
        try { r.setLength(18566251L); } finally { r.close(); }
        write(new File(dir2, "tokens.txt"), bytes(970, 0x41));
        File esp = new File(dir2, "espeak-ng-data");
        for (String k : ESP_FILES) { write(new File(esp, k), ("data-" + k).getBytes("UTF-8")); }
        write(new File(esp, ".complete"), "test".getBytes("UTF-8"));
    }

    // ---------- Task 1: integrity ----------

    static void pinsAreMeasured() {
        try {
            Field rev = NativeTts.class.getDeclaredField("REVISION");
            rev.setAccessible(true);
            String revision = (String) rev.get(null);
            Field base = NativeTts.class.getDeclaredField("BASE");
            base.setAccessible(true);
            String url = (String) base.get(null);
            Field ms = NativeTts.class.getDeclaredField("MODEL_SIZE");
            ms.setAccessible(true);
            Field ts = NativeTts.class.getDeclaredField("TOKENS_SIZE");
            ts.setAccessible(true);
            boolean pinned = revision.matches("[0-9a-f]{40}");
            boolean urlPinned = url.contains("/resolve/" + revision + "/") && !url.contains("/resolve/main/");
            ok("pins: the download URL carries the commit, not a branch", pinned && urlPinned, url);
            ok("pins: the model size is the measured 18566251", ((Long) ms.get(null)) == 18566251L, String.valueOf(ms.get(null)));
            ok("pins: the tokens size is the measured 970", ((Long) ts.get(null)) == 970L, String.valueOf(ts.get(null)));
        } catch (Throwable t) { ok("pins: readable", false, t.toString()); }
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
        readyFixture(d);
        NativeTts n = tts(d);
        ok("files: a complete install is ready", Boolean.TRUE.equals(priv(n, "filesOk")), "filesOk");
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

    // ---------- Task 2: serialized synthesis and release ----------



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
        readyFixture(d);
        NativeTts n = tts(d);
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

    /* التهيئة كانت بتعيد قراءة 18.5 ميجا وتوقيعها في كل مرة. العلامة بتخلي التحقق مرة واحدة،
       والقاعدة اللي لازم تفضل: أي ملف اتغيّر أو اتبدّل بيتحقق منه تاني. */
    static void verifiedMarkerSkipsRehashButCatchesAChange() throws Exception {
        File d = tempDir("mark");
        NativeTts n = tts(d);
        Class<?>[] sig = new Class<?>[]{File.class, long.class, String.class};
        byte[] b = bytes(4096, 7);
        File f = new File(d, "model.bin");
        write(f, b);
        String sha = hex(b);

        Object before = priv2(n, "verifiedBefore", sig, new Object[]{f, 4096L, sha});
        ok("ملف ماتحطّش عليه علامة بيتحقق منه كامل", Boolean.FALSE.equals(before), String.valueOf(before));

        callPriv2(n, "markVerified", sig, new Object[]{f, 4096L, sha});
        Object after = priv2(n, "verifiedBefore", sig, new Object[]{f, 4096L, sha});
        ok("ملف عليه علامة مطابقة بيعدّي من غير قراءة تانية", Boolean.TRUE.equals(after), String.valueOf(after));

        Object wrongSize = priv2(n, "verifiedBefore", sig, new Object[]{f, 4095L, sha});
        ok("حجم مختلف عن المثبّت بيترفض", Boolean.FALSE.equals(wrongSize), String.valueOf(wrongSize));

        Thread.sleep(1100);
        write(f, bytes(4096, 9));
        Object changed = priv2(n, "verifiedBefore", sig, new Object[]{f, 4096L, sha});
        ok("ملف اتبدّل بعد العلامة بيتحقق منه تاني", Boolean.FALSE.equals(changed), String.valueOf(changed));
    }

    /* الرفض في speak() كان بيسيب الصفحة مستنية للسقف: مفيش صوت، ومفيش بلاغ، فالحكم يطلع «اتقطع».
       المطلوب: السبب يتقال، والانتظار يتقفل في نفس اللحظة. */
    static void speakWithoutReadyReportsInsteadOfSilence() throws Exception {
        File d = tempDir("notready");
        NativeTts n = tts(d);
        WebView.CALLS.clear();
        n.speak("مرحبا", 1f);
        Object err = get(n, "err");
        ok("نطق من غير تهيئة بيقول السبب", err != null && String.valueOf(err).contains("not ready"), String.valueOf(err));
        ok("ونفس النداء بيقفل انتظار الصفحة بدل السكوت",
            WebView.CALLS.toString().contains("__onSpeakDone"), WebView.CALLS.toString());
    }
}
