package com.builder.htmlapp.theme;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Where the chosen skin lives. One key, one file. The default is whatever the app already looks
 * like, so a fresh install and an install that never opens the picker are the same picture.
 */
public final class NovaThemeStore {
    private static final String FILE = "nova_theme_v1";
    private static final String KEY = "theme_id";
    private static final String BACKGROUND_KEY = "custom_background";

    private NovaThemeStore() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** The persisted skin, or the default when nothing valid is stored. */
    public static String id(Context ctx) {
        String id;
        try {
            id = prefs(ctx).getString(KEY, NovaThemes.DEFAULT);
        } catch (Exception e) {
            return NovaThemes.DEFAULT;
        }
        return NovaThemes.has(id) ? id : NovaThemes.DEFAULT;
    }

    public static NovaTheme theme(Context ctx) {
        return NovaThemes.get(id(ctx));
    }

    /** Persists a skin. Unknown ids are refused so a bad call cannot leave the app unstyled. */
    public static boolean set(Context ctx, String id) {
        if (!NovaThemes.has(id)) return false;
        try {
            prefs(ctx).edit().putString(KEY, id).apply();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** A small, fixed allow-list of original chat backgrounds; no arbitrary CSS or remote URL. */
    public static String background(Context ctx) {
        try { return prefs(ctx).getString(BACKGROUND_KEY, "none"); }
        catch (Exception e) { return "none"; }
    }

    public static boolean setBackground(Context ctx, String preset) {
        if (preset == null) return false;
        String p = preset.trim().toLowerCase(java.util.Locale.ROOT);
        if (!("none".equals(p) || "aurora".equals(p) || "ocean".equals(p)
                || "sunset".equals(p) || "forest".equals(p) || "nebula".equals(p))) return false;
        try { prefs(ctx).edit().putString(BACKGROUND_KEY, p).apply(); return true; }
        catch (Exception e) { return false; }
    }

    public static String backgroundGlow(String preset) {
        if ("aurora".equals(preset)) return "radial-gradient(120% 65% at 12% 0%,rgba(40,220,190,.28),transparent 62%),radial-gradient(100% 60% at 92% 8%,rgba(90,90,255,.34),transparent 65%),linear-gradient(145deg,#071522,#10102b 58%,#071018)";
        if ("ocean".equals(preset)) return "radial-gradient(100% 60% at 80% 0%,rgba(0,180,220,.28),transparent 62%),linear-gradient(145deg,#061b2b,#092d45 58%,#071522)";
        if ("sunset".equals(preset)) return "radial-gradient(100% 60% at 85% 0%,rgba(255,130,90,.30),transparent 62%),linear-gradient(145deg,#211126,#48213c 58%,#111426)";
        if ("forest".equals(preset)) return "radial-gradient(100% 60% at 80% 0%,rgba(100,190,110,.24),transparent 62%),linear-gradient(145deg,#071b16,#102b25 58%,#081410)";
        if ("nebula".equals(preset)) return "radial-gradient(90% 55% at 18% 5%,rgba(170,90,255,.28),transparent 65%),radial-gradient(90% 55% at 85% 75%,rgba(30,120,255,.22),transparent 65%),linear-gradient(145deg,#100b20,#17112c 58%,#070b18)";
        return "none";
    }

    public static String backgroundBase(String preset) {
        if ("ocean".equals(preset)) return "#061b2b";
        if ("sunset".equals(preset)) return "#211126";
        if ("forest".equals(preset)) return "#071b16";
        if ("nebula".equals(preset)) return "#100b20";
        if ("aurora".equals(preset)) return "#071522";
        return "";
    }
}
