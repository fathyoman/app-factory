package com.builder.htmlapp.access;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.function.BooleanSupplier;

/** Capability for one WebView lifetime. Never export it through a JavascriptInterface method. */
public final class BridgeSession {
    private final BooleanSupplier localPage;
    private final String secret;
    private final byte[] secretBytes;
    private volatile boolean closed;

    public BridgeSession(BooleanSupplier localPage) {
        this.localPage = localPage;
        byte[] random = new byte[32];
        new SecureRandom().nextBytes(random);
        StringBuilder chars = new StringBuilder(64);
        for (byte b : random) chars.append(Character.forDigit((b & 255) >>> 4, 16))
                                  .append(Character.forDigit(b & 15, 16));
        secret = chars.toString();
        secretBytes = secret.getBytes(StandardCharsets.US_ASCII);
    }

    public static boolean isAppPage(String url) {
        if (url == null) return false;
        try {
            URI uri = URI.create(url);
            if (!"file".equals(uri.getScheme()) || uri.getRawAuthority() != null) return false;
            String path = uri.getRawPath();
            return "/android_asset/www/index.html".equals(path) || "/android_asset/www/app.html".equals(path);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public boolean isTrustedOrigin(String session) {
        // The current navigation alone says nothing about the calling frame. Require the
        // proof issued to the local top frame even for methods that only need local origin.
        return isTrustedSession(session);
    }

    public boolean isTrustedSession(String session) {
        return !closed && session != null && session.length() == secretBytes.length
            && localPage.getAsBoolean() && MessageDigest.isEqual(secretBytes, session.getBytes(StandardCharsets.UTF_8));
    }

    public void close() { closed = true; }

    public String withSecret(String source) {
        return source.replace("__NOVA_SESSION_CAPABILITY__", secret);
    }
}
