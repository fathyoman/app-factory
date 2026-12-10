package com.builder.htmlapp.outbox

import com.builder.htmlapp.engine.Risk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxPolicyTest {

    @Test fun backoffDoublesAndCaps() {
        assertEquals(0L, OutboxPolicy.backoffMinutes(0))
        assertEquals(2L, OutboxPolicy.backoffMinutes(1))
        assertEquals(4L, OutboxPolicy.backoffMinutes(2))
        assertEquals(8L, OutboxPolicy.backoffMinutes(3))
        assertEquals(16L, OutboxPolicy.backoffMinutes(4))
        assertEquals(32L, OutboxPolicy.backoffMinutes(5))
        assertEquals(60L, OutboxPolicy.backoffMinutes(6))
        assertEquals(60L, OutboxPolicy.backoffMinutes(40))
    }

    @Test fun nextAttemptIsMinutesAway() {
        val now = 1_000_000L
        assertEquals(now + 2 * 60_000L, OutboxPolicy.nextAttemptAt(now, 1))
        assertEquals(now + 60 * 60_000L, OutboxPolicy.nextAttemptAt(now, 9))
    }

    @Test fun givesUpAfterFiveAttempts() {
        assertFalse(OutboxPolicy.giveUp(4))
        assertTrue(OutboxPolicy.giveUp(5))
        assertTrue(OutboxPolicy.giveUp(6))
    }

    @Test fun inflightBecomesUnknownOnlyAfterAMinute() {
        val created = 5_000_000L
        assertFalse(OutboxPolicy.isStaleInflight(created, created + 59_000))
        assertTrue(OutboxPolicy.isStaleInflight(created, created + 60_000))
        assertTrue(OutboxPolicy.isStaleInflight(created, created + 600_000))
    }

    @Test fun replayAllowsTheSameAnswer() {
        assertEquals(OutboxPolicy.Replay.OK, OutboxPolicy.replay(Risk.SEND, Risk.SEND))
        assertEquals(OutboxPolicy.Replay.OK, OutboxPolicy.replay(Risk.SAFE, Risk.SAFE))
    }

    @Test fun replayAsksAgainWhenTheRiskGrew() {
        assertEquals(OutboxPolicy.Replay.ASK_AGAIN, OutboxPolicy.replay(Risk.SAFE, Risk.SEND))
        assertEquals(OutboxPolicy.Replay.ASK_AGAIN, OutboxPolicy.replay(Risk.SEND, Risk.DELETE))
        assertEquals(OutboxPolicy.Replay.ASK_AGAIN, OutboxPolicy.replay(Risk.SAFE, Risk.SECURITY))
    }

    @Test fun replayCancelsMoney() {
        assertEquals(OutboxPolicy.Replay.CANCEL, OutboxPolicy.replay(Risk.SEND, Risk.MONEY))
        assertEquals(OutboxPolicy.Replay.CANCEL, OutboxPolicy.replay(Risk.SAFE, Risk.MONEY))
    }

    @Test fun replayAllowsWhenTheRiskFell() {
        assertEquals(OutboxPolicy.Replay.OK, OutboxPolicy.replay(Risk.SEND, Risk.SAFE))
    }

    @Test fun replayParsesStoredNamesAndFallsBackToSend() {
        assertEquals(OutboxPolicy.Replay.OK, OutboxPolicy.replay("SEND", "SEND"))
        assertEquals(OutboxPolicy.Replay.CANCEL, OutboxPolicy.replay("send", "MONEY"))
        // صف قديم أو مكتوب بايد مش معروف: بنعامله كإرسال، أخطر من إننا نسيبه يعدي كأنه آمن.
        assertEquals(Risk.SEND, OutboxPolicy.parse(""))
        assertEquals(Risk.SEND, OutboxPolicy.parse(null))
        assertEquals(Risk.SEND, OutboxPolicy.parse("garbage"))
        // نص مش معروف بيتقرا كإرسال، فمش بيعدي على إنه آمن.
        assertEquals(OutboxPolicy.Replay.OK, OutboxPolicy.replay("garbage", "SEND"))
        assertEquals(OutboxPolicy.Replay.ASK_AGAIN, OutboxPolicy.replay("garbage", "DELETE"))
    }
}
