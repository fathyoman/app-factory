package com.builder.htmlapp.engine.keys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * سجل المزوّدين: السر مشفّر على القرص، المفاتيح القديمة بتتحوّل من غير ما تتمسح، والسجل البايظ
 * مايضيّعش كل حاجة معاه.
 */
class ProviderKeysTest {

    /** بديل الـKeystore في التست: مش تشفير حقيقي، بس بيثبت إن اللي بيتكتب مش النص الأصلي. */
    private class FakeBox : SecretBox {
        var broken = false
        override fun seal(plain: String): String {
            if (broken) throw IllegalStateException("no keystore")
            return "s:" + plain.reversed()
        }
        override fun open(sealed: String): String? = if (sealed.startsWith("s:")) sealed.removePrefix("s:").reversed() else null
    }

    private class FakePrefs(val map: LinkedHashMap<String, String> = LinkedHashMap()) : RawPrefs {
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    private fun key(id: String = "gemini", secret: String = "AIza-SECRET") = ProviderKey(
        id = id, label = "Gemini", baseUrl = "https://example.test/v1beta/openai", model = "gemini-flash", secret = secret
    )

    @Test
    fun theCodecKeepsEveryField() {
        val all = listOf(key(), key("groq", "").copy(enabled = false, priority = 5))
        val back = KeyVaultText.fromJson(KeyVaultText.toJson(all))
        assertEquals(all, back)
    }

    @Test
    fun theSecretIsNotOnDiskInPlainText() {
        val prefs = FakePrefs()
        val vault = EncryptedKeyVault(prefs, FakeBox())
        assertEquals(emptyList<String>(), vault.save(listOf(key())))
        val raw = prefs.get(KeyVaultText.PREFS_KEY)!!
        assertTrue("السر مكتوب باين: " + raw, !raw.contains("AIza-SECRET"))
        assertTrue(raw.contains("s:"))
    }

    @Test
    fun theSecretComesBackAfterReading() {
        val vault = EncryptedKeyVault(FakePrefs(), FakeBox())
        vault.save(listOf(key()))
        assertEquals("AIza-SECRET", vault.load().single().secret)
    }

    @Test
    fun aSecretThatCannotBeOpenedLeavesAnUnusableRecordInsteadOfCrashing() {
        val prefs = FakePrefs(LinkedHashMap(mapOf(KeyVaultText.PREFS_KEY to KeyVaultText.toJson(listOf(key().copy(secret = "not-from-us"))))))
        val loaded = EncryptedKeyVault(prefs, FakeBox()).load()
        assertEquals(1, loaded.size)
        assertEquals("", loaded.single().secret)
        assertTrue("مفيش سر = مش جاهز", !loaded.single().hasSecret)
        assertTrue(loaded.single().usable)
    }

    @Test
    fun corruptJsonGivesAnEmptyVaultNotACrash() {
        val prefs = FakePrefs(LinkedHashMap(mapOf(KeyVaultText.PREFS_KEY to "{مش JSON")))
        assertEquals(emptyList<ProviderKey>(), EncryptedKeyVault(prefs, FakeBox()).load())
    }

    @Test
    fun oneBadRowDoesNotDropTheRest() {
        val good = JSONObjectWith(key())
        val raw = "[" + good + ",{\"label\":\"بلا رقم\"}]"
        val back = KeyVaultText.fromJson(raw)
        assertEquals(1, back.size)
        assertEquals("gemini", back.single().id)
    }

    private fun JSONObjectWith(k: ProviderKey): String =
        "{\"id\":\"" + k.id + "\",\"label\":\"" + k.label + "\",\"baseUrl\":\"" + k.baseUrl +
            "\",\"model\":\"" + k.model + "\",\"secret\":\"" + k.secret + "\",\"enabled\":true,\"priority\":0}"

    @Test
    fun aSecretThatCannotBeSealedIsReportedAndNotStored() {
        val prefs = FakePrefs()
        val box = FakeBox().also { it.broken = true }
        val failed = EncryptedKeyVault(prefs, box).save(listOf(key()))
        assertEquals(listOf("gemini"), failed)
        val raw = prefs.get(KeyVaultText.PREFS_KEY) ?: "[]"
        assertTrue("مفتاح اتكتب وهو مش مشفّر: " + raw, !raw.contains("AIza-SECRET"))
    }

    @Test
    fun aLocalProviderWithNoSecretIsStoredAsItIs() {
        val prefs = FakePrefs()
        val local = ProviderKey("local", "Ollama", "http://127.0.0.1:11434/v1", "qwen", "")
        assertEquals(emptyList<String>(), EncryptedKeyVault(prefs, FakeBox()).save(listOf(local)))
        assertEquals("", EncryptedKeyVault(prefs, FakeBox()).load().single().secret)
    }

    @Test
    fun theLegacyKeysBecomeRecordsAndStayWhereTheyAre() {
        val prefs = FakePrefs(
            LinkedHashMap(
                mapOf(
                    KeyMigration.LEGACY_GEMINI_KEY to "gem-key",
                    KeyMigration.LEGACY_GEMINI_MODEL to "gemini-3.8-flash",
                    KeyMigration.LEGACY_API_KEY to "api-key",
                    "baseUrl" to "https://api.groq.com/openai/v1",
                    "model" to "llama-3"
                )
            )
        )
        val vault = EncryptedKeyVault(prefs, FakeBox())
        assertEquals(listOf("gemini", "custom"), KeyMigration.migrate(prefs, vault, "https://gemini.test", "gemini-default"))

        val loaded = vault.load()
        assertEquals(2, loaded.size)
        val gemini = loaded.first { it.id == "gemini" }
        assertEquals("gem-key", gemini.secret)
        assertEquals("gemini-3.8-flash", gemini.model)
        val custom = loaded.first { it.id == "custom" }
        assertEquals("api-key", custom.secret)
        assertEquals("https://api.groq.com/openai/v1", custom.baseUrl)

        /* القاعدة: مفيش حاجة بتتمسح غير لما فا يطلبها. */
        assertEquals("gem-key", prefs.get(KeyMigration.LEGACY_GEMINI_KEY))
        assertEquals("api-key", prefs.get(KeyMigration.LEGACY_API_KEY))
    }

    @Test
    fun migratingTwiceAddsNothing() {
        val prefs = FakePrefs(LinkedHashMap(mapOf(KeyMigration.LEGACY_GEMINI_KEY to "gem-key")))
        val vault = EncryptedKeyVault(prefs, FakeBox())
        assertEquals(listOf("gemini"), KeyMigration.migrate(prefs, vault, "https://gemini.test", "m"))
        assertEquals(emptyList<String>(), KeyMigration.migrate(prefs, vault, "https://gemini.test", "m"))
        assertEquals(1, vault.load().size)
    }

    @Test
    fun anEmptyOldPrefsMigratesToNothing() {
        val prefs = FakePrefs()
        assertEquals(emptyList<String>(), KeyMigration.migrate(prefs, EncryptedKeyVault(prefs, FakeBox()), "b", "m"))
        assertEquals(emptyList<ProviderKey>(), EncryptedKeyVault(prefs, FakeBox()).load())
    }

    @Test
    fun printingARecordNeverPrintsTheSecret() {
        val text = key().toString()
        assertTrue(text, !text.contains("AIza-SECRET"))
        assertTrue(text.contains("<redacted>"))
    }
}
