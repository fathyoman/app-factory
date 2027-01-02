package com.builder.htmlapp.engine.keys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * التوجيه بين المزوّدين وسياسة الكوتة: 401 بيقفل المفتاح، 429 بيستنى وبيعدّي، 5xx بيجرّب مرة
 * وبعدها بيعدّي، والوضع بدون نت مابيلمسش أي حاجة برّه الجهاز.
 */
class ProviderRouteTest {

    private class FakePrefs(val map: LinkedHashMap<String, String> = LinkedHashMap()) : RawPrefs {
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    private class FakeVault(var all: List<ProviderKey>) : KeyVault {
        override fun load(): List<ProviderKey> = all
        override fun save(all: List<ProviderKey>): List<String> { this.all = all; return emptyList() }
    }

    private val t0 = 1_767_000_000_000L

    private fun k(id: String, priority: Int, base: String = "https://" + id + ".test/v1", secret: String = "s") =
        ProviderKey(id = id, label = id.replaceFirstChar { it.uppercase() }, baseUrl = base, model = "m", secret = secret, priority = priority)

    private fun vault() = FakeVault(
        listOf(
            k("gemini", 10),
            k("groq", 20),
            k("openrouter", 30),
            ProviderKey("local", "Local", "http://127.0.0.1:11434/v1", "qwen", "", priority = 90)
        )
    )

    private fun router(v: FakeVault, h: ProviderHealthStore) = CandidateRouter(v, h, { t0 })

    // ---------- التصنيف ----------

    @Test
    fun theCodesAreClassifiedByWhatTheyMean() {
        assertEquals(Failure.NONE, ProviderError.classify(200))
        assertEquals(Failure.AUTH, ProviderError.classify(401))
        assertEquals(Failure.AUTH, ProviderError.classify(403))
        assertEquals(Failure.QUOTA, ProviderError.classify(429))
        assertEquals(Failure.TRANSIENT, ProviderError.classify(500))
        assertEquals(Failure.TRANSIENT, ProviderError.classify(503))
        assertEquals(Failure.TRANSIENT, ProviderError.classify(0))
    }

    @Test
    fun retryAfterIsReadInSecondsAndFallsBackWhenItIsNotUnderstood() {
        assertEquals(120_000L, ProviderError.retryAfterMs("120", t0, 60_000L))
        assertEquals(60_000L, ProviderError.retryAfterMs(null, t0, 60_000L))
        assertEquals(60_000L, ProviderError.retryAfterMs("بعد شوية", t0, 60_000L))
        /* أطول من ساعة بيتقفل عند ساعة: مزوّد راجع بكرة مش أولوية النهاردة. */
        assertEquals(ProviderError.MAX_WAIT_MS, ProviderError.retryAfterMs("99999", t0, 60_000L))
    }

    @Test
    fun theBackoffDoublesAndStopsAtAnHour() {
        assertEquals(60_000L, ProviderError.backoffMs(0))
        assertEquals(120_000L, ProviderError.backoffMs(1))
        assertEquals(240_000L, ProviderError.backoffMs(2))
        assertEquals(ProviderError.MAX_WAIT_MS, ProviderError.backoffMs(6))
        assertEquals(ProviderError.MAX_WAIT_MS, ProviderError.backoffMs(20))
    }

    // ---------- الترتيب ----------

    @Test
    fun candidatesComeInPriorityOrderAndSkipDisabledOnes() {
        val v = FakeVault(listOf(k("groq", 20), k("gemini", 10), k("openrouter", 30).copy(enabled = false), k("broken", 40, base = "")))
        assertEquals(listOf("gemini", "groq"), router(v, ProviderHealthStore(FakePrefs())).candidates(false, false).map { it.id })
    }

    @Test
    fun offlineMeansTheLocalModelOnly() {
        val ids = router(vault(), ProviderHealthStore(FakePrefs())).candidates(true, false).map { it.id }
        assertEquals(listOf("local"), ids)
    }

    @Test
    fun aSensitiveContextAlsoStaysLocal() {
        assertEquals(listOf("local"), router(vault(), ProviderHealthStore(FakePrefs())).candidates(false, true).map { it.id })
    }

    @Test
    fun aCoolingProviderIsSkippedUntilItsTime() {
        val h = ProviderHealthStore(FakePrefs())
        val v = vault()
        h.failed("gemini", t0, 120_000L)
        assertEquals(listOf("groq", "openrouter", "local"), router(v, h).candidates(false, false).map { it.id })
    }

    // ---------- النداء ----------

    private fun caller(v: FakeVault, h: ProviderHealthStore, log: MutableList<String>, answers: Map<String, CallResult>) =
        ProviderCaller(v, CandidateRouter(v, h, { t0 }), h, { t0 }) { key ->
            log.add(key.id)
            answers[key.id] ?: CallResult(false, "", 500)
        }

    @Test
    fun aQuotaHitMovesToTheNextProviderAndCoolsTheFirst() {
        val v = vault()
        val h = ProviderHealthStore(FakePrefs())
        val log = ArrayList<String>()
        val answers = mapOf(
            "gemini" to CallResult(false, "", 429, retryAfter = "120"),
            "groq" to CallResult(true, "رد من groq", 200)
        )
        val r = caller(v, h, log, answers).run(false, false)
        assertTrue(r.ok)
        assertEquals("groq", r.providerId)
        assertEquals("رد من groq", r.text)
        assertEquals(listOf("gemini", "groq"), log)
        assertEquals(t0 + 120_000L, h.get("gemini").retryAtMs)

        /* الطلب اللي بعده مابيضربش Gemini تاني قبل وقته. */
        val log2 = ArrayList<String>()
        caller(v, h, log2, answers).run(false, false)
        assertEquals(listOf("groq"), log2)
    }

