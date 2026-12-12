package com.builder.htmlapp.access

import com.builder.htmlapp.NovaTelegramBridge
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Test

class BridgeDenialTest {
    @Test fun sensitiveEntryPointsDenyMissingOrNonLocalSession() {
        val local = AtomicBoolean(false)
        val session = BridgeSession(local::get)
        val proof = session.withSecret("__NOVA_SESSION_CAPABILITY__")
        val bridge = AccessApi.denialTestBridge(session)
        // No Telegram client exists here: invoking it would fail the test, not send a message.
        val telegram = NovaTelegramBridge(null, session)
        fun assertDenied(capability: String?) {
            assertEquals("", bridge.grantAll(capability, "test.invalid"))
            assertEquals("", bridge.labsRun(capability, "test-only", ""))
            assertEquals("{\"ok\":false,\"error\":\"untrusted caller\"}", telegram.send(capability, "test only"))
        }
        assertDenied(proof)
        local.set(true)
        assertDenied(null)
        assertDenied("invalid")
    }
}
