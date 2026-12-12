package com.builder.htmlapp.access;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import static org.junit.Assert.*;

public class BridgeSessionTest {
    @Test public void requiresBothLocalPageAndCorrectSession() {
        AtomicBoolean local = new AtomicBoolean(true);
        BridgeSession gate = new BridgeSession(local::get);
        String proof = gate.withSecret("__NOVA_SESSION_CAPABILITY__");
        assertEquals(64, proof.length());
        assertFalse(gate.isTrustedOrigin(null));
        assertFalse(gate.isTrustedSession(""));
        assertFalse(gate.isTrustedSession(new BridgeSession(local::get).withSecret("__NOVA_SESSION_CAPABILITY__")));
        assertTrue(gate.isTrustedOrigin(proof));
        assertTrue(gate.isTrustedSession(proof));
        local.set(false);
        assertFalse(gate.isTrustedSession(proof));
        local.set(true);
        gate.close();
        assertFalse(gate.isTrustedSession(proof));
    }

    @Test public void exactPackagedPageAllowlist() {
        assertTrue(BridgeSession.isAppPage("file:///android_asset/www/index.html"));
        assertTrue(BridgeSession.isAppPage("file:///android_asset/www/app.html?vc=1189#home"));
        assertFalse(BridgeSession.isAppPage(null));
        assertFalse(BridgeSession.isAppPage("https://test.invalid/android_asset/www/index.html"));
        assertFalse(BridgeSession.isAppPage("file://test.invalid/android_asset/www/index.html"));
        assertFalse(BridgeSession.isAppPage("file:///sdcard/index.html"));
        assertFalse(BridgeSession.isAppPage("file:///android_asset/www/app.html.bak"));
        assertFalse(BridgeSession.isAppPage("file:///android_asset/www/%69ndex.html"));
    }
}
