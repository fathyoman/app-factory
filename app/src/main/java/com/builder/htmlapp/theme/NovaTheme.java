package com.builder.htmlapp.theme;
import java.util.LinkedHashMap;
import java.util.Map;
/**
 * One selectable skin: identity, the two system-bar colours, the splash colour, and the full token
 * set the web layer paints with. Tokens are CSS values on purpose - the page applies them as custom
 * properties, so a skin never needs a stylesheet of its own.
 */
public final class NovaTheme {
    public final String id;
    public final String nameAr;
    public final String nameEn;
    public final int statusBar;
    public final int navBar;
    public final int splash;
    public final Map<String, String> tokens;

    NovaTheme(String id, String nameAr, String nameEn, int statusBar, int navBar, int splash,
              Map<String, String> tokens) {
        this.id = id;
        this.nameAr = nameAr;
        this.nameEn = nameEn;
        this.statusBar = statusBar;
        this.navBar = navBar;
        this.splash = splash;
        this.tokens = tokens;
    }

    public String token(String key) {
        String v = tokens.get(key);
        return v == null ? "" : v;
    }
}
