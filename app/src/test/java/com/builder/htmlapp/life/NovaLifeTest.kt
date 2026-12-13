package com.builder.htmlapp.life

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NovaLifeTest {
    private val t = 1_000_000_000L
    private fun beat(s: LifeState, sense: Sense, hour: Int = 12, now: Long = t, battery: Int = 50) =
        NovaLife.beat(s, sense, now, hour, 1, battery, false)

    @Test fun speaksOnLowBattery() = assertNotNull(beat(LifeState(), Sense.BATTERY_LOW).say)

    @Test fun silentAtNight() = assertNull(beat(LifeState(), Sense.BATTERY_LOW, hour = 2).say)

    @Test fun respectsGap() {
        val first = beat(LifeState(), Sense.BATTERY_LOW)
        assertNull(beat(first.state, Sense.BATTERY_LOW, now = t + 60_000).say)
    }

    @Test fun respectsDailyLimit() =
        assertNull(beat(LifeState(day = 1, spokenToday = NovaLife.MAX_PER_DAY), Sense.BATTERY_LOW).say)

    @Test fun missesOwner() =
        assertEquals("وحشتني", beat(LifeState(lastSeen = 1), Sense.TICK, now = NovaLife.MISS_MS + 1).mood)
}
