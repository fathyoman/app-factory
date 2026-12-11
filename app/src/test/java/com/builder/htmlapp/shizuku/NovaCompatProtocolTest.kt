package com.builder.htmlapp.shizuku

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bootstrap protocol, checked where it is pure logic: the launcher line, the quoting of the APK
 * path, and the rule that a command's arguments travel as an array and never as one shell string.
 */
class NovaCompatProtocolTest {

    @Test
    fun theLauncherPutsTheApkOnTheClasspathAndStartsOurMainClass() {
        val command = NovaCompatProtocol.launcherCommand("/data/app/base.apk")
        assertEquals(3, command.size)
        assertEquals("/system/bin/sh", command[0])
        assertEquals("-c", command[1])
        assertEquals(
            "export CLASSPATH='/data/app/base.apk'; exec /system/bin/app_process /system/bin " + NovaCompatProtocol.MAIN_CLASS,
            command[2],
        )
    }

    @Test
    fun aPathWithASpaceStaysOneArgument() {
        val script = NovaCompatProtocol.launcherCommand("/data/app/some dir/base.apk")[2]
        assertTrue(script.contains("'/data/app/some dir/base.apk'"))
    }

    @Test
    fun aQuoteInThePathCannotEndTheQuoting() {
        val script = NovaCompatProtocol.launcherCommand("/data/it's/base.apk")[2]
        assertTrue("the quote must be escaped, not left open: $script", script.contains("'/data/it'\\''s/base.apk'"))
    }

    @Test
    fun aRequestKeepsTheArgumentsAsAnArray() {
        val json = JSONObject(NovaCompatProtocol.request(7, "exec", listOf("echo", "a b", "c;rm")))
        assertEquals(7L, json.getLong("id"))
        assertEquals("exec", json.getString("op"))
        val argv = json.getJSONArray("argv")
        assertEquals(3, argv.length())
        assertEquals("a b", argv.getString(1))
        assertEquals("c;rm", argv.getString(2))
        assertFalse(json.toString().contains("\"echo a b c;rm\""))
    }

    @Test
    fun optionalFieldsOnlyAppearWhenTheyAreSet() {
        val bare = JSONObject(NovaCompatProtocol.request(1, "uid"))
        assertFalse(bare.has("env"))
        assertFalse(bare.has("dir"))
        assertFalse(bare.has("log"))
        val full = JSONObject(
            NovaCompatProtocol.request(2, "spawn", listOf("sleep", "5"), arrayListOf("A=1"), "/sdcard", 0, 1_000, "/sdcard/x.log", -1),
        )
        assertEquals("A=1", full.getJSONArray("env").getString(0))
        assertEquals("/sdcard", full.getString("dir"))
        assertEquals("/sdcard/x.log", full.getString("log"))
    }

    @Test
    fun theHelloNamesTheUidAndTheProtocol() {
        val hello = JSONObject(NovaCompatProtocol.hello(2000))
        assertEquals(0L, hello.getLong("id"))
        assertEquals(2000, hello.getInt("uid"))
        assertEquals(NovaCompatProtocol.PROTOCOL, hello.getInt("protocol"))
    }

    @Test
    fun aReplyCarriesTheResultOrTheError() {
        val ok = JSONObject(NovaCompatProtocol.reply(4, "done"))
        assertEquals("done", ok.getString("result"))
        assertFalse(ok.has("error"))
        val bad = JSONObject(NovaCompatProtocol.reply(5, "", "boom"))
        assertEquals("boom", bad.getString("error"))
    }

    @Test
    fun aLineThatIsNotARequestIsDropped() {
        assertNull(NovaCompatProtocol.parse("not json at all"))
        assertNull(NovaCompatProtocol.parse("{\"op\":\"exec\"}"))
        assertEquals(3L, NovaCompatProtocol.parse("{\"id\":3}")?.getLong("id"))
    }
}