    @Test
    fun aRejectedKeyIsDisabledAndTheNextProviderAnswers() {
        val v = vault()
        val h = ProviderHealthStore(FakePrefs())
        val log = ArrayList<String>()
        val answers = mapOf(
            "gemini" to CallResult(false, "", 401),
            "groq" to CallResult(true, "تمام", 200)
        )
        val r = caller(v, h, log, answers).run(false, false)
        assertTrue(r.ok)
        assertEquals("groq", r.providerId)
        val gemini = v.load().first { it.id == "gemini" }
        assertTrue("المفتاح المرفوض لازم يتقفل", !gemini.enabled)
        assertEquals("المفتاح لازم يفضل في السجل", 4, v.load().size)
    }

    @Test
    fun aServerErrorGetsOneRetryThenTheNextProvider() {
        val v = vault()
        val h = ProviderHealthStore(FakePrefs())
        val log = ArrayList<String>()
        val answers = mapOf(
            "gemini" to CallResult(false, "", 503),
            "groq" to CallResult(true, "رد", 200)
        )
        val r = caller(v, h, log, answers).run(false, false)
        assertTrue(r.ok)
        assertEquals("gemini اتندى مرتين وبعده groq", listOf("gemini", "gemini", "groq"), log)
        assertEquals(3, r.attempts)
    }

    @Test
    fun noProviderIsCalledMoreThanTwiceInOneTurn() {
        val v = vault()
        val h = ProviderHealthStore(FakePrefs())
        val log = ArrayList<String>()
        caller(v, h, log, emptyMap()).run(false, false)
        assertTrue("أكتر من نداءين لمزوّد واحد: " + log, log.groupingBy { it }.eachCount().values.all { it <= ProviderCaller.MAX_TRIES_PER_PROVIDER })
    }

    @Test
    fun whenEverythingIsCoolingNothingIsCalledAndTheMessageNamesWhoIsWaiting() {
        val v = vault()
        val h = ProviderHealthStore(FakePrefs())
        for (id in listOf("gemini", "groq", "openrouter", "local")) h.failed(id, t0, 300_000L)
        val log = ArrayList<String>()
        val r = caller(v, h, log, emptyMap()).run(false, false)
        assertTrue(!r.ok)
        assertEquals(0, r.attempts)
        assertTrue("مفيش نداء المفروض: " + log, log.isEmpty())
        assertTrue("الرسالة لازم تسمّي مزوّد: " + r.text, r.text.contains("Gemini"))
        assertTrue("الرسالة لازم تقول مستني: " + r.text, r.text.contains("مستني"))
        assertTrue("الرسالة لازم تقول امتى: " + r.text, r.text.contains(":"))
    }

    @Test
    fun whenTheCloudProvidersAreCoolingTheLocalModelStillAnswers() {
        val v = vault()
        val h = ProviderHealthStore(FakePrefs())
        for (id in listOf("gemini", "groq", "openrouter")) h.failed(id, t0, 300_000L)
        val log = ArrayList<String>()
        val r = caller(v, h, log, mapOf("local" to CallResult(true, "من المحلي", 200))).run(false, false)
        assertTrue(r.ok)
        assertEquals(listOf("local"), log)
        assertEquals("local", r.providerId)
    }

    @Test
    fun aSuccessResetsTheFailureCountAndCountsTheCall() {
        val v = vault()
        val h = ProviderHealthStore(FakePrefs())
        h.failed("gemini", t0, 0L)
        assertEquals(1, h.get("gemini").fails)
        val log = ArrayList<String>()
        caller(v, h, log, mapOf("gemini" to CallResult(true, "تمام", 200))).run(false, false)
        assertEquals(0, h.get("gemini").fails)
        assertEquals(1, h.get("gemini").callsToday)
        assertEquals(ProviderHealthStore.day(t0), h.get("gemini").day)
    }

    @Test
    fun offlineNeverCallsARemoteProvider() {
        val v = vault()
        val h = ProviderHealthStore(FakePrefs())
        val log = ArrayList<String>()
        val r = caller(v, h, log, mapOf("local" to CallResult(true, "من المحلي", 200))).run(true, false)
        assertTrue(r.ok)
        assertEquals(listOf("local"), log)
        assertEquals("local", r.providerId)
    }

    @Test
    fun offlineWithNoLocalModelRefusesInsteadOfFallingBackToARemoteOne() {
        val v = FakeVault(listOf(k("gemini", 10), k("groq", 20)))
        val h = ProviderHealthStore(FakePrefs())
        val log = ArrayList<String>()
        val r = caller(v, h, log, mapOf("gemini" to CallResult(true, "ماكانش المفروض", 200))).run(true, false)
        assertTrue(!r.ok)
        assertTrue("مفيش اتصال خارجي في الوضع بدون نت: " + log, log.isEmpty())
        assertTrue(r.text, r.text.contains("مفيش موديل محلي"))
    }

    @Test
    fun anEmptySuccessIsNotTreatedAsAnAnswer() {
        val v = vault()
        val h = ProviderHealthStore(FakePrefs())
        val log = ArrayList<String>()
        val answers = mapOf(
            "gemini" to CallResult(true, "", 200),
            "groq" to CallResult(true, "رد حقيقي", 200)
        )
        val r = caller(v, h, log, answers).run(false, false)
        assertTrue(r.ok)
        assertEquals("groq", r.providerId)
        assertEquals("رد حقيقي", r.text)
    }
}
