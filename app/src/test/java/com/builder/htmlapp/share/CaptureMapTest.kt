package com.builder.htmlapp.share

import com.builder.htmlapp.engine.CapturePolicy
import com.builder.htmlapp.engine.CapturedNode as EngineNode
import com.builder.htmlapp.share.core.CaptureGuard
import com.builder.htmlapp.share.core.CaptureMap
import com.builder.htmlapp.share.core.LinkPicker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The boundary test for the rule "Nova's screen reading knows nothing about the share button":
 * the engine types carry no share reference, and the one mapping in share/core keeps what the
 * share module needs (which app, what it said, where it sat).
 */
class CaptureMapTest {

    private fun classBytes(fqcn: String): ByteArray =
        javaClass.getResourceAsStream("/" + fqcn.replace('.', '/') + ".class")!!.use { it.readBytes() }

    private fun mentionsShare(bytes: ByteArray): Boolean =
        String(bytes, Charsets.ISO_8859_1).contains("com/builder/htmlapp/share")

    @Test fun theEngineNodeTypeHasNoReferenceToTheShareModule() {
        assertFalse(
            "engine.CapturedNode references the share module",
            mentionsShare(classBytes("com.builder.htmlapp.engine.CapturedNode"))
        )
    }

    @Test fun theEngineCaptureRuleHasNoReferenceToTheShareModule() {
        assertFalse(
            "engine.CapturePolicy references the share module",
            mentionsShare(classBytes("com.builder.htmlapp.engine.CapturePolicy"))
        )
    }

    @Test fun theMappingKeepsThePackageTextAndBounds() {
        val screen = listOf(
            EngineNode(text = "منشور جديد", className = "android.widget.TextView", viewId = "post_text", clickable = false, top = 412),
            EngineNode(text = "https://www.facebook.com/share/p/abc123/", className = "android.widget.TextView", viewId = "link", clickable = true, top = 690)
        )
        val capture = CaptureMap.capture("com.facebook.katana", screen)
        assertEquals("com.facebook.katana", capture.sourcePackage)
        assertEquals(2, capture.nodes.size)
        assertEquals("منشور جديد", capture.nodes[0].text)
        assertEquals(412, capture.nodes[0].top)
        assertEquals("android.widget.TextView", capture.nodes[0].className)
        assertEquals("post_text", capture.nodes[0].viewId)
        assertFalse(capture.nodes[0].clickable)
        assertEquals("https://www.facebook.com/share/p/abc123/", capture.nodes[1].text)
        assertEquals(690, capture.nodes[1].top)
        assertTrue(capture.nodes[1].clickable)
    }

    @Test fun theMappedNodesAreStillUsableByTheLinkPicker() {
        val screen = listOf(
            EngineNode(text = "شوف البوست ده", top = 100),
            EngineNode(text = "https://www.facebook.com/share/p/abc123/?mibextid=x", top = 200)
        )
        val pick = LinkPicker.pick(CaptureMap.capture("com.facebook.katana", screen).nodes)
        assertEquals("https://www.facebook.com/share/p/abc123/", pick?.url)
    }

    @Test fun theShareGuardAndTheEngineRuleAgree() {
        val packages = listOf(
            "", "   ", "com.builder.htmlapp", "com.facebook.katana", "com.whatsapp",
            "com.banquemisr.mobile", "com.bitwarden.android", "com.google.android.apps.authenticator2",
            "com.example.unknown"
        )
        for (pkg in packages) {
            val allowed = CapturePolicy.allows(pkg, "com.builder.htmlapp")
            val decided = CaptureGuard.decide(pkg, "com.builder.htmlapp") is CaptureGuard.Decision.Allow
            assertEquals("the two rules disagree for '$pkg'", allowed, decided)
        }
    }
}
