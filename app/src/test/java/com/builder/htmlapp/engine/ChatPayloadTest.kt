package com.builder.htmlapp.engine

import com.builder.htmlapp.engine.ChatPayload
import com.builder.htmlapp.engine.LocalModelPresets
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPayloadTest {

    @Test
    fun `الطلب من غير صورة بيكون نص بسيط`() {
        val json = JSONObject(ChatPayload.build("m", "sys", "اعمل حاجة"))
        assertEquals("m", json.getString("model"))
        val user = json.getJSONArray("messages").getJSONObject(1)
        assertEquals("اعمل حاجة", user.getString("content"))
    }

    @Test
    fun `الطلب بصورة بيحط data url جوه content`() {
        val json = JSONObject(ChatPayload.build("m", "sys", "شوف الشاشة", "QUJD"))
        val content = json.getJSONArray("messages").getJSONObject(1).getJSONArray("content")
        assertEquals(2, content.length())
        assertEquals("text", content.getJSONObject(0).getString("type"))
        val url = content.getJSONObject(1).getJSONObject("image_url").getString("url")
        assertTrue(url.startsWith("data:image/jpeg;base64,"))
        assertTrue(url.endsWith("QUJD"))
    }

    @Test
    fun `عنوان النموذج المحلي صح`() {
        assertEquals("http://127.0.0.1:8080/v1", LocalModelPresets.forDevice())
        assertTrue(LocalModelPresets.forLanHost("192.168.1.5").contains("192.168.1.5"))
    }

    @Test
    fun `لقطة الشاشة JPEG والطلب يعلن نفس النوع`() {
        var d = java.io.File("").absoluteFile
        while (d.parentFile != null && !java.io.File(d, "gradle.properties").exists()) d = d.parentFile!!
        val src = java.io.File(d, "app/src/main/java/com/builder/htmlapp/NovaAccessibilityService.java").readText()
        assertTrue("التقاط الشاشة لا يستخدم JPEG", src.contains("Bitmap.CompressFormat.JPEG"))
        assertTrue("طلب الرؤية لا يعلن image/jpeg", ChatPayload.build("m", "sys", "شوف", "QUJD").contains("data:image/jpeg;base64,"))
    }

}
