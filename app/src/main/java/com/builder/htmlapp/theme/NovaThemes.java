package com.builder.htmlapp.theme;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
/**
 * The one theme registry. Six skins plus the look the app already ships, which stays the default so
 * an install that never opens the picker renders exactly what it renders today.
 *
 * Adding a skin: append a theme() call, add its id to the page's picker list is NOT needed - the page
 * asks this registry for ids and tokens. Keep the token keys identical; a missing key paints empty.
 */
public final class NovaThemes {
    public static final String DEFAULT = "classic";
    private static final Map<String, NovaTheme> BY_ID = new LinkedHashMap<>();
    private static final List<NovaTheme> ORDER = new ArrayList<>();

    static {
        theme("classic", "الوضع الحالي", "Current", 0xFF0F172A, 0xFF0F172A, 0xFF0F172A,
                t("accent-ink", "#4f8cff", "bar-text", "#e3e3e3", "bar-dim", "#9aa0a6", "bg", "#0f172a", "bar", "#1e1f20", "surface", "#1e1f20", "surface-2", "#131314", "line", "#2a2b2d", "text", "#e3e3e3", "dim", "#9aa0a6", "accent", "#4f8cff", "accent2", "#a56bff", "on-accent", "#0b1020", "radius", "22px", "radius-sm", "14px", "pill", "28px", "send-r", "50%", "font", "sans-serif", "title", "sans-serif", "fs", "16px", "border-w", "0px", "shadow", "none", "ic-w", "1.8", "ic-cap", "round", "ic-join", "round", "motion", "180ms", "glow", "none", "tile", "transparent", "tile-r", "0px"));
        theme("1-orbit", "هالة", "Orbit", 0xFF04060E, 0xFF04060E, 0xFF04060E,
                t("accent-ink", "#8ff0ff", "bar-text", "#dcecff", "bar-dim", "#7f9cc4", "bg", "#04060e", "bar", "#081020", "surface", "#0b1626", "surface-2", "#0f1d30", "line", "rgba(143,240,255,.16)", "text", "#dcecff", "dim", "#7f9cc4", "accent", "#8ff0ff", "accent2", "#b79bff", "on-accent", "#04121c", "radius", "24px", "radius-sm", "16px", "pill", "999px", "send-r", "50%", "font", "system-ui,-apple-system,'Segoe UI',sans-serif", "title", "system-ui,sans-serif", "fs", "15.5px", "border-w", "1px", "shadow", "0 0 0 1px rgba(143,240,255,.10),0 10px 34px rgba(4,12,24,.9)", "ic-w", "1.5", "ic-cap", "round", "ic-join", "round", "motion", "320ms", "glow", "radial-gradient(120% 46% at 88% -8%,rgba(88,120,255,.34),transparent 62%),radial-gradient(80% 38% at 6% 6%,rgba(180,90,255,.22),transparent 66%),radial-gradient(90% 34% at 50% 106%,rgba(0,220,255,.16),transparent 68%)", "tile", "rgba(143,240,255,.10)", "tile-r", "50%"));
        theme("2-console", "لوحة التحكم", "Console", 0xFF070A08, 0xFF050806, 0xFF070A08,
                t("accent-ink", "#b6ff3d", "bar-text", "#c9ff9e", "bar-dim", "#6f8f74", "bg", "#070a08", "bar", "#0a100c", "surface", "#0d130f", "surface-2", "#0a100c", "line", "rgba(150,255,120,.20)", "text", "#dbe8db", "dim", "#6f8f74", "accent", "#b6ff3d", "accent2", "#7fc22e", "on-accent", "#050806", "radius", "2px", "radius-sm", "2px", "pill", "4px", "send-r", "2px", "font", "system-ui,'Segoe UI',sans-serif", "title", "ui-monospace,'Droid Sans Mono',monospace,system-ui,sans-serif", "fs", "14.5px", "border-w", "1px", "shadow", "none", "ic-w", "1.3", "ic-cap", "butt", "ic-join", "miter", "motion", "120ms", "glow", "linear-gradient(180deg,#0a100c,#070a08 55%,#060907)", "tile", "rgba(150,255,120,.08)", "tile-r", "2px"));
        theme("3-bold", "جسور", "Bold", 0xFF0B0B0C, 0xFF0B0B0C, 0xFFF2F1EA,
                t("accent-ink", "#b32a00", "bar-text", "#f2f1ea", "bar-dim", "#8a8a85", "bg", "#f2f1ea", "bar", "#0b0b0c", "surface", "#ffffff", "surface-2", "#f2f1ea", "line", "#0b0b0c", "text", "#0b0b0c", "dim", "#6b6b66", "accent", "#ff3b00", "accent2", "#9dff3c", "on-accent", "#0b0b0c", "radius", "0px", "radius-sm", "0px", "pill", "0px", "send-r", "0px", "font", "'Cairo','Noto Kufi Arabic',system-ui,sans-serif", "title", "'Cairo','Noto Kufi Arabic',system-ui,sans-serif", "fs", "17px", "border-w", "3px", "shadow", "6px 6px 0 #0b0b0c", "ic-w", "2.6", "ic-cap", "square", "ic-join", "miter", "motion", "90ms", "glow", "none", "tile", "#0b0b0c", "tile-r", "0px"));
        theme("4-manuscript", "مخطوطة", "Manuscript", 0xFF160F1F, 0xFF191122, 0xFF160F1F,
                t("accent-ink", "#d9b978", "bar-text", "#f0e7d7", "bar-dim", "#8b7f96", "bg", "#160f1f", "bar", "#191122", "surface", "#1e1526", "surface-2", "#191122", "line", "rgba(217,185,120,.30)", "text", "#f0e7d7", "dim", "#8b7f96", "accent", "#d9b978", "accent2", "#c494ff", "on-accent", "#160f1f", "radius", "8px", "radius-sm", "5px", "pill", "999px", "send-r", "50%", "font", "'Noto Naskh Arabic','Amiri',serif", "title", "'Noto Naskh Arabic','Amiri',serif", "fs", "17px", "border-w", "1px", "shadow", "0 6px 22px rgba(8,4,12,.55)", "ic-w", "1.1", "ic-cap", "round", "ic-join", "round", "motion", "260ms", "glow", "radial-gradient(70% 30% at 50% -6%,rgba(196,148,255,.12),transparent 62%),radial-gradient(70% 28% at 50% 104%,rgba(217,185,120,.12),transparent 70%)", "tile", "rgba(217,185,120,.12)", "tile-r", "3px"));
        theme("5-glass", "زجاج", "Glass", 0xFFEEF1F9, 0xFFEEF1F9, 0xFFEEF1F9,
                t("accent-ink", "#3f57c8", "bar-text", "#1b2233", "bar-dim", "#5a6478", "bg", "#eef1f9", "bar", "rgba(255,255,255,.62)", "surface", "rgba(255,255,255,.66)", "surface-2", "rgba(255,255,255,.5)", "line", "rgba(255,255,255,.9)", "text", "#1b2233", "dim", "#5a6478", "accent", "#7d9bff", "accent2", "#b98cff", "on-accent", "#101828", "radius", "20px", "radius-sm", "14px", "pill", "999px", "send-r", "50%", "font", "system-ui,'Segoe UI',sans-serif", "title", "system-ui,sans-serif", "fs", "15px", "border-w", "1px", "shadow", "0 10px 26px rgba(90,110,160,.18)", "ic-w", "1.7", "ic-cap", "round", "ic-join", "round", "motion", "220ms", "glow", "radial-gradient(46% 34% at 88% -6%,#bcd0ff,transparent 70%),radial-gradient(46% 34% at 6% 92%,#ffd3e6,transparent 70%),radial-gradient(40% 30% at 84% 60%,#c7f0ff,transparent 70%)", "tile", "rgba(255,255,255,.7)", "tile-r", "12px"));
        theme("6-precision", "دقّة", "Precision", 0xFF000000, 0xFF000000, 0xFF000000,
                t("accent-ink", "#ffffff", "bar-text", "#ffffff", "bar-dim", "#9a9a9a", "bg", "#000000", "bar", "#000000", "surface", "#0a0a0a", "surface-2", "#000000", "line", "#1c1c1c", "text", "#f4f4f4", "dim", "#8f8f8f", "accent", "#ffffff", "accent2", "#cfcfcf", "on-accent", "#000000", "radius", "0px", "radius-sm", "0px", "pill", "0px", "send-r", "0px", "font", "ui-monospace,'Droid Sans Mono',monospace,system-ui,sans-serif", "title", "ui-monospace,'Droid Sans Mono',monospace,system-ui,sans-serif", "fs", "14px", "border-w", "1px", "shadow", "none", "ic-w", "1.1", "ic-cap", "butt", "ic-join", "miter", "motion", "0ms", "glow", "none", "tile", "transparent", "tile-r", "0px"));
    }

    private static Map<String, String> t(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private static void theme(String id, String ar, String en, int sb, int nb, int sp, Map<String, String> tok) {
        NovaTheme t = new NovaTheme(id, ar, en, sb, nb, sp, tok);
        BY_ID.put(id, t);
        ORDER.add(t);
    }

    public static List<NovaTheme> all() { return new ArrayList<>(ORDER); }

    public static boolean has(String id) { return id != null && BY_ID.containsKey(id); }

    public static NovaTheme get(String id) {
        NovaTheme t = id == null ? null : BY_ID.get(id);
        return t == null ? BY_ID.get(DEFAULT) : t;
    }
}
