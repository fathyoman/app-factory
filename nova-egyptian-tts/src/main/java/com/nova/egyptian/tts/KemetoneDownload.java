package com.nova.egyptian.tts;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Resumable, verified download of the KemeTone model into the app's own storage.
 *
 * <p>Rules this class exists to keep:
 * <ul>
 *   <li>the model never ships inside the APK — it is fetched on demand;</li>
 *   <li>every file is checked against a pinned SHA-256 before it is used;</li>
 *   <li>a partial file is resumed, not restarted, and lives in a staging directory;</li>
 *   <li>the {@code .complete} marker is written only after every file verified;</li>
 *   <li>a working copy is never deleted before the new one is verified.</li>
 * </ul>
 *
 * <p>Plain Java (no Android types) so the whole thing runs against a local HTTP server in
 * {@code qa/kemetone-download/run.sh}: resume, checksum failure, and the marker.
 */
public final class KemetoneDownload {

    /** One file to fetch: name, exact size, and the SHA-256 of the bytes. */
    public static final class Item {
        public final String name;
        public final long size;
        public final String sha256;

        public Item(String name, long size, String sha256) {
            this.name = name;
            this.size = size;
            this.sha256 = sha256;
        }
    }

    /** Progress callback; called from the download thread. */
    public interface Progress {
        void onProgress(String name, long done, long total);
    }

    public static final String MARKER = ".complete";

    private final File dir;
    private final String baseUrl;
    private final Item[] items;
    private final Progress progress;

    public KemetoneDownload(File dir, String baseUrl, Item[] items, Progress progress) {
        this.dir = dir;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
        this.items = items;
        this.progress = progress;
    }

    /** True when every file is present, the right size, and the marker exists. */
    public boolean ready() {
        if (!new File(dir, MARKER).isFile()) { return false; }
        for (Item it : items) {
            File f = new File(dir, it.name);
            if (!f.isFile() || f.length() != it.size) { return false; }
        }
        return true;
    }

    /**
     * Fetch everything that is missing or wrong. Throws on the first unrecoverable problem;
     * the caller falls back to the Jordanian voice and says why.
     */
    public void fetch() throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) { throw new IOException("cannot create " + dir); }
        /* The marker goes first: from here on the directory is "in progress", so a crash leaves a
           state that ready() rejects rather than a half-model that looks complete. */
        File marker = new File(dir, MARKER);
        if (marker.exists() && !marker.delete()) { throw new IOException("cannot clear marker"); }
        for (Item it : items) {
            File target = new File(dir, it.name);
            if (target.isFile() && target.length() == it.size && it.sha256.equalsIgnoreCase(sha256(target))) {
                continue;
            }
            File part = new File(dir, it.name + ".part");
            downloadOne(it, part);
            String got = sha256(part);
            if (!got.equalsIgnoreCase(it.sha256)) {
                /* A resumed file can be corrupt (the server changed, or the range was wrong).
                   One clean retry from zero, then give up — never install unverified bytes. */
                if (!part.delete() && part.exists()) { throw new IOException("cannot drop bad part"); }
                downloadOne(it, part);
                got = sha256(part);
                if (!got.equalsIgnoreCase(it.sha256)) {
                    throw new IOException("sha256 mismatch for " + it.name + ": " + got);
                }
            }
            /* Replace atomically-ish: only now does the verified file take the real name. */
            if (target.exists() && !target.delete()) { throw new IOException("cannot replace " + it.name); }
            if (!part.renameTo(target)) { throw new IOException("cannot move " + it.name + " into place"); }
        }
        try (FileOutputStream out = new FileOutputStream(marker)) {
            out.write("ok\n".getBytes("US-ASCII"));
        }
    }

    private void downloadOne(Item it, File part) throws IOException {
        long have = part.isFile() ? part.length() : 0;
        if (have > it.size) { have = 0; if (!part.delete() && part.exists()) { throw new IOException("cannot reset part"); } }
        if (have == it.size) { return; }
        HttpURLConnection c = (HttpURLConnection) new URL(baseUrl + it.name).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        if (have > 0) { c.setRequestProperty("Range", "bytes=" + have + "-"); }
        int code = c.getResponseCode();
        boolean resuming = code == HttpURLConnection.HTTP_PARTIAL;
        if (code != HttpURLConnection.HTTP_OK && !resuming) {
            throw new IOException("HTTP " + code + " for " + it.name);
        }
        if (!resuming) { have = 0; }
        long total = it.size;
        try (InputStream in = c.getInputStream();
             FileOutputStream out = new FileOutputStream(part, have > 0)) {
            byte[] buf = new byte[64 * 1024];
            long done = have;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                if (progress != null) { progress.onProgress(it.name, done, total); }
                if (done > it.size) { throw new IOException("server sent more bytes than pinned for " + it.name); }
            }
            if (done != it.size) { throw new IOException("short read for " + it.name + ": " + done + "/" + it.size); }
        } finally {
            c.disconnect();
        }
    }

    /** SHA-256 of a file, lower-case hex. */
    public static String sha256(File f) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new FileInputStream(f)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) { md.update(buf, 0, n); }
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) { sb.append(String.format("%02x", b)); }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 missing", e);
        }
    }

    /** Bytes already on disk for this item (resume point), for the UI. */
    public long have(Item it) {
        File target = new File(dir, it.name);
        if (target.isFile() && target.length() == it.size) { return it.size; }
        File part = new File(dir, it.name + ".part");
        return part.isFile() ? part.length() : 0;
    }

    /** Drop everything, e.g. when the user turns the voice off. */
    public void clear() {
        for (Item it : items) {
            File f = new File(dir, it.name);
            if (f.exists()) { f.delete(); }
            File p = new File(dir, it.name + ".part");
            if (p.exists()) { p.delete(); }
        }
        File m = new File(dir, MARKER);
        if (m.exists()) { m.delete(); }
    }
}
