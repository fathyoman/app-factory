package com.builder.htmlapp.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * اختيار جهة الاتصال من اسم مصري.
 *
 * المشكلة اللي بتحلها: فتحي بيقول «اتصل بماما» أو «كلم محمد» أو «محمد ٢»، والاسم في جهاز
 * ممكن يكون مكتوب «أمى» أو «ماما» أو «مُحَمَّد» أو «محمد على» أو «محمد 2». البحث الحرفي بيرجع
 * «مفيش» على اسم موجود، والتخمين بيطلّع مكالمة لناس غلط. فالاختيار هنا:
 *
 *  - تطبيع عربي واحد للطرفين: تشكيل، تطويل، أ/إ/آ ← ا، ى ← ي، ة ← ه، ؤ ← و، ئ ← ي،
 *    والأرقام الهندية (٠-٩) بتبقى لاتينية. فـ«مُحَمَّد» و«محمد» و«محمد» حاجة واحدة.
 *  - مرادفات القرابة المصرية في مجموعات: «ماما» و«أمى» و«والدتى» نفس المجموعة. لو عنده الاتنين،
 *    الاتنين بيطلعوا مطابقين — والاختيار مش هنا، الصفحة بتسأل.
 *  - الأرقام: «٠١٠٠١٢٣٤٥٦٧» و«+20 100 123 4567» نفس الرقم (آخر ٩ أرقام).
 *  - صف واحد لكل (اسم + رقم): نفس الرقم متكرر في الجهاز مش اختيارين.
 *  - النتيجة: ONE (واحد بس)، MANY (لازم يسأل)، NONE (مفيش). مفيش حالة رابعة ومفيش تخمين.
 *
 * المنطق هنا نقي (مفيش أندرويد ومفيش شبكة)، عشان الاختبار يشتغل على الـJVM: ContactPickTest.
 */
public final class ContactPick {

    private ContactPick() { }

    /** اللي رجع من الاختيار: واحد، أو أكتر (يسأل)، أو مفيش. */
    public enum Kind { ONE, MANY, NONE }

    /** صف واحد من جهاز: جهة اتصال + رقم. */
    public static final class Row {
        public final String id;
        public final String name;
        public final String number;
        public final String label;

        public Row(String id, String name, String number, String label) {
            this.id = id == null ? "" : id;
            this.name = name == null ? "" : name;
            this.number = number == null ? "" : number;
            this.label = label == null ? "" : label;
        }
    }

    /** نتيجة الاختيار: النوع + الصفوف اللي بنفس أعلى درجة (مرتبة). */
    public static final class Pick {
        private final Kind kind;
        private final List<Row> rows;

        Pick(Kind kind, List<Row> rows) {
            this.kind = kind;
            this.rows = rows;
        }

        public Kind kind() { return kind; }

        public List<Row> rows() { return rows; }
    }

    /** مجموعات القرابة: كل مجموعة بتتطابق مع بعضها. الصيغ مكتوبة بعد التطبيع. */
    private static final String[][] KIN = {
        { "ماما", "امي", "مامي", "والدتي", "امى", "mom", "mother" },
        { "بابا", "ابويا", "ابي", "والدي", "دادي", "daddy", "dad", "father" },
        { "اخويا", "اخي", "اخى" },
        { "اختي", "اختيا" },
        { "جوزي", "زوجي" },
        { "مراتي", "زوجتي" },
    };

    /** أكتر من كده أسامي في سؤال واحد مش سؤال، ده قايمة. */
    private static final int MAX_ROWS = 8;

