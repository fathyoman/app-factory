package com.builder.htmlapp.engine.queue

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** أوامر الإعدادات: القراءة، التغيير بالقيمة اللي استقرت، والتأكيد على اللي بيهم. */
class SettingsCommandsTest {

    private class Port(
        var values: MutableMap<String, String> = linkedMapOf("speak" to "true", "offline" to "false", "reply_source" to "bot"),
        var confirm: Set<String> = setOf("reply_source"),
        var reject: Set<String> = emptySet(),
        var paired: Boolean = true,
        var source: String = "bot"
    ) : SettingsPort {
        val writes = ArrayList<Pair<String, String>>()

        override fun keys(): List<String> = values.keys.toList()
        override fun read(key: String): String? = values[key]
        override fun write(key: String, value: String): String? {
            if (key in reject) return null
            writes.add(key to value)
            values[key] = value
            return values[key]
        }
        override fun skills(): List<Pair<String, String>> = listOf("search_books" to "بحث في الكتب")
        override fun runSkill(id: String, args: Map<String, String>): Pair<Boolean, String> =
            if (id == "search_books") true to "مقاطع" else false to "مفيش"
        override fun needsConfirm(key: String): Boolean = key in confirm
        override fun pairing(): Boolean = paired
        override fun replySource(): String = source
    }

    @Test
    fun everySettingComesBackWithItsValueAndTheTwoStates() {
        val out = SettingsCommands.getSettings(Port(), "مقرون", "bot")
        assertTrue(out.ok)
        val o = JSONObject(out.text)
        assertEquals("true", o.getString("speak"))
        assertEquals("false", o.getString("offline"))
        assertEquals("مقرون", o.getString("pairing"))
        assertEquals("bot", o.getString("reply_source"))
    }

    @Test
    fun aSettingIsChangedThroughTheAppsOwnPathAndTheResultIsWhatComesBack() {
        val p = Port()
        val out = SettingsCommands.setSetting(p, "speak", "false")
        assertTrue(out.ok)
        assertEquals("false", out.value)
        assertEquals(listOf("speak" to "false"), p.writes)
        assertTrue(out.text.contains("false"))
    }

    @Test
    fun anUnknownKeyIsRefusedWithoutWriting() {
        val p = Port()
        assertTrue(!SettingsCommands.setSetting(p, "nope", "1").ok)
        assertTrue(p.writes.isEmpty())
    }

    @Test
    fun theReplySourceIsNotChangedFromTelegram() {
        val p = Port()
        val out = SettingsCommands.setSetting(p, "reply_source", "model")
        assertTrue(!out.ok)
        assertTrue("بيطلب تأكيد على الموبايل", out.needsConfirm)
        assertTrue("مفيش كتابة", p.writes.isEmpty())
    }

    @Test
    fun aValueTheAppRefusesIsAFailureWithAReason() {
        val p = Port(reject = setOf("speak"))
        val out = SettingsCommands.setSetting(p, "speak", "false")
        assertTrue(!out.ok)
        assertTrue(out.text.contains("رفض"))
    }

    @Test
    fun theSkillsListComesBackStructured() {
        val out = SettingsCommands.getSkills(Port())
        assertTrue(out.ok)
        assertTrue(out.text.contains("search_books"))
    }

    @Test
    fun anUnknownSkillIsRefused() {
        assertTrue(!SettingsCommands.runSkill(Port(), "nope", emptyMap()).ok)
    }

    @Test
    fun aKnownSkillRunsAndItsTextIsTheAnswer() {
        val out = SettingsCommands.runSkill(Port(), "search_books", mapOf("query" to "التوبة"))
        assertTrue(out.ok)
        assertEquals("مقاطع", out.text)
    }

    @Test
    fun theRunnerRoutesTheFourTypes() {
        val f = object {
            val calls = ArrayList<Pair<String, String?>>()
            fun http(m: String, u: String, b: String?): Pair<Int, String> {
                calls.add(u to b)
                return 200 to "{\"ok\":true}"
            }
        }
        val port = Port()
        val runner = CommandRunner(
            CommandQueueClient("https://q.example", "T", f::http),
            { 0L },
            { },
            { _, _ -> CommandRunner.NativeBookQueueAnswer(true, "مقاطع") },
            { CommandRunner.NativeBookQueueAnswer(true, "اتنفّذ") },
            settings = port
        )
        val get = runner.handle(CommandQueueClient.Command(1, "get_settings", false, "get_settings", "", 6, emptyMap()))
        assertTrue(get.ok)
        assertTrue(get.output.contains("reply_source"))

        val set = runner.handle(CommandQueueClient.Command(2, "set_setting", false, "set_setting", "", 6, mapOf("key" to "speak", "value" to "false")))
        assertTrue(set.ok)
        assertEquals("false", port.values["speak"])

        val skills = runner.handle(CommandQueueClient.Command(3, "get_skills", false, "get_skills", "", 6, emptyMap()))
        assertTrue(skills.output.contains("search_books"))

        val run = runner.handle(CommandQueueClient.Command(4, "run_skill", false, "run_skill", "", 6, mapOf("skill" to "search_books")))
        assertTrue(run.ok)
    }

    @Test
    fun aConfirmNeededSettingMakesACardAndDoesNotWrite() {
        val f = object {
            fun http(m: String, u: String, b: String?): Pair<Int, String> = 200 to "{\"ok\":true}"
        }
        val port = Port()
        val cards = ArrayList<CommandQueueClient.Command>()
        val runner = CommandRunner(
            CommandQueueClient("https://q.example", "T", f::http),
            { 0L },
            { c -> cards.add(c) },
            { _, _ -> CommandRunner.NativeBookQueueAnswer(true, "مقاطع") },
            { CommandRunner.NativeBookQueueAnswer(true, "اتنفّذ") },
            settings = port
        )
        val out = runner.handle(CommandQueueClient.Command(9, "set_setting", false, "set_setting", "", 6, mapOf("key" to "reply_source", "value" to "model")))
        assertTrue(!out.ok)
        assertEquals(1, cards.size)
        assertTrue(port.writes.isEmpty())
    }
}
