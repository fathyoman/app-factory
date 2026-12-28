package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenDslTest {

    private class N(
        override val text: String? = null,
        override val className: String? = "android.widget.TextView",
        override val packageName: String? = "com.example",
        override val contentDescription: String? = null,
        override val hint: String? = null,
        override val isPassword: Boolean = false,
        override val isVisible: Boolean = true,
        override val clickable: Boolean = false,
        override val editable: Boolean = false,
        override val scrollable: Boolean = false,
        override val checked: Boolean = false,
        override val enabled: Boolean = true,
        override val left: Int = 0,
        override val top: Int = 0,
        override val right: Int = 100,
        override val bottom: Int = 50,
        val kids: List<N> = emptyList()
    ) : DslNode {
        override val childCount: Int get() = kids.size
        override fun child(index: Int): DslNode? = kids.getOrNull(index)
    }

    @Test fun nullRootIsReported() {
        val r = ScreenDsl.render(null, 1080, 1920)
        assertEquals("(no active window)", r.text)
        assertTrue(r.nodes.isEmpty())
    }

    @Test fun rendersTextAndNumbersNodes() {
        val root = N(className = "android.widget.FrameLayout", kids = listOf(N(text = "Hello"), N(text = "World", clickable = true)))
        val r = ScreenDsl.render(root, 1080, 1920)
        assertTrue(r.text.contains("[0] TextView \"Hello\""))
        assertTrue(r.text.contains("[1] TextView \"World\""))
        assertEquals(2, r.nodes.size)
        assertEquals("com.example", r.foregroundPackage)
    }

    @Test fun passwordFieldIsMasked() {
        val root = N(className = "android.widget.FrameLayout", kids = listOf(N(text = "hunter2", isPassword = true, editable = true)))
        val r = ScreenDsl.render(root, 1080, 1920)
        assertFalse(r.text.contains("hunter2"))
        assertTrue(r.text.contains(ScreenDsl.MASK))
    }

    @Test fun secretLookingTextIsMasked() {
        val root = N(className = "android.widget.FrameLayout", kids = listOf(
            N(text = "4111 1111 1111 1111"),
            N(text = "Your OTP is 123456"),
            N(text = "كلمة السر: abc")
        ))
        val r = ScreenDsl.render(root, 1080, 1920)
        assertFalse(r.text.contains("4111"))
        assertFalse(r.text.contains("123456"))
        assertFalse(r.text.contains("abc"))
        assertTrue(ScreenDsl.looksSensitive("api key: xyz"))
        assertFalse(ScreenDsl.looksSensitive("Settings"))
    }

    @Test fun offScreenAndInvisibleSkipped() {
        val root = N(className = "android.widget.FrameLayout", kids = listOf(
            N(text = "gone", isVisible = false),
            N(text = "far", left = 5000, right = 5100),
            N(text = "here")
        ))
        val r = ScreenDsl.render(root, 1080, 1920)
        assertFalse(r.text.contains("gone"))
        assertFalse(r.text.contains("far"))
        assertTrue(r.text.contains("here"))
    }

    @Test fun longTextIsClipped() {
        val root = N(className = "android.widget.FrameLayout", kids = listOf(N(text = "a".repeat(500))))
        val r = ScreenDsl.render(root, 1080, 1920, maxText = 20)
        assertTrue(r.text.contains("\"" + "a".repeat(20) + "\""))
        assertFalse(r.text.contains("a".repeat(21)))
    }

    @Test fun truncatesAtMaxLines() {
        val kids = (1..10).map { N(text = "item$it") }
        val r = ScreenDsl.render(N(className = "android.widget.FrameLayout", kids = kids), 1080, 1920, maxLines = 3)
        assertTrue(r.truncated)
        assertEquals(3, r.nodes.size)
        assertTrue(r.text.contains("truncated"))
    }

    @Test fun flagsAreShown() {
        val root = N(className = "android.widget.FrameLayout", kids = listOf(
            N(text = "Wifi", checked = true, enabled = false, clickable = true)
        ))
        val r = ScreenDsl.render(root, 1080, 1920)
        assertTrue(r.text.contains("*!"))
    }

    @Test fun screenTextSeparatesSecondaryWindowsWithRealNewlines() {
        var d = java.io.File("").absoluteFile
        while (d.parentFile != null && !java.io.File(d, "gradle.properties").exists()) d = d.parentFile!!
        val src = java.io.File(d, "app/src/main/java/com/builder/htmlapp/NovaAccessibilityService.java").readText()
        assertTrue("الفاصل ما زال باك-سلاش n حرفيًا",
            src.contains("activeText + \"\\\\n\\\\n\" + secondary") == false &&
                src.contains("activeText + \"\\n\\n\" + secondary"))
        assertTrue("نافذة split-screen ما زالت تستخدم باك-سلاش n حرفيًا",
            src.contains("out.append(\"\\n\\n\")"))
    }

}
