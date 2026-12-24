package com.builder.htmlapp.localbrain

import com.builder.htmlapp.engine.HttpModelOpener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * مصادر موديل الذاكرة: جيت هاب الأول، وhuggingface بعده، وكل مصدر لازم يكون مضيفه مسموح.
 *
 * السبب: شبكة فتحي بترفض تحويل `huggingface.co` لعنوان، والتنزيل كان بيقف من غير سبب واضح.
 * وأي مصدر مضيفه مش في `hostAllowed` بيترفض قبل أول بايت — وده بالظبط اللي كان هيحصل لو
 * رفعنا على جيت هاب من غير ما نوسّع القايمة.
 */
class EmbedFilesTest {

    @Test
    fun githubComesFirstAndHuggingFaceIsTheFallback() {
        val model = EmbedFiles.modelUrls()
        val tok = EmbedFiles.tokenizerUrls()
        assertEquals(2, model.size)
        assertEquals(2, tok.size)
        assertTrue(model[0], model[0].startsWith("https://github.com/fathyoman/app-factory/releases/download/"))
        assertTrue(model[1], model[1].contains("huggingface.co"))
        assertTrue(tok[0], tok[0].startsWith("https://github.com/fathyoman/app-factory/releases/download/"))
        assertTrue(tok[1], tok[1].contains("huggingface.co"))
    }

    @Test
    fun theGithubUrlCarriesTheFileNameTheReleaseActuallyHolds() {
        /* اسم الأصل في الـrelease هو نفس اسم الملف على الجهاز، مش مسار المستودع الداخلي. */
        assertTrue(EmbedFiles.modelUrls()[0].endsWith("/" + EmbedFiles.MODEL_NAME))
        assertTrue(EmbedFiles.tokenizerUrls()[0].endsWith("/" + EmbedFiles.TOKENIZER_NAME))
        assertTrue(EmbedFiles.modelUrls()[1].endsWith("/" + EmbedFiles.MODEL_PATH))
    }

    @Test
    fun everySourceHostIsAllowedBeforeTheFirstByte() {
        for (u in EmbedFiles.modelUrls() + EmbedFiles.tokenizerUrls()) {
            val h = EmbedFiles.hostOf(u)
            assertTrue("مضيف مش مسموح: " + h + " في " + u, HttpModelOpener.hostAllowed(h))
            assertTrue("رابط مش https: " + u, u.startsWith("https://"))
        }
    }

    @Test
    fun theCdnHostsGitHubRedirectsToAreAllowedToo() {
        assertTrue(HttpModelOpener.hostAllowed("release-assets.githubusercontent.com"))
        assertTrue(HttpModelOpener.hostAllowed("objects.githubusercontent.com"))
        assertTrue(HttpModelOpener.hostAllowed("us.aws.cdn.hf.co"))
        assertFalse(HttpModelOpener.hostAllowed("evil.example.com"))
        assertFalse(HttpModelOpener.hostAllowed("github.com.evil.example.com"))
    }

    @Test
    fun theHostIsReadFromTheUrlNotGuessed() {
        assertEquals("github.com", EmbedFiles.hostOf("https://github.com/a/b"))
        assertEquals("huggingface.co", EmbedFiles.hostOf("https://huggingface.co/x/y"))
        assertEquals("release-assets.githubusercontent.com",
            EmbedFiles.hostOf("https://release-assets.githubusercontent.com/p?x=1"))
    }
}
