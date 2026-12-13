package com.builder.htmlapp.life

/** حالة نوفا. منطق صافي من غير أندرويد علشان يتختبر لوحده. */
data class LifeState(
    val energy: Int = 80,
    val lastSeen: Long = 0,
    val lastSpoke: Long = 0,
    val day: Long = 0,
    val spokenToday: Int = 0,
)

enum class Sense { TICK, PLUGGED, UNPLUGGED, BATTERY_LOW, SCREEN_ON, APP_OPENED }

data class Beat(val state: LifeState, val face: String, val mood: String, val say: String?)

object NovaLife {
    const val MAX_PER_DAY = 4
    const val MIN_GAP_MS = 2 * 60 * 60 * 1000L
    const val MISS_MS = 8 * 60 * 60 * 1000L

    /** hour من 0 لـ23، و day رقم اليوم المحلي. */
    fun beat(old: LifeState, sense: Sense, now: Long, hour: Int, day: Long, battery: Int, charging: Boolean): Beat {
        var s = old.copy(energy = battery.coerceIn(0, 100))
        if (s.day != day) s = s.copy(day = day, spokenToday = 0)
        if (s.lastSeen == 0L || sense == Sense.APP_OPENED) s = s.copy(lastSeen = now)

        val night = hour >= 23 || hour < 8
        val missing = now - s.lastSeen >= MISS_MS
        val (face, mood) = when {
            charging -> "😌" to "باشحن ومرتاح"
            s.energy <= 15 -> "🥱" to "تعبان، محتاج شاحن"
            night -> "😴" to "نعسان"
            missing -> "🥺" to "وحشتني"
            else -> "🙂" to "صاحي ومعاك"
        }

        val line = when {
            sense == Sense.BATTERY_LOW && !charging -> "طاقتي قربت تخلص، وصلني بالشاحن."
            sense == Sense.PLUGGED && hour >= 21 -> "بشحن أهو. لو هتنام، تصبح على خير."
            sense == Sense.SCREEN_ON && missing -> "بقالنا كتير ما اتكلمناش. عامل إيه؟"
            else -> null
        }
        val allowed = line != null && !night && s.spokenToday < MAX_PER_DAY &&
            (s.lastSpoke == 0L || now - s.lastSpoke >= MIN_GAP_MS)
        if (allowed) s = s.copy(lastSpoke = now, spokenToday = s.spokenToday + 1)
        return Beat(s, face, mood, if (allowed) line else null)
    }
}
