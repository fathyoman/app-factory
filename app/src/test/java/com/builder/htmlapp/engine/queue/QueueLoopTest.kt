package com.builder.htmlapp.engine.queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** الحلقة: أمر واحد في اللفة، انتظار بين اللفات، وتوقف عند التوكن المرفوض. */
class QueueLoopTest {

    private class Fake {
        val calls = ArrayList<Pair<String, String?>>()
        var pending: () -> Pair<Int, String> = { 200 to "{\"ok\":true,\"command\":null}" }
        fun http(method: String, url: String, body: String?): Pair<Int, String> {
            calls.add(url to body)
            return if (url.contains("/pending")) pending() else 200 to "{\"ok\":true}"
        }
    }

    private fun loop(f: Fake, slept: MutableList<Long> = ArrayList<String>().let { ArrayList<Long>() }, wanted: () -> Boolean = { true }) =
        QueueLoop(
            PollingSource(CommandQueueClient("https://q.example", "T", f::http)),
            CommandRunner(
                CommandQueueClient("https://q.example", "T", f::http),
                { 0L },
                { },
                { _, _ -> CommandRunner.NativeBookQueueAnswer(true, "مقاطع") },
                { CommandRunner.NativeBookQueueAnswer(true, "اتنفّذ") }
            ),
            idleMs = QueueLoop.IDLE_MS,
            busyMs = QueueLoop.BUSY_MS,
            failedMs = QueueLoop.FAILED_MS,
            sleep = { slept.add(it) },
            stillWanted = wanted
        )

    @Test
    fun anIdleQueueSleepsTheIdleInterval() {
        val f = Fake()
        val slept = ArrayList<Long>()
        assertEquals(1, loop(f, slept).run(maxSteps = 1))
        assertEquals(listOf<Long>(), slept)
        assertEquals(1, f.calls.size)
    }

    @Test
    fun twoIdleTicksSleepBetweenThem() {
        val f = Fake()
        val slept = ArrayList<Long>()
        loop(f, slept).run(maxSteps = 2)
        assertEquals(listOf(QueueLoop.IDLE_MS), slept)
        assertEquals(2, f.calls.count { it.first.contains("/pending") })
    }

    @Test
    fun aCommandRunsOnceAndIsReportedBeforeTheNextSleep() {
        val f = Fake()
        var served = false
        f.pending = {
            if (served) 200 to "{\"ok\":true,\"command\":null}"
            else {
                served = true
                200 to "{\"ok\":true,\"command\":{\"id\":5,\"text\":\"افتح الكاميرا\",\"destructive\":false}}"
            }
        }
        val slept = ArrayList<Long>()
        loop(f, slept).run(maxSteps = 2)
        assertTrue("البلاغ لازم يتبعت", f.calls.any { it.first.endsWith("/result") })
        assertEquals("بعد أمر، الانتظار قصير", listOf(QueueLoop.BUSY_MS), slept)
    }

    @Test
    fun aRejectedTokenStopsTheLoopInsteadOfRetryingForever() {
        val f = Fake()
        f.pending = { 403 to "{\"ok\":false,\"error\":\"unauthorized\"}" }
        val slept = ArrayList<Long>()
        assertEquals(1, loop(f, slept).run(maxSteps = 100))
        assertTrue("مافيش نوم بعد الرفض", slept.isEmpty())
    }

    @Test
    fun aNetworkFailureWaitsTheFailureInterval() {
        val f = Fake()
        f.pending = { 500 to "" }
        val slept = ArrayList<Long>()
        loop(f, slept).run(maxSteps = 2)
        assertEquals(listOf(QueueLoop.FAILED_MS), slept)
    }

    @Test
    fun theIdleCadenceIsSixtySecondsSoTheDayCostsFourteenFortyRequests() {
        assertEquals(60_000L, QueueLoop.IDLE_MS)
        assertEquals(24 * 60, (24L * 60L * 60_000L / QueueLoop.IDLE_MS).toInt())
    }

    @Test
    fun aSocketSourceCanReplacePollingWithoutTouchingTheLoop() {
        /* نفس الحلقة، مصدر مختلف: ده اللي بيخلي تبديل البولينج بسوكت كلاس واحد. */
        var served = false
        val socket = object : CommandSource {
            override fun next(): CommandQueueClient.Pending {
                if (served) return CommandQueueClient.Pending.Empty
                served = true
                return CommandQueueClient.Pending.One(CommandQueueClient.Command(9, "امسح", false, "", "", 6))
            }
        }
        val posts = ArrayList<String>()
        val runner = CommandRunner(
            CommandQueueClient("https://q.example", "T") { _, url, body -> posts.add(url); 200 to "{\"ok\":true}" },
            { 0L }, { }, { _, _ -> CommandRunner.NativeBookQueueAnswer(true, "") },
            { CommandRunner.NativeBookQueueAnswer(true, "اتنفّذ") }
        )
        val loop = QueueLoop(socket, runner, QueueLoop.IDLE_MS, QueueLoop.BUSY_MS, sleep = { })
        assertEquals(2, loop.run(maxSteps = 2))
        assertTrue(posts.any { it.endsWith("/result") })
    }

    @Test
    fun theLoopStopsWhenNobodyWantsIt() {
        val f = Fake()
        assertEquals(0, loop(f, wanted = { false }).run(maxSteps = 5))
        assertTrue(f.calls.isEmpty())
    }
}
