package com.builder.htmlapp.nativeui

/**
 * تعبير الوحش المرتبط بالرد نفسه، مش بالحالة بس.
 *
 * الشات بيقول الوحش أي تعبير مع كل رد: رد فرحان يبان فرحان، ورد فيه اعتذار يبان متعاطف،
 * وسؤال محتاج تفكير يبان جاد. من غير تعبير، الوحش بيرجع لشكل الحالة (ساكت/بيسمع/بيفكر/بيتكلم).
 *
 * التصنيف هنا تقريبي ومقصود يكون بسيط: الشات يقدر يبعت تعبير صريح لو عنده معلومة أحسن.
 */
enum class AvatarExpression {
    NONE, HAPPY, SURPRISED, SAD, SERIOUS;

    companion object {

        private val HAPPY_WORDS = listOf(
            "تمام", "حلو", "جميل", "مبروك", "يا سلام", "عظيم", "رائع", "هههه", "ههه",
            "😂", "😄", "😊", "🙂", "❤", "👍", "خلصت", "بالتوفيق"
        )
        private val SURPRISED_WORDS = listOf(
            "مش معقول", "بجد", "فعلاً", "فعلا", "غريبة", "أول مرة", "اول مرة",
            "😮", "😲", "!", "؟!"
        )
        private val SAD_WORDS = listOf(
            "آسف", "اسف", "للأسف", "للاسف", "معلش", "زعلان", "حزين", "مش قادر",
            "خسارة", "معذرة", "😔", "😞", "💔"
        )
        private val SERIOUS_WORDS = listOf(
            "المشكلة", "لازم", "خلينا", "الخلاصة", "بس خد بالك", "تحذير", "خطر",
            "مهم", "بالظبط", "الفرق", "السبب"
        )

        /**
         * تصنيف سريع من نص الرد. بيرجّع [SERIOUS] للسؤال الطويل اللي مش فيه أي إشارة تانية،
         * و[NONE] لما مفيش سبب واضح — عشان الوحش ما يبانش بيعبّر غلط.
         */
        fun forReply(text: String): AvatarExpression {
            val s = text.trim()
            if (s.isEmpty()) return NONE
            fun any(words: List<String>) = words.any { s.contains(it) }
            return when {
                any(HAPPY_WORDS) -> HAPPY
                any(SURPRISED_WORDS) -> SURPRISED
                any(SAD_WORDS) -> SAD
                any(SERIOUS_WORDS) -> SERIOUS
                s.length > 160 -> SERIOUS
                else -> NONE
            }
        }
    }
}

/** حركة قصيرة مرتبطة بحالة التطبيق، مش بالرد. */
enum class AvatarReaction {
    /** مفيش حركة خاصة. */
    NONE,

    /** الشات مستني رد: نظرة لفوق وجفن نص مقفول، بتفضل ماسكة لحد ما الرد يوصل. */
    WAITING,

    /** حصل خطأ: جفن مقفول ورجة راس قصيرة، بتخلص لوحدها. */
    ERROR
}
