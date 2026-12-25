package com.builder.htmlapp.apk;

import org.junit.Assert;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * بوابة الفحص قبل التسطيب: قرارها هنا، والاختبارات على القرار مش على الكود اللي حواليه.
 *
 * اللي بيتأكد: كل بند بيرفض لوحده (توقيع، نسخة، صفحة، دالة اختفت)، وإن الصفحة بتتقري من zip
 * حقيقي، وإن «مش قادر أتأكد» = رفض مش قبول. اللي مش هنا: الخدمة اللي بتنزّل (بتتقاس على الجهاز).
 */
public class ApkGateTest {

    private static final String PAGE = "assets/www/app.html";

    private static String bigPage(String extra) {
        StringBuilder b = new StringBuilder();
        b.append("<html><body><script>\n");
        b.append("async function send(source){}\n");
        b.append("function nvApkGate(ab){}\n");
        b.append("function nvMemLayerRender(){}\n");
        b.append(extra);
        b.append("\n</script></body></html>\n");
        while (b.length() < ApkGate.MIN_PAGE_BYTES + 100) b.append("<!-- padding -->\n");
        return b.toString();
    }

    private static ApkGate.Verdict ok() {
        return ApkGate.check("com.fathyoman.aiagent", "com.fathyoman.aiagent", 1339, 1338,
                Arrays.asList("896f488a5be06beb38c2419c9c4797016bffd1d410a3dae3811556ddec5968a7"),
                Arrays.asList("896f488a5be06beb38c2419c9c4797016bffd1d410a3dae3811556ddec5968a7"),
                bigPage(""), bigPage(""));
    }

    @Test
    public void aGoodPackagePasses() {
        ApkGate.Verdict v = ok();
        Assert.assertTrue(v.reason(), v.ok);
        Assert.assertTrue(v.why.isEmpty());
        Assert.assertTrue(v.report().contains("مطابقة"));
    }

    @Test
    public void aDifferentSignatureIsRefused() {
        ApkGate.Verdict v = ApkGate.check("com.fathyoman.aiagent", "com.fathyoman.aiagent", 1339, 1338,
                Collections.singletonList("deadbeef"), Collections.singletonList("896f488a"),
                bigPage(""), bigPage(""));
        Assert.assertFalse(v.ok);
        Assert.assertTrue(v.reason().contains("التوقيع مختلف"));
    }

    @Test
    public void aPackageWithoutSignatureIsRefused() {
        ApkGate.Verdict v = ApkGate.check("com.fathyoman.aiagent", "com.fathyoman.aiagent", 1339, 1338,
                Collections.<String>emptyList(), Collections.singletonList("896f488a"),
                bigPage(""), bigPage(""));
        Assert.assertFalse(v.ok);
        Assert.assertTrue(v.reason().contains("من غير توقيع"));
    }

    @Test
    public void anOlderOrEqualVersionIsRefused() {
        ApkGate.Verdict older = ApkGate.check("com.fathyoman.aiagent", "com.fathyoman.aiagent", 1337, 1338,
                Collections.singletonList("a"), Collections.singletonList("a"), bigPage(""), bigPage(""));
        Assert.assertFalse(older.ok);
        Assert.assertTrue(older.reason().contains("أقدم"));

        ApkGate.Verdict same = ApkGate.check("com.fathyoman.aiagent", "com.fathyoman.aiagent", 1338, 1338,
                Collections.singletonList("a"), Collections.singletonList("a"), bigPage(""), bigPage(""));
        Assert.assertFalse(same.ok);
        Assert.assertTrue(same.reason().contains("نفس نسخة"));
    }

    @Test
    public void aPackageWithoutThePageIsRefused() {
        ApkGate.Verdict v = ApkGate.check("com.fathyoman.aiagent", "com.fathyoman.aiagent", 1339, 1338,
                Collections.singletonList("a"), Collections.singletonList("a"), null, bigPage(""));
        Assert.assertFalse(v.ok);
        Assert.assertTrue(v.reason().contains("مفيش صفحة"));
    }

    @Test
    public void aFunctionThatDisappearedIsNamed() {
        String next = bigPage("").replace("function nvMemLayerRender(){}", "");
        ApkGate.Verdict v = ApkGate.check("com.fathyoman.aiagent", "com.fathyoman.aiagent", 1339, 1338,
                Collections.singletonList("a"), Collections.singletonList("a"), next, bigPage(""));
        Assert.assertFalse(v.ok);
        Assert.assertTrue(v.reason(), v.reason().contains("nvMemLayerRender"));
        Assert.assertEquals(Arrays.asList("nvMemLayerRender"), ApkGate.missingFunctions(bigPage(""), next));
    }

    @Test
    public void aTruncatedPageIsRefused() {
        String next = bigPage("").replace("</html>", "");
        ApkGate.Verdict v = ApkGate.check("com.fathyoman.aiagent", "com.fathyoman.aiagent", 1339, 1338,
                Collections.singletonList("a"), Collections.singletonList("a"), next, bigPage(""));
        Assert.assertFalse(v.ok);
        Assert.assertTrue(v.reason().contains("ناقصة الآخر"));
    }

    @Test
    public void notBeingAbleToReadTheRunningVersionIsARefusal() {
        ApkGate.Verdict v = ApkGate.check("com.fathyoman.aiagent", "com.fathyoman.aiagent", 1339, 0,
                Collections.singletonList("a"), Collections.singletonList("a"), bigPage(""), bigPage(""));
        Assert.assertFalse(v.ok);
        Assert.assertTrue(v.reason().contains("مش عارف رقم النسخة"));
    }

    @Test
    public void thePageIsReadOutOfARealZip() throws Exception {
        File f = File.createTempFile("nova-gate", ".apk");
        ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f));
        z.putNextEntry(new ZipEntry(PAGE));
        z.write(bigPage("").getBytes("UTF-8"));
        z.closeEntry();
        z.putNextEntry(new ZipEntry("classes.dex"));
        z.write(new byte[]{1, 2, 3});
        z.closeEntry();
        z.close();
        String page = ApkGate.pageOf(f);
        Assert.assertNotNull(page);
        Assert.assertTrue(page.contains("nvApkGate"));
        Assert.assertTrue(ApkGate.functions(page).contains("send"));
        f.delete();

        File none = File.createTempFile("nova-gate-empty", ".apk");
        ZipOutputStream z2 = new ZipOutputStream(new FileOutputStream(none));
        z2.putNextEntry(new ZipEntry("classes.dex"));
        z2.write(new byte[]{1});
        z2.closeEntry();
        z2.close();
        Assert.assertNull(ApkGate.pageOf(none));
        none.delete();
    }

    @Test
    public void theReportCarriesTheNumbers() {
        List<String> lines = ok().lines;
        String all = lines.toString();
        Assert.assertTrue(all.contains("1339"));
        Assert.assertTrue(all.contains("1338"));
        Assert.assertTrue(all.contains("التوقيع"));
    }

    /** المسارات اللي مابتوصلش لـcheck أصلًا (ملف مش مقروء / مش APK) لازم ترفض بسبب واضح. */
    @Test
    public void anUnreadableFileIsRefusedWithAReason() {
        ApkGate.Verdict v = ApkGate.reject("الملف مش APK سليم — مش هثبته");
        Assert.assertFalse(v.ok);
        Assert.assertTrue(v.reason().contains("مش APK سليم"));
        Assert.assertTrue(v.report().contains("مرفوضة"));
    }
}