    /**
     * الأرقام اللي في النص: الأرقام الهندية بتتحول، وأي حاجة مش رقم أو + بتتشال. الـ+ بتفضل
     * بس في الأول، عشان «+20 100…» تفضل دولية و«0100…» تفضل محلية.
     */
    public static String digits(String v) {
        if (v == null) { return ""; }
        StringBuilder b = new StringBuilder(v.length());
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c >= 0x0660 && c <= 0x0669) { c = (char) ('0' + (c - 0x0660)); }
            else if (c >= 0x06F0 && c <= 0x06F9) { c = (char) ('0' + (c - 0x06F0)); }
            if (c >= '0' && c <= '9') { b.append(c); }
            else if (c == '+' && b.length() == 0) { b.append(c); }
        }
        return b.toString();
    }

    /** تطبيع عربي واحد للطرفين. الحروف اللي مش حرف ولا رقم بتبقى مسافة. */
    public static String normalize(String s) {
        if (s == null) { return ""; }
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x064B && c <= 0x0652) { continue; }      // تشكيل
            if (c == 0x0670 || c == 0x0640) { continue; }      // ألف خنجرية وتطويل
            if (c == 0x0623 || c == 0x0625 || c == 0x0622 || c == 0x0671) { c = 0x0627; } // أ إ آ ٱ
            else if (c == 0x0649) { c = 0x064A; }              // ى ← ي
            else if (c == 0x0629) { c = 0x0647; }              // ة ← ه
            else if (c == 0x0624) { c = 0x0648; }              // ؤ ← و
            else if (c == 0x0626) { c = 0x064A; }              // ئ ← ي
            else if (c >= 0x0660 && c <= 0x0669) { c = (char) ('0' + (c - 0x0660)); }
            else if (c >= 0x06F0 && c <= 0x06F9) { c = (char) ('0' + (c - 0x06F0)); }
            if (Character.isLetterOrDigit(c)) {
                b.append(Character.toLowerCase(c));
            } else {
                b.append(' ');
            }
        }
        return b.toString().replaceAll("\\s+", " ").trim();
    }

    /** رقم المجموعة اللي الكلمة بتاعتها، أو null. */
    private static String kinGroup(String normalized) {
        for (int g = 0; g < KIN.length; g++) {
            for (int i = 0; i < KIN[g].length; i++) {
                if (KIN[g][i].equals(normalized)) { return String.valueOf(g); }
            }
        }
        return null;
    }

    private static boolean hasToken(String[] tokens, String word) {
        for (int i = 0; i < tokens.length; i++) {
            if (tokens[i].equals(word)) { return true; }
            if (word.length() >= 3 && tokens[i].startsWith(word)) { return true; }
        }
        return false;
    }

    /**
     * الرقم بشكل واحد للمقارنة بين الصفوف: آخر ٩ أرقام (الدولية والمحلية بتبقى نفس الحاجة)،
     * والأرقام اللي أقل من ٩ بتفضل زي ما هي. من غير ده، «01000000001» و«+20 100 000 0001»
     * بيطلعوا اختيارين والاختيار واحد.
     */
    static String canonical(String number) {
        String d = digits(number);
        if (d.startsWith("+")) { d = d.substring(1); }
        return d.length() > 9 ? d.substring(d.length() - 9) : d;
    }

    /** درجة تطابق الرقم: 100 نفس الرقم، 95 نفس آخر ٩ أرقام، 0 مش هو. */
    static int numberScore(String qd, String nd) {
        String a = qd.startsWith("+") ? qd.substring(1) : qd;
        String b = nd.startsWith("+") ? nd.substring(1) : nd;
        if (a.isEmpty() || b.isEmpty()) { return 0; }
        if (a.equals(b)) { return 100; }
        int n = Math.min(9, Math.min(a.length(), b.length()));
        if (n >= 7 && a.regionMatches(a.length() - n, b, b.length() - n, n)) { return 95; }
        return 0;
    }

    /** درجة تطابق الاسم: 100 نفس الاسم، 90 نفس مجموعة القرابة، وبعدها البداية والكلمات والجزء. */
    static int nameScore(String qn, String name) {
        String nn = normalize(name);
        if (qn.isEmpty() || nn.isEmpty()) { return 0; }
        if (nn.equals(qn)) { return 100; }
        String qk = kinGroup(qn);
        if (qk != null && qk.equals(kinGroup(nn))) { return 90; }
        if (nn.startsWith(qn)) { return 70; }
        String[] nw = nn.split(" ");
        String[] qw = qn.split(" ");
        boolean all = true;
        for (int i = 0; i < qw.length; i++) {
            if (!hasToken(nw, qw[i])) { all = false; break; }
        }
        if (all) { return qw.length > 1 ? 80 : 65; }
        if (qn.length() >= 3 && nn.contains(qn)) { return 45; }
        return 0;
    }

    /**
     * الاختيار نفسه. بيرجع أعلى درجة بس: صف واحد → ONE، صفين أو أكتر بنفس الدرجة → MANY.
     * الأسماء المتساوية بتتساب كلها للصفحة، مش بناخد أول واحد.
     */
    public static Pick pick(String query, List<Row> rows) {
        String qn = normalize(query);
        String qd = digits(query);
        List<Row> best = new ArrayList<>();
        int bestScore = 0;
        Map<String, Boolean> seen = new LinkedHashMap<>();
        if (rows != null) {
            for (int i = 0; i < rows.size(); i++) {
                Row r = rows.get(i);
                if (r == null) { continue; }
                String key = canonical(r.number) + "|" + normalize(r.name);
                if (seen.containsKey(key)) { continue; }
                seen.put(key, Boolean.TRUE);
                int s = 0;
                if (qd.length() >= 5) { s = numberScore(qd, digits(r.number)); }
                if (s == 0) { s = nameScore(qn, r.name); }
                if (s <= 0) { continue; }
                if (s > bestScore) {
                    bestScore = s;
                    best.clear();
                    best.add(r);
                } else if (s == bestScore) {
                    best.add(r);
                }
            }
        }
        if (best.isEmpty()) { return new Pick(Kind.NONE, new ArrayList<Row>()); }
        if (best.size() > MAX_ROWS) { best = new ArrayList<>(best.subList(0, MAX_ROWS)); }
        return new Pick(best.size() == 1 ? Kind.ONE : Kind.MANY, best);
    }
}
