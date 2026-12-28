package com.builder.htmlapp;

/**
 * مكان المسار اللي الموديل كتبه على الموبايل فعلًا.
 *
 * <p>٢٨ ديسمبر: فتحي جرّب {@code persona.json}، وملف من منتقي الملفات، و
 * {@code /storage/emulated/0/Download/}، وكلهم رجعوا «مفيش ملف على المسار ده». السبب إن
 * {@code readFileNow} كان بياخد النص زي ما هو ويحطه في {@code java.io.File}: الاسم المجرد مش
 * مسار أصلًا، و{@code /sdcard} مش اسم التخزين الحقيقي على النسخ الجديدة، والمجلد مش ملف.
 *
 * <p>الفصل ده نقي (java.io بس، مفيش أندرويد) عشان الاختبار يشتغل على الـJVM من غير جهاز،
 * و{@code MainActivity} هو اللي بيديله المجلدات الحقيقية اللي على التليفون.
 */
public final class NovaFilePaths {

    private NovaFilePaths() { }

    /** أسماء التخزين اللي الناس والموديلات بيكتبوها، والمسار الحقيقي اللي أندرويد بيرد عليه. */
    private static final String[][] ALIASES = {
        {"/sdcard", "/storage/emulated/0"},
        {"/mnt/sdcard", "/storage/emulated/0"},
        {"/storage/sdcard0", "/storage/emulated/0"},
        {"/storage/self/primary", "/storage/emulated/0"},
        {"/storage/emulated/legacy", "/storage/emulated/0"}
    };

    /** المسار بعد التصحيح: شرطة زيادة في الآخر بتتشال، و{@code /sdcard} بيبقى التخزين الحقيقي. */
    public static String expand(String raw) {
        if (raw == null) { return ""; }
        String p = raw.trim();
        if (p.isEmpty()) { return ""; }
        /* الشرطة المائلة العكسية: بعض الموديلات بتكتب Download\notes.txt. على أندرويد دي مش فاصل. */
        p = p.replace('\\', '/');
        /* سلاش متكرر: //storage//emulated//0 بيبقى /storage/emulated/0. */
        p = p.replaceAll("/{2,}", "/");
        while (p.length() > 1 && p.endsWith("/")) { p = p.substring(0, p.length() - 1); }
        for (int i = 0; i < ALIASES.length; i++) {
            String from = ALIASES[i][0];
            if (p.equals(from)) { return ALIASES[i][1]; }
            if (p.startsWith(from + "/")) { return ALIASES[i][1] + p.substring(from.length()); }
        }
        return p;
    }

    /** content:// وfile:// مش مسارات على القرص: ليهم ContentResolver، والفرق بيفرق في الرسالة. */
    public static boolean isContentUri(String raw) {
        if (raw == null) { return false; }
        String p = raw.trim().toLowerCase(java.util.Locale.US);
        return p.startsWith("content://") || p.startsWith("file://");
    }

    /**
     * المسارات اللي هنجربها بالترتيب لمسار واحد كتبه الموديل.
     *
     * <p>مسار مطلق (بيبدأ بـ{@code /}) بيتجرب زي ما هو بس. اسم مجرد أو مسار نسبي مش بيوصّل
     * لحاجة على أندرويد، فبيتجرب في التنزيلات، وبعدها في مجلد التطبيق، وبعدها على التخزين
     * الرئيسي — وده اللي بيخلي {@code notes.txt} و{@code Download/notes.txt} يشتغلوا.
     */
    public static String[] candidates(String raw, String downloadsDir, String appFilesDir) {
        String p = expand(raw);
        if (p.isEmpty()) { return new String[0]; }
        if (p.startsWith("/")) { return new String[] { p }; }
        java.util.ArrayList<String> out = new java.util.ArrayList<String>();
        if (downloadsDir != null && !downloadsDir.trim().isEmpty()) {
            out.add(trimSlash(downloadsDir) + "/" + p);
        }
        if (appFilesDir != null && !appFilesDir.trim().isEmpty()) {
            String app = trimSlash(appFilesDir) + "/" + p;
            if (!out.contains(app)) { out.add(app); }
        }
        String shared = "/storage/emulated/0/" + p;
        if (!out.contains(shared)) { out.add(shared); }
        return out.toArray(new String[0]);
    }

    /** أول مسار موجود فعلًا (ملف أو مجلد)، أو null لو مفيش ولا واحد. */
    public static java.io.File firstExisting(String[] candidates) {
        if (candidates == null) { return null; }
        for (int i = 0; i < candidates.length; i++) {
            if (candidates[i] == null || candidates[i].isEmpty()) { continue; }
            java.io.File f = new java.io.File(candidates[i]);
            if (f.exists()) { return f; }
        }
        return null;
    }

    /** أسماء محتويات مجلد، مرتّبة، وبسقف — عشان الرسالة تفضل رسالة مش جرد. */
    public static java.util.List<String> listNames(java.io.File dir, int max) {
        java.util.ArrayList<String> out = new java.util.ArrayList<String>();
        if (dir == null || !dir.isDirectory()) { return out; }
        String[] names = dir.list();
        if (names == null) { return out; }
        java.util.Arrays.sort(names);
        int cap = max <= 0 ? names.length : Math.min(max, names.length);
        for (int i = 0; i < cap; i++) {
            String n = names[i];
            java.io.File child = new java.io.File(dir, n);
            out.add(child.isDirectory() ? (n + "/") : n);
        }
        return out;
    }

    public static String join(String[] parts, String sep) {
        if (parts == null || parts.length == 0) { return ""; }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) { b.append(sep); }
            b.append(parts[i]);
        }
        return b.toString();
    }

    public static String join(java.util.List<String> parts, String sep) {
        if (parts == null || parts.isEmpty()) { return ""; }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) { b.append(sep); }
            b.append(parts.get(i));
        }
        return b.toString();
    }

    /**
     * هل المسار ده محتاج صلاحية «الوصول لكل الملفات» قبل ما نحاول نقراه؟
     *
     * <p>٢٨ ديسمبر: بوابة الصلاحية كانت بتتنفذ قبل محاولة الـassets، فمسار زي
     * {@code www/nova-skills.js} — ملف جوه التطبيق نفسه — كان بيترد عليه «التطبيق مش عنده وصول
     * لكل الملفات» وهو مش محتاج صلاحية أصلًا. الـassets بتتقرا بالـAssetManager، والصلاحية
     * مالهاش دعوة بيها؛ الصلاحية للتخزين بس.
     *
     * @param path            المسار اللي الموديل كتبه
     * @param contentUri      المسار content:// أو file://
     * @param insideApp       المسار جوه مجلدات التطبيق
     * @param assetExists     المسار موجود جوه الـAPK
     * @param canReadAllFiles الصلاحية مفتوحة
     */
    public static boolean needsStoragePermission(String path, boolean contentUri, boolean insideApp,
                                                 boolean assetExists, boolean canReadAllFiles) {
        if (path == null || path.trim().isEmpty()) { return false; }
        if (contentUri || insideApp || assetExists) { return false; }
        return !canReadAllFiles;
    }

    private static String trimSlash(String s) {
        String t = s == null ? "" : s.trim();
        while (t.length() > 1 && t.endsWith("/")) { t = t.substring(0, t.length() - 1); }
        return t;
    }
}
