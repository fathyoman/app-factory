package com.builder.htmlapp.engine.keys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** المفتاح اللي الصفحة بعتته للطبقة الأصلية بيتحوّل للسجل المشفّر مرة واحدة، والأصل بيفضل. */
class CloudKeysTest {

    private class Prefs : RawPrefs {
        val map = HashMap<String, String>()
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    private class Vault : KeyVault {
        val rows = ArrayList<ProviderKey>()
        var saves = 0
        override fun load(): List<ProviderKey> = ArrayList(rows)
        override fun save(all: List<ProviderKey>): List<String> {
            saves++
            rows.clear()
            rows.addAll(all)
            return emptyList()
        }
    }

    private fun prefsWithPageKey() = Prefs().apply { map[KeyMigration.LEGACY_GEMINI_KEY] = "PAGE-KEY" }

    @Test
    fun theKeyThePageSentBecomesASealedRecord() {
        val prefs = prefsWithPageKey()
        val vault = Vault()
        val added = CloudKeys.ensure(vault, prefs, "https://g.example", "gemini-x")
        assertEquals(listOf(KeyMigration.ID_GEMINI), added)
        assertEquals(1, vault.rows.size)
        assertEquals("PAGE-KEY", vault.rows[0].secret)
        assertEquals("https://g.example", vault.rows[0].baseUrl)
        assertEquals("gemini-x", vault.rows[0].model)
    }

    @Test
    fun theOldCopyStaysWhereItWas() {
        val prefs = prefsWithPageKey()
        CloudKeys.ensure(Vault(), prefs, "https://g.example", "gemini-x")
        assertEquals("PAGE-KEY", prefs.map[KeyMigration.LEGACY_GEMINI_KEY])
    }

    @Test
    fun aVaultThatAlreadyWorksIsNotTouched() {
        val vault = Vault().apply {
            rows.add(ProviderKey(KeyMigration.ID_GEMINI, "Gemini", "https://g", "m", "NATIVE-KEY", true, 10))
        }
        assertTrue(CloudKeys.ensure(vault, prefsWithPageKey(), "https://g", "m").isEmpty())
        assertEquals(0, vault.saves)
        assertEquals("NATIVE-KEY", vault.rows[0].secret)
    }

    @Test
    fun noLegacyKeyMeansNothingHappens() {
        val vault = Vault()
        assertTrue(CloudKeys.ensure(vault, Prefs(), "https://g", "m").isEmpty())
        assertTrue(vault.rows.isEmpty())
        assertTrue(!CloudKeys.ready(vault))
    }

    @Test
    fun readyFollowsTheVaultNotThePrefs() {
        val vault = Vault()
        val prefs = prefsWithPageKey()
        assertTrue("قبل الترحيل مفيش مفتاح في السجل", !CloudKeys.ready(vault))
        CloudKeys.ensure(vault, prefs, "https://g", "m")
        assertTrue(CloudKeys.ready(vault))
    }
}
