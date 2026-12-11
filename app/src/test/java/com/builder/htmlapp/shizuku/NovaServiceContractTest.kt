package com.builder.htmlapp.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier

/**
 * The parts of this layer that only exist as text or as names, pinned so a later edit cannot quietly
 * break them: the five AIDL calls and their transaction ids, the reserved destroy slot, the two
 * constructors Shizuku finds by reflection, and the class name the bootstrap launcher starts.
 */
class NovaServiceContractTest {

    private fun source(relative: String): File {
        val direct = File(relative)
        if (direct.isFile) return direct
        val nested = File("app/$relative")
        if (nested.isFile) return nested
        throw AssertionError("could not find $relative from " + File(".").absolutePath)
    }

    private val aidl: String get() = source("src/main/aidl/com/builder/htmlapp/shizuku/INovaUserService.aidl").readText()

    @Test
    fun theInterfaceIsTheOneShizukuLoads() {
        assertTrue(aidl.contains("package com.builder.htmlapp.shizuku;"))
        assertTrue(aidl.contains("interface INovaUserService"))
    }

    @Test
    fun theFiveCallsKeepTheirSlots() {
        val ids = Regex("""=\s*(\d+)\s*;""").findAll(aidl).map { it.groupValues[1].toInt() }.toList()
        assertTrue("the five calls plus destroy: $ids", ids.containsAll(listOf(1, 2, 3, 4, 5)))
        assertTrue(aidl.contains("String exec("))
        assertTrue(aidl.contains("int spawnDetached("))
        assertTrue(aidl.contains("boolean killProcess("))
        assertTrue(aidl.contains("int getUid("))
        assertTrue(aidl.contains("int cancel("))
    }

    @Test
    fun execKeepsItsFiveArgumentsInOrder() {
        val line = aidl.lines().first { it.contains("String exec(") }
        val arguments = line.substringAfter("String exec(").substringBefore(")")
        val names = arguments.split(',').map { it.trim().substringAfterLast(' ') }
        assertEquals(listOf("argv", "env", "dir", "maxBytes", "timeoutMs"), names)
    }

    @Test
    fun destroyKeepsTheTransactionIdShizukuReserves() {
        val line = aidl.lines().first { it.contains("void destroy(") }
        assertTrue("destroy must keep 16777114: $line", line.contains("= 16777114"))
    }

    @Test
    fun theServiceKeepsTheClassAndBothConstructorsForReflection() {
        val kotlin = source("src/main/java/com/builder/htmlapp/shizuku/NovaUserService.kt").readText()
        assertTrue(kotlin.contains("@Keep"))
        // One for the class, one for each constructor: Shizuku API 12 asks for the no-arg one, 13 for the Context one.
        assertTrue("the class and both constructors must be kept", Regex("@Keep").findAll(kotlin).count() >= 3)
        assertTrue(kotlin.contains("class NovaUserService()"))
        assertTrue(kotlin.contains("constructor(context: Context?)"))
    }

    @Test
    fun theBootstrapLauncherNamesAClassThatExists() {
        assertEquals(NovaCompatMain::class.java.name, NovaCompatProtocol.MAIN_CLASS)
        val main = NovaCompatMain::class.java.getMethod("main", Array<String>::class.java)
        assertTrue("main must be static for app_process", Modifier.isStatic(main.modifiers))
        assertNotNull(main)
    }

    @Test
    fun theBindTimeoutIsTheFifteenSecondsTheProbeProved() {
        assertEquals(15_000L, NovaExecEngine.DEFAULT_BIND_TIMEOUT_MS)
        assertEquals(11, NovaExecEngine.MIN_API_VERSION)
    }
}
