package com.builder.htmlapp.theme;

import android.content.Context;
import android.webkit.JavascriptInterface;
import com.builder.htmlapp.access.TrustedCaller;

/**
 * The only door between the page and the registry. The page owns the painting; this owns the
 * choice, so a skin survives a restart and the splash knows about it before the page loads.
 *
 * Exposed to the web layer as "NovaTheme".
 */
public final class NovaThemeBridge {
    private final TrustedCaller trusted;
    private final Context ctx;

    public NovaThemeBridge(Context ctx, TrustedCaller trusted) {
        this.trusted = trusted;
        this.ctx = ctx.getApplicationContext();
    }

    /** الثيمات المبنيّة + اللي جاية من حزم مثبتة، في قايمة واحدة للصفحة. */
    private java.util.List<NovaTheme> allThemes() {
        java.util.List<NovaTheme> out = new java.util.ArrayList<>(NovaThemes.all());
        out.addAll(packThemes().getThemes());
        return out;
    }

    private NovaTheme theme(String id) {
        if (NovaThemes.has(id)) return NovaThemes.get(id);
        for (NovaTheme t : packThemes().getThemes()) if (t.id.equals(id)) return t;
        return null;
    }

    /**
     * ثيمات الحزم: `packs/<id>/current/theme.json` — نفس مكان تثبيت الحزم. القراءة محدودة
     * بالحجم وبالاسم، والحزمة اللي ملفها بايظ بتتشال بسببها في NovaThemePacks مش هنا.
     */
    private NovaThemePacks.Loaded packThemes() {
        final java.io.File root = new java.io.File(ctx.getFilesDir(), "packs");
        return NovaThemePacks.INSTANCE.load(
            () -> {
                java.util.List<String> ids = new java.util.ArrayList<>();
                java.io.File[] kids = root.listFiles();
                if (kids != null) {
                    for (java.io.File f : kids) if (f.isDirectory()) ids.add(f.getName());
                }
                return ids;
            },
            (pack, name) -> {
                java.io.File f = new java.io.File(new java.io.File(new java.io.File(root, pack), "current"), name);
                if (!f.isFile() || f.length() <= 0 || f.length() > 256 * 1024) return null;
                try {
                    byte[] data = new byte[(int) f.length()];
                    java.io.FileInputStream in = new java.io.FileInputStream(f);
                    try {
                        int off = 0;
                        while (off < data.length) {
                            int r = in.read(data, off, data.length - off);
                            if (r <= 0) break;
                            off += r;
                        }
                    } finally {
                        in.close();
                    }
                    return new String(data, "UTF-8");
                } catch (Throwable t) {
                    return null;
                }
            }
        );
    }

    @JavascriptInterface
    public String current() {
        if (!trusted.ok()) return "";
        return NovaThemeStore.id(ctx);
    }

    @JavascriptInterface
    public String ids() {
        if (!trusted.ok()) return "";
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (NovaTheme t : allThemes()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(quote(t.id));
        }
        return sb.append(']').toString();
    }

    /** Names and bar colours for the picker, so the page does not keep a second copy of the list. */
    @JavascriptInterface
    public String list() {
        if (!trusted.ok()) return "";
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (NovaTheme t : allThemes()) {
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
    public String tokens(String id) {
        if (!trusted.ok()) return "";
        NovaTheme t = theme(id);
        if (t == null) return "{}";
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (java.util.Map.Entry<String, String> e : t.tokens.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            String value = e.getValue();
            if ("glow".equals(e.getKey())) {
                String preset = NovaThemeStore.background(ctx);
                if (!"none".equals(preset)) value = NovaThemeStore.backgroundGlow(preset);
            } else if ("bg".equals(e.getKey())) {
                String customBase = NovaThemeStore.backgroundBase(NovaThemeStore.background(ctx));
                if (!customBase.isEmpty()) value = customBase;
            }
            sb.append(quote(e.getKey())).append(':').append(quote(value));
        }
        return sb.append('}').toString();
    }

    /** Persists one of the built-in original custom chat backgrounds. */
    @JavascriptInterface
    public String setBackgroundPreset(String preset) {
        if (!trusted.ok()) return "";
        boolean ok = NovaThemeStore.setBackground(ctx, preset);
        return ok ? NovaThemeStore.background(ctx) : "";
    }

    @JavascriptInterface
    public String backgroundPreset() {
        if (!trusted.ok()) return "";
        return NovaThemeStore.background(ctx);
    }

    /** Persists a skin. Returns the id that is now in force. */
    @JavascriptInterface
    public String set(String id) {
        if (!trusted.ok()) return "";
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
