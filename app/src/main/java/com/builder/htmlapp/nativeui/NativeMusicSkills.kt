package com.builder.htmlapp.nativeui

import com.builder.htmlapp.engine.Risk
import com.builder.htmlapp.engine.ToolSkill

/**
 * الموسيقى: تشغيل من مكتبة الموبايل بالاسم، ووقف اللي شغال.
 *
 * الدليل: بعد التشغيل بنسأل المشغّل نفسه «شغال؟» ([Music.isPlaying]) — مش بنفترض من نيّة الأمر.
 * والإذن: لو إذن الصوت مقفول بنقولها بالحرف، ومابنشغّلش ولا بنقول «شغال».
 */
object NativeMusicSkills {

    const val ARG_QUERY = "query"

    /** نتيجة محاولة التشغيل. */
    sealed class Played {
        data class Playing(val title: String, val artist: String) : Played()
        object NoPermission : Played()
        object NotFound : Played()
        object Failed : Played()
    }

    /** اللي الأدوات محتاجاه من مشغّل الموسيقى. */
    interface Music {
        /** بيدوّر في المكتبة ويشغّل أفضل نتيجة، ويرجّع اللي شغال فعلًا. */
        fun play(query: String): Played

        /** بيوقف اللي شغال ويرجّع true لو المشغّل بقى مش شغال. */
        fun stop(): Boolean

        /** اسم اللي شغال دلوقت، أو null. */
        fun current(): String?
    }

    fun build(enabled: Boolean, music: Music?, now: () -> Long): List<ToolSkill> {
        if (!enabled || music == null) return emptyList()
        return listOf(playTool(music, now), stopTool(music))
    }

    fun ids(enabled: Boolean, music: Music?): List<String> = build(enabled, music) { 0L }.map { it.id }

    /** نص نتيجة التشغيل — دالة خالصة عشان تتقاس لوحدها. */
    fun playLine(p: Played, query: String): Pair<Boolean, String> = when (p) {
        is Played.Playing -> true to ("بشغّل " + p.title + (if (p.artist.isBlank()) "" else " — " + p.artist) + ".")
        Played.NoPermission ->
            false to "إذن الصوت مقفول للتطبيق، فما شغلتش حاجة. فا يفتحه من إعدادات التطبيق ← الأذونات ← الموسيقى والصوت."
        Played.NotFound -> false to ("مفيش أغنية في المكتبة اسمها فيه «" + query + "».")
        Played.Failed -> false to "المشغّل ما اشتغلش (الملف مش قابل للتشغيل أو مشغّل تاني ماسكه)، فما اعتبرتهاش حصلت."
    }

    private fun playTool(music: Music, now: () -> Long) = tool(
        "play_music",
        "دوّر في مكتبة الموبايل بالاسم أو اسم الفنان وشغّل أفضل نتيجة. الوسيط " + ARG_QUERY + ".",
        mapOf(ARG_QUERY to "اسم الأغنية أو الفنان")
    ) { args ->
        val q = args[ARG_QUERY]?.trim().orEmpty()
        if (q.isEmpty()) return@tool false to "محتاج اسم أغنية أو فنان."
        val card = PendingActions.create("تشغيل موسيقى", "أشغّل «" + q + "» من مكتبة الموبايل", now()) {
            playLine(music.play(q), q)
        }
        false to ("مستني موافقتك: أشغّل «" + q + "».\n" +
            "دوس «" + card.approveLabel + "» وأنا أشغّل، أو «" + card.cancelLabel + "» وأنا ألغي.")
    }

    /** الوقف مش تغيير لحاجة جديدة — هو إيقاف شغل شغال، فمفيش كارت. */
    private fun stopTool(music: Music) = tool(
        "stop_music",
        "وقّف الموسيقى اللي شغالة. مفيش وسايط.",
        emptyMap()
    ) { _ ->
        val before = music.current()
        if (before == null) return@tool true to "مفيش حاجة شغالة دلوقت."
        if (music.stop()) true to ("وقفت " + before + ".")
        else false to ("المشغّل لسه شغال على " + (music.current() ?: before) + "، فما اعتبرتوش وقف.")
    }

    private fun tool(
        id: String,
        description: String,
        required: Map<String, String>,
        run: (Map<String, String>) -> Pair<Boolean, String>
    ): ToolSkill = object : ToolSkill {
        override val id: String get() = id
        override val description: String
            get() = if (required.isEmpty()) description
            else description + " الوسايط المطلوبة: " + required.keys.joinToString(", ") + "."
        override fun risk(args: Map<String, String>): Risk = Risk.SAFE
        override fun execute(args: Map<String, String>): Pair<Boolean, String> = run(args)
    }
}
