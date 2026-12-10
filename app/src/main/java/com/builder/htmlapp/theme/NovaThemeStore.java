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
}
