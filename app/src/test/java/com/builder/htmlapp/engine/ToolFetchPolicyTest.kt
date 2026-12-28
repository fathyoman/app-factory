package com.builder.htmlapp.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * جلب الويب من `/tool` بيمر على البوابة: مفيش جلب من غير بوابة، ومفيش غير http/https،
 * والمورد اللي البوابة بتحكم عليه هو الـhost.
 */
class ToolFetchPolicyTest {

    @Test
    fun offlineModeBlocksAWebFetchEvenWhenTheGateWouldAllowIt() {
        assertEquals(ToolFetchPolicy.OFFLINE, ToolFetchPolicy.refuseReason("https://example.com", true, offline = true))
        assertEquals(ToolFetchPolicy.OFFLINE, ToolFetchPolicy.refuseReason("https://example.com", false, offline = true))
    }

    @Test
    fun theGateMustBeInstalledBeforeAnythingIsFetched() {
        assertEquals(ToolFetchPolicy.NO_GATE, ToolFetchPolicy.refuseReason("https://example.com", false))
        assertNull(ToolFetchPolicy.refuseReason("https://example.com", true))
    }

    @Test
    fun onlyHttpAndHttpsGetThrough() {
        assertEquals(ToolFetchPolicy.NOT_WEB, ToolFetchPolicy.refuseReason("file:///data/data/com.builder.htmlapp/x", true))
        assertEquals(ToolFetchPolicy.NOT_WEB, ToolFetchPolicy.refuseReason("content://com.android.providers/x", true))
        assertEquals(ToolFetchPolicy.NOT_WEB, ToolFetchPolicy.refuseReason("example.com", true))
        assertEquals(ToolFetchPolicy.NOT_WEB, ToolFetchPolicy.refuseReason(null, true))
        assertNull(ToolFetchPolicy.refuseReason("HTTP://example.com/a", true))
    }

    @Test
    fun theResourceIsTheHostNotTheWholeUrl() {
        assertEquals("example.com", ToolFetchPolicy.host("https://example.com/a/b?q=1"))
        assertEquals("sub.example.com", ToolFetchPolicy.host("http://user:pass@Sub.Example.com:8080/x"))
        assertEquals("example.com", ToolFetchPolicy.host("https://example.com"))
        assertEquals("", ToolFetchPolicy.host("file:///etc/hosts"))
        assertEquals("", ToolFetchPolicy.host(""))
        assertNotNull(ToolFetchPolicy.refuseReason("https://", true))
    }
}
