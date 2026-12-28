package com.builder.htmlapp.engine

import org.junit.Assert.assertTrue
import org.junit.Test

class SplitWindowContextTest {
    @Test fun secondaryWindowIdsAreNamespacedAndReadOnly() {
        val out = SplitWindowContext.format(7, "com.example.mail", "[0,0][500,900]", "foreground: com.example.mail\n[0] Button \"Inbox\"")
        assertTrue(out.contains("[W7:0] Button"))
        assertTrue(out.contains("read-only") || out.contains("للقراءة فقط"))
        assertTrue(out.contains("ليست صالحة لأمر tap"))
    }
}
