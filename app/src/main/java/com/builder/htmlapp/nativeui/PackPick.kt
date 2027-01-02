package com.builder.htmlapp.nativeui

/**
 * «نزّل حزمة …»: اختيار الحزمة من الكلام، والكلام اللي بيتقال في كل حالة.
 *
 * العيب اللي كان: `install_pack` كان بينادي `PackStore.installNow` على طول — تنزيل وتسطيب على
 * الموبايل من غير كارت موافقة، بينما فتح تطبيق أو تشغيل فلاشة بيستنوا موافقة. القاعدة واحدة:
 * اللي بيغيّر حاجة على الجهاز بياخد كارت.
 *
 * المنطق هنا خالص (من غير أندرويد) عشان يتقاس: التطابق بالاسم، والحالات اللي مابتنزّلش حاجة،
 * والكلام اللي بيتقال في كل واحدة.
 */
object PackPick {

    /** حزمة زي ما الشات شايفها: المعرّف والاسم، وهل جاهزة للتنزيل. */
    data class Item(val id: String, val titleAr: String, val ready: Boolean)

    sealed class Result {
        /** حزمة واحدة واضحة — دي اللي بتاخد كارت. */
        data class One(val item: Item) : Result()
        /** أكتر من حزمة بنفس الاسم: مفيش تنزيل لحد ما يتحدّد. */
        data class Many(val titles: List<String>) : Result()
        /** الاسم مش في السجل. */
        data class Unknown(val want: String, val available: List<String>) : Result()
        /** الكلام مفيهوش اسم حزمة. */
        data class Blank(val available: List<String>) : Result()
        /** السجل فاضي. */
        object Empty : Result()
        /** موجودة بس لسه مش منشورة، فمفيش حاجة تتنزّل. */
        data class NotReady(val item: Item) : Result()
    }

    /**
     * [norm] بتوحّد الحروف (التشكيل وألف/ى/ة) — نفس [NativeIntent.norm] في التطبيق، ومتفوتة
     * كباراميتر عشان التست يشتغل من غير أندرويد.
     */
    fun resolve(want: String, known: List<Item>, norm: (String) -> String = { it }): Result {
        if (known.isEmpty()) return Result.Empty
        val titles = known.map { it.titleAr }
        val w = want.trim()
        if (w.isEmpty()) return Result.Blank(titles)
        val needle = norm(w)
        val hits = known.filter { norm(it.titleAr).contains(needle) || it.id.contains(w) }
        if (hits.isEmpty()) return Result.Unknown(w, titles)
        if (hits.size > 1) return Result.Many(hits.map { it.titleAr })
        val one = hits.first()
        return if (one.ready) Result.One(one) else Result.NotReady(one)
    }

    /** نص الرد لما مفيش كارت. `null` معناها «الحالة دي بتاخد كارت» ([Result.One]). */
    fun message(r: Result): String? = when (r) {
        is Result.One -> null
        is Result.Many -> "فيه أكتر من حزمة بالاسم ده: " + r.titles.joinToString("، ") + " — حدّد أنهي واحدة."
        is Result.Unknown -> "مفيش حزمة اسمها «" + r.want + "». المتاح: " + r.available.joinToString("، ")
        is Result.Blank -> "أنزّل أنهي حزمة؟ المتاح: " + r.available.joinToString("، ")
        Result.Empty -> "مفيش حزم في السجل لسه."
        is Result.NotReady -> "«" + r.item.titleAr + "» لسه مش منشورة، فمفيش حاجة تتنزّل."
    }

    /** عنوان الكارت. */
    fun cardTitle(item: Item): String = "تنزيل حزمة"

    /** جسم الكارت: اللي هيتعمل بالظبط لو وافق. */
    fun cardBody(item: Item): String = "أنزّل «" + item.titleAr + "» وأسطّبها على الموبايل"

    /** الرد اللي بيتقال وأنا مستني الموافقة — مابيدّعيش إنها نزلت. */
    fun waiting(item: Item): String =
        "مستني موافقتك: أنزّل «" + item.titleAr + "» وأسطّبها على الموبايل. الكارت جاهز — دوس «أيوه، اعملها» وأنا أنفّذ، أو «ما تعملش» وأنا ألغي."
}
