package com.fathyoman.appfactory

import com.builder.htmlapp.engine.MemoryCrypto
import com.builder.htmlapp.engine.NovaSelfStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * تخزين الذات: المنطق الوحيد اللي في الكوتلن، ومحتاج يتبني عشان يتأكد.
 *
 * مش بيلمس أندرويد: بيستخدم ملفات مؤقتة، فبيشتغل في CI من غير محاكي. اللي مش مغطّى هنا:
 * قراءة/كتابة [NovaSelfStore.load]/[NovaSelfStore.save] مع Context (محتاجة تليفون أو Robolectric)،
 * وتحويل الـJSON (بيتغطى من ناحية JS، و[org.json] مش متاح في اختبارات JVM العادية).
 */
class NovaSelfStoreTest {

    private fun tmp(): File = File.createTempFile("nova-self-", ".json").also { it.delete() }

    @Test
    fun writesAndReadsBack() {
        val f = tmp()
        assertTrue(NovaSelfStore.writeText(f, "{\"open_count\":3}"))
        assertEquals("{\"open_count\":3}", NovaSelfStore.readText(f))
        f.delete()
    }

    @Test
    fun missingFileIsEmptyNotAnError() {
        val f = File("/tmp/definitely-not-here-" + System.nanoTime() + ".json")
        assertEquals("", NovaSelfStore.readText(f))
        assertFalse(f.exists())
    }

    @Test
    fun secondWriteReplacesTheFirst() {
        val f = tmp()
        assertTrue(NovaSelfStore.writeText(f, "first"))
        assertTrue(NovaSelfStore.writeText(f, "second"))
        assertEquals("second", NovaSelfStore.readText(f))
        assertFalse(File(f.absolutePath + ".tmp").exists())
        f.delete()
    }

    @Test
    fun encryptedFileIsNotReadableAsPlainText() {
        val f = tmp()
        val key = ByteArray(32) { it.toByte() }
        assertTrue(NovaSelfStore.writeText(f, "قهوة سادة", key))
        assertEquals("قهوة سادة", NovaSelfStore.readText(f, key))
        val raw = f.readBytes().toString(Charsets.UTF_8)
        assertFalse(raw.contains("قهوة"))
        f.delete()
    }

    @Test
    fun wrongKeyReturnsEmptyInsteadOfGarbage() {
        val f = tmp()
        assertTrue(NovaSelfStore.writeText(f, "قهوة سادة", ByteArray(32) { 1 }))
        assertEquals("", NovaSelfStore.readText(f, ByteArray(32) { 2 }))
        f.delete()
    }

    @Test
    fun cryptoRejectsShortKeys() {
        var threw = false
        try {
            MemoryCrypto.encrypt(ByteArray(16), "x".toByteArray())
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun utf8SurvivesTheRoundTrip() {
        val f = tmp()
        val text = "{\"persona_revision\":\"nova-r2\",\"text\":\"فات ٣ أيام\"}"
        assertTrue(NovaSelfStore.writeText(f, text))
        assertEquals(text, NovaSelfStore.readText(f))
        assertNotEquals(0, f.length())
        f.delete()
    }
}
