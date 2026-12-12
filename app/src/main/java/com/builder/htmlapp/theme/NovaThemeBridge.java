package com.builder.htmlapp.theme;

import android.content.Context;
import android.webkit.JavascriptInterface;
import com.builder.htmlapp.access.BridgeSession;

/**
 * The only door between the page and the registry. The page owns the painting; this owns the
 * choice, so a skin survives a restart and the splash knows about it before the page loads.
 *
 * Exposed to the web layer as "NovaTheme".
 */
public final class NovaThemeBridge {
    private final BridgeSession trusted;
    private final Context ctx;

    public NovaThemeBridge(Context ctx, BridgeSession trusted) {
        this.trusted = trusted;
        this.ctx = ctx.getApplicationContext();
    }

    @JavascriptInterface
    public String current(String session) {
        if (!trusted.isTrustedOrigin(session)) return "";
        return NovaThemeStore.id(ctx);
    }

    @JavascriptInterface
    public String ids(String session) {
        if (!trusted.isTrustedOrigin(session)) return "";
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (NovaTheme t : NovaThemes.all()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(quote(t.id));
        }
        return sb.append(']').toString();
    }

    /** Names and bar colours for the picker, so the page does not keep a second copy of the list. */
    @JavascriptInterface
    public String list(String session) {
        if (!trusted.isTrustedOrigin(session)) return "";
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (NovaTheme t : NovaThemes.all()) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"id\":").append(quote(t.id))
              .append(",\"ar\":").append(quote(t.nameAr))
              .append(",\"en\":").append(quote(t.nameEn))
              .append(",\"statusBar\":").append(quote(hex(t.statusBar)))
              .append(",\"navBar\":").append(quote(hex(t.navBar)))
              .append(",\"splash\":").append(quote(hex(t.splash)))
              .append('}');
        }
        return sb.append(']').toString();
    }

    /** The token map for one skin, as {"bg":"#04060e", ...}. Empty object for an unknown id. */
    @JavascriptInterface
    public String tokens(String session, String id) {
        if (!trusted.isTrustedOrigin(session)) return "";
        if (!NovaThemes.has(id)) return "{}";
        NovaTheme t = NovaThemes.get(id);
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (java.util.Map.Entry<String, String> e : t.tokens.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(quote(e.getKey())).append(':').append(quote(e.getValue()));
        }
        return sb.append('}').toString();
    }

    /** Persists a skin. Returns the id that is now in force. */
    @JavascriptInterface
    public String set(String session, String id) {
        if (!trusted.isTrustedOrigin(session)) return "";
        NovaThemeStore.set(ctx, id);
        return NovaThemeStore.id(ctx);
    }

    private static String hex(int c) {
        return String.format("#%06X", 0xFFFFFF & c);
    }

    private static String quote(String s) {
        if (s == null) return "\"\"";
        StringBuilder b = new StringBuilder(s.length() + 2);
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.append('"').toString();
    }
}
