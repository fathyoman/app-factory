package com.builder.htmlapp.share

import com.builder.htmlapp.share.core.CapturedNode
import com.builder.htmlapp.share.core.LinkPicker
import com.builder.htmlapp.share.core.LinkSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPickerTest {

    private fun node(text: String, clickable: Boolean = false, top: Int = 0) =
        CapturedNode(text = text, className = "android.view.View", viewId = "", clickable = clickable, top = top)

    @Test fun picksFacebookShareLinkAndDropsTracking() {
        val screen = listOf(
            node("Ahmed Hassan"),
            node("شوفوا الخبر ده"),
            node("https://www.facebook.com/share/p/AbCdEf123/?mibextid=wwXIfr&fbclid=xyz")
        )
        val pick = LinkPicker.pick(screen)
        assertNotNull(pick)
        assertEquals("https://www.facebook.com/share/p/AbCdEf123/", pick!!.url)
        assertEquals(LinkSource.FACEBOOK_POST, pick.source)
    }

    @Test fun prefersPostLinkOverGenericLink() {
        val screen = listOf(
            node("https://example.com/article"),
            node("https://www.facebook.com/groups/12345/posts/67890/")
        )
        val pick = LinkPicker.pick(screen)!!
        assertTrue(pick.url.contains("/posts/67890"))
        assertEquals(LinkSource.FACEBOOK_POST, pick.source)
    }

    @Test fun ignoresCdnImagesAndReturnsNull() {
        val screen = listOf(
            node("https://scontent.fcai1-1.fbcdn.net/v/t39.30808-6/photo.jpg"),
            node("Like"),
            node("Comment")
        )
        assertNull(LinkPicker.pick(screen))
    }

    @Test fun ignoresFacebookSettingsPages() {
        assertNull(LinkPicker.clean("https://www.facebook.com/privacy/policy/?entry_point=1"))
        assertNull(LinkPicker.clean("https://www.facebook.com/help/1234"))
    }

    @Test fun unwrapsFacebookRedirect() {
        val wrapped = "https://l.facebook.com/l.php?u=https%3A%2F%2Fgithub.com%2Ffathyoman%2Fapp-factory&h=AT0"
        val clean = LinkPicker.clean(wrapped)!!
        assertEquals("https://github.com/fathyoman/app-factory", clean)
    }

    @Test fun githubLinkScoresBelowFacebookPost() {
        val gh = LinkPicker.score("https://github.com/fathyoman/app-factory")
        val fb = LinkPicker.score("https://www.facebook.com/share/p/AbC123/")
        assertEquals(LinkSource.GITHUB, gh!!.first)
        assertEquals(70, gh.second)
        assertEquals(100, fb!!.second)
    }

    @Test fun rejectsBareHost() {
        assertNull(LinkPicker.clean("https://www.facebook.com"))
        assertNull(LinkPicker.clean("https://www.facebook.com/"))
        assertNull(LinkPicker.clean("facebook.com"))
    }

    @Test fun trimsTrailingPunctuation() {
        val pick = LinkPicker.pick(listOf(node("شوف اللينك https://www.facebook.com/share/p/XyZ987/.")))
        assertEquals("https://www.facebook.com/share/p/XyZ987/", pick!!.url)
    }

    @Test fun deduplicatesSameUrl() {
        val screen = listOf(
            node("https://www.facebook.com/share/p/Same1/"),
            node("https://www.facebook.com/share/p/Same1/?fbclid=1")
        )
        assertEquals(1, LinkPicker.candidates(screen).size)
    }

    @Test fun clickableNodeWinsTie() {
        val screen = listOf(
            node("https://www.facebook.com/share/p/Tie1/", clickable = false),
            node("https://www.facebook.com/share/p/Tie2/", clickable = true)
        )
        val best = LinkPicker.pick(screen)!!
        assertTrue(best.url.contains("Tie2"))
    }

    @Test fun readsMbasicStoryLink() {
        val pick = LinkPicker.pick(listOf(node("https://mbasic.facebook.com/story.php?story_fbid=111&id=222&refid=17")))
        assertEquals(LinkSource.FACEBOOK_POST, pick!!.source)
        assertEquals("https://mbasic.facebook.com/story.php?story_fbid=111&id=222", pick.url)
    }

    @Test fun profileLinkIsStillUsableButLower() {
        val pick = LinkPicker.pick(listOf(node("https://www.facebook.com/some.page.name")))
        assertEquals(LinkSource.FACEBOOK_OTHER, pick!!.source)
        assertEquals(40, pick.score)
    }

    @Test fun emptyScreenGivesNull() {
        assertNull(LinkPicker.pick(emptyList()))
        assertNull(LinkPicker.pick(listOf(node(""), node("   "))))
    }
}
