package com.builder.htmlapp.knowledge

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * مانيفست المكتبة الكبيرة المشحون جوه الـAPK.
 *
 * ليه: كان `https://example.invalid/salma/parts.json`، يعني زرار «نزّل المكتبة الكبيرة» عمره ما
 * اشتغل، والافتراضي بيروح على دومين مش موجود. بقى ملف في الأصول، وبيتقرا قبل أي شبكة.
 *
 * اللي بيتقاس: الملف موجود، وبيمشي على `PartsManifest.parse` زي ما هو، ومجموع الأجزاء = حجم
 * الأرشيف، والترتيب متصل من ٠، وكل جزء له بصمة ومعرّف درايف.
 * اللي مابيتقاسش: التنزيل نفسه — ده على الجهاز.
 */
class ShippedPartsTest {

    private val asset = File("src/main/assets/knowledge/parts.json")

    @Test
    fun `the shipped manifest is in the apk assets`() {
        assertTrue("الملف مش في الأصول: " + asset.absolutePath, asset.isFile)
        assertTrue("الملف فاضي", asset.length() > 1000)
    }

    @Test
    fun `the shipped manifest parses with the same reader the download uses`() {
        val raw = asset.readText()
        val m = PartsManifest.parse(raw)
        assertNotNull("المانيفست المشحون مابيتقريش بالقارئ", m)
        assertEquals(88, m!!.parts.size)
        assertEquals(0, m.parts.first().n)
        assertEquals(87, m.parts.last().n)
    }

    @Test
    fun `the parts add up to the archive size`() {
        val o = JSONObject(asset.readText())
        val archive = o.getJSONObject("archive").getLong("bytes")
        val sum = o.getJSONArray("parts").let { arr ->
            (0 until arr.length()).sumOf { arr.getJSONObject(it).getLong("bytes") }
        }
        assertEquals("مجموع الأجزاء مش قد الأرشيف", archive, sum)
        assertEquals(2_202_041_936L, sum)
    }

    @Test
    fun `every part has a full sha and a drive id`() {
        val arr = JSONObject(asset.readText()).getJSONArray("parts")
        for (i in 0 until arr.length()) {
            val p = arr.getJSONObject(i)
            val sha = p.optString("sha256", "")
            assertTrue("بصمة ناقصة في الجزء $i: $sha", Regex("^[0-9a-f]{64}$").matches(sha))
            assertTrue("مفيش معرّف درايف في الجزء $i", p.optString("drive_file_id", "").isNotEmpty())
        }
    }

    @Test
    fun `the manifest carries an archive identity so two archives cannot be mixed`() {
        /* الهوية = بصمة الأرشيف. المانيفست نفسه مالوش حقل version، والبصمة هي اللي بتمنع
           خلط أجزاء أرشيفين. لو الحقل ده اتشال، الجسر مالوش طريقة يعرف إن المكتبة اتغيّرت. */
        val o = JSONObject(asset.readText())
        val sha = o.getJSONObject("archive").optString("sha256", "")
        assertTrue("مفيش بصمة أرشيف: " + sha, Regex("^[0-9a-f]{64}$").matches(sha))
        assertEquals("5320c1ddf605ae3c031cf2d178e32e9ef1ca444ddaae0c78fb1fd00daa5c279c", sha)
    }
}
