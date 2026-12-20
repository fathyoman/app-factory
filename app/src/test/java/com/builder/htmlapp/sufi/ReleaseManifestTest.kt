package com.builder.htmlapp.sufi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * قناة النشر: التطبيق كان بيقرا `releases/latest`، والـpre-release مش بيدخل في "latest"، فكل نسخة من
 * 1287 لـ1292 كانت غير مرئية لبيان الكتب. الاختيار بقى من قايمة الإصدارات: أعلى رقم عنده manifest.txt.
 */
class ReleaseManifestTest {

    private fun release(tag: String, manifest: Boolean, draft: Boolean = false): String {
        val asset = if (manifest) {
            """{"name":"manifest.txt","browser_download_url":"https://github.com/o/r/releases/download/$tag/manifest.txt"}"""
        } else {
            """{"name":"signed.apk","browser_download_url":"https://github.com/o/r/releases/download/$tag/signed.apk"}"""
        }
        return """{"tag_name":"$tag","draft":$draft,"prerelease":true,"assets":[$asset]}"""
    }

    @Test
    fun `the newest release with a manifest wins, even when it is a pre-release`() {
        val json = "[" + listOf(
            release("nova-1284", manifest = false),
            release("nova-1292", manifest = true),
            release("nova-1291", manifest = true)
        ).joinToString(",") + "]"
        assertEquals(
            "https://github.com/o/r/releases/download/nova-1292/manifest.txt",
            ReleaseManifest.pick(json)
        )
    }

    @Test
    fun `a draft is not published, so its manifest is not picked`() {
        val json = "[" + listOf(
            release("nova-1293", manifest = true, draft = true),
            release("nova-1292", manifest = true)
        ).joinToString(",") + "]"
        assertEquals(
            "https://github.com/o/r/releases/download/nova-1292/manifest.txt",
            ReleaseManifest.pick(json)
        )
    }

    @Test
    fun `no manifest anywhere means no url, not a made-up one`() {
        val json = "[" + listOf(release("nova-1284", manifest = false)).joinToString(",") + "]"
        assertNull(ReleaseManifest.pick(json))
    }

    @Test
    fun `a response that is not the shape we know gives nothing`() {
        assertNull(ReleaseManifest.pick("""{"message":"Not Found"}"""))
        assertNull(ReleaseManifest.pick(""))
    }

    @Test
    fun `the higher number wins even when it comes first in the list`() {
        val json = "[" + listOf(
            release("nova-1292", manifest = true),
            release("nova-1290", manifest = true)
        ).joinToString(",") + "]"
        assertEquals(
            "https://github.com/o/r/releases/download/nova-1292/manifest.txt",
            ReleaseManifest.pick(json)
        )
    }
}
