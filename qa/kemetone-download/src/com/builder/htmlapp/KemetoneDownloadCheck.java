/* Desktop checks for native-tts/KemetoneDownload.java against a local HTTP server:
 * resume from a .part file, checksum rejection, and the .complete marker.
 *
 *   qa/kemetone-download/run.sh
 */
package com.builder.htmlapp;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

public final class KemetoneDownloadCheck {

    private static int failures = 0;
    private static final List<String> rangeHeaders = new ArrayList<String>();

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS: " : "FAIL: ") + what);
        if (!ok) { failures++; }
    }

    private static String sha(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest(data)) { sb.append(String.format("%02x", b)); }
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        final byte[] a = new byte[200_000];
        final byte[] b = new byte[50_000];
        for (int i = 0; i < a.length; i++) { a[i] = (byte) (i % 251); }
        for (int i = 0; i < b.length; i++) { b[i] = (byte) (i % 97); }

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/a.onnx", new HttpHandler() {
            public void handle(HttpExchange ex) throws IOException { serve(ex, a); }
        });
        server.createContext("/b.npy", new HttpHandler() {
            public void handle(HttpExchange ex) throws IOException { serve(ex, b); }
        });
        server.setExecutor(null);
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";

        File dir = Files.createTempDirectory("kemetone-dl").toFile();
        KemetoneDownload.Item[] items = {
                new KemetoneDownload.Item("a.onnx", a.length, sha(a)),
                new KemetoneDownload.Item("b.npy", b.length, sha(b)),
        };

        /* ---- clean download ---- */
        KemetoneDownload dl = new KemetoneDownload(dir, base, items, null);
        check(!dl.ready(), "قبل التنزيل: مش جاهز");
        dl.fetch();
        check(dl.ready(), "بعد التنزيل: جاهز والماركر موجود");
        check(KemetoneDownload.sha256(new File(dir, "a.onnx")).equals(sha(a)), "a.onnx مطابق بالهاش");
        check(new File(dir, KemetoneDownload.MARKER).isFile(), "ملف .complete اتكتب بعد التحقق بس");

        /* ---- second run does not re-download ---- */
        rangeHeaders.clear();
        dl.fetch();
        check(rangeHeaders.isEmpty(), "لو كله سليم مفيش طلبات جديدة: " + rangeHeaders);

        /* ---- resume: a .part file is continued, not restarted ---- */
        File part = new File(dir, "a.onnx.part");
        Files.write(part.toPath(), java.util.Arrays.copyOf(a, 70_000));
        check(new File(dir, "a.onnx").delete(), "مسحنا الملف الكامل عشان نجرّب الاستكمال");
        new File(dir, KemetoneDownload.MARKER).delete();
        rangeHeaders.clear();
        dl.fetch();
        check(rangeHeaders.contains("bytes=70000-"), "طلب الاستكمال بدأ من 70000: " + rangeHeaders);
        check(dl.ready() && KemetoneDownload.sha256(new File(dir, "a.onnx")).equals(sha(a)), "والملف رجع سليم بعد الاستكمال");

        /* ---- corrupt bytes are refused and retried from zero ---- */
        File good = new File(dir, "a.onnx");
        Files.write(good.toPath(), new byte[a.length]);   // wrong bytes, right length
        new File(dir, KemetoneDownload.MARKER).delete();
        rangeHeaders.clear();
        dl.fetch();
        check(KemetoneDownload.sha256(good).equals(sha(a)), "الملف الغلط اتعاد تنزيله واتصلح");
        check(dl.ready(), "والجهاز رجع جاهز");

        /* ---- a wrong pinned hash fails loudly and leaves no marker ---- */
        KemetoneDownload bad = new KemetoneDownload(dir, base, new KemetoneDownload.Item[]{
                new KemetoneDownload.Item("b.npy", b.length, "00" + sha(b).substring(2))}, null);
        boolean threw = false;
        try {
            bad.fetch();
        } catch (IOException e) {
            threw = true;
        }
        check(threw, "هاش غلط بيرمي استثناء");
        check(!new File(dir, KemetoneDownload.MARKER).isFile(), "ومابيسيبش ماركر");

        /* ---- clear() removes everything ---- */
        bad.clear();
        check(!new File(dir, "b.npy").exists(), "clear() بيمسح الملفات");

        server.stop(0);
        if (failures > 0) {
            System.out.println("FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("ALL OK");
    }

    private static void serve(HttpExchange ex, byte[] body) throws IOException {
        String range = ex.getRequestHeaders().getFirst("Range");
        if (range != null) {
            rangeHeaders.add(range);
            int start = Integer.parseInt(range.replace("bytes=", "").replace("-", "").trim());
            byte[] slice = java.util.Arrays.copyOfRange(body, Math.min(start, body.length), body.length);
            ex.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + (body.length - 1) + "/" + body.length);
            ex.sendResponseHeaders(206, slice.length);
            try (OutputStream os = ex.getResponseBody()) { os.write(slice); }
            return;
        }
        ex.sendResponseHeaders(200, body.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(body); }
    }
}
