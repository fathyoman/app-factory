package com.builder.htmlapp.engine

import com.builder.htmlapp.localbrain.FailureKind
import com.builder.htmlapp.localbrain.GenResult
import com.builder.htmlapp.localbrain.ReplyMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GgufBrainModelClientTest {
    @Test fun passesTheWholeTurnToTheSharedBrainAndReturnsItsText() {
        var seenSystem = ""
        var seenUser = ""
        val client = GgufBrainModelClient { system, user ->
            seenSystem = system.orEmpty()
            seenUser = user
            GenResult.Ok("رد محلي", ReplyMetrics(1L, 2L, 1, 8, null))
        }

        assertEquals("رد محلي", client.decide("تعليمات نوفا", "افتح الإعدادات"))
        assertEquals("تعليمات نوفا", seenSystem)
        assertEquals("افتح الإعدادات", seenUser)
    }

    @Test fun aBusyOrFailedSharedBrainBecomesAnExplicitModelFailure() {
        val client = GgufBrainModelClient { _, _ ->
            GenResult.Failed("الموديل المحلي مشغول", FailureKind.BUSY)
        }
        try {
            client.decide("system", "user")
            throw AssertionError("a failed brain result must not look like an answer")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("مشغول"))
        }
    }
}
