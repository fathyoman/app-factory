package com.builder.htmlapp.knowledge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * خطوة تأكيد درايف، بصفحة اصطناعية بنفس شكل الصفحة اللي اتقاست (٢٥ ديسمبر):
 * فورم واحد action=https://drive.usercontent.google.com/download ومدخلات
 * id / export=download / confirm=t / uuid. مفيش شبكة ومفيش معرّفات حقيقية هنا.
 */
class DriveConfirmTest {

    private val gz = byteArrayOf(0x1f, 0x8b.toByte())

    private fun confirmPage(id: String = "FAKEID1234567890", uuid: String = "FAKE-UUID-1") = """
        <html><body>
        <p>Google Drive - Quota exceeded</p>
        <form id="download-form" action="https://drive.usercontent.google.com/download" method="get">
          <input type="hidden" name="id" value="$id">
          <input type="hidden" name="export" value="download">
          <input type="hidden" name="confirm" value="t">
          <input type="hidden" name="uuid" value="$uuid">
        </form>
        </body></html>
    """.trimIndent()

    @Test
    fun `the confirm form is read from the page itself`() {
        val f = DriveConfirm.parseForm(confirmPage())
        assertNotNull(f)
        assertEquals("https://drive.usercontent.google.com/download", f!!.action)
        assertEquals(listOf("id", "export", "confirm", "uuid"), f.params.map { it.first })
        assertEquals("download", f.params.first { it.first == "export" }.second)
        assertEquals("t", f.params.first { it.first == "confirm" }.second)
    }

    @Test
    fun `the confirm url carries the page's own values, nothing guessed`() {
        val url = DriveConfirm.confirmUrl(DriveConfirm.parseForm(confirmPage(uuid = "AB-CD_1"))!!)
        assertTrue(url.startsWith("https://drive.usercontent.google.com/download?"))
        assertTrue(url.contains("id=FAKEID1234567890"))
        assertTrue(url.contains("export=download"))
        assertTrue(url.contains("confirm=t"))
        assertTrue(url.contains("uuid=AB-CD_1"))
    }

    @Test
    fun `a confirm page leads to the second request`() {
        val d = DriveConfirm.decide("text/html; charset=utf-8", null, confirmPage(), confirms = 0)
        assertTrue("لازم يطلب التأكيد مرة واحدة", d is DriveConfirm.Decision.Confirm)
        assertTrue((d as DriveConfirm.Decision.Confirm).url.contains("confirm=t"))
    }

    @Test
    fun `a second confirm page is refused, not looped`() {
        val d = DriveConfirm.decide("text/html", null, confirmPage(), confirms = 1)
        assertTrue(d is DriveConfirm.Decision.Reject)
        assertTrue((d as DriveConfirm.Decision.Reject).why.contains("صفحة تأكيد تانية"))
    }

    @Test
    fun `gzip bytes are a download`() {
        assertTrue(DriveConfirm.decide("application/octet-stream", gz, null, confirms = 1) is DriveConfirm.Decision.Download)
    }

    @Test
    fun `html without a confirm form is refused`() {
        val d = DriveConfirm.decide("text/html", null, "<html><body>Sign in</body></html>", confirms = 0)
        assertTrue(d is DriveConfirm.Decision.Reject)
        assertTrue((d as DriveConfirm.Decision.Reject).why.contains("من غير فورم"))
    }

    @Test
    fun `a form on a plain http action is not used`() {
        val html = confirmPage().replace("https://drive.usercontent.google.com/download", "http://drive.usercontent.google.com/download")
        assertNull(DriveConfirm.parseForm(html))
    }
}
