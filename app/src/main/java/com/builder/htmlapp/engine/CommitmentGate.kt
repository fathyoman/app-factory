package com.builder.htmlapp.engine

/**
 * Whether the thing the model aimed at is a control that commits something.
 *
 * The loop used to look only at the model's own words: an action whose text said "delete" or "pay"
 * was stopped, and a tap was stopped by nothing at all. But the risk of a tap is in the label of the
 * control under it, and that label comes from the screen, not from the model. So the label is read
 * here before the press.
 *
 * The match is positional, not "the word is somewhere in the label". A button says what it does and
 * says it first or last: "Place your order", "Buy now", "احذف الصورة", "تأكيد الطلب". A row that
 * merely shares the word is navigation and commits nothing: "Your Orders", "Order status",
 * "طلباتي", "سلة الشراء". Matching the word anywhere makes those two the same thing, which is how a
 * gate either blocks navigation forever or waves a commitment through.
 *
 * Two further rules keep the noun forms out: a definite noun is not an instruction ("الدفع",
 * "الشراء", "the order"), and a label that carries a heading word ("status", "details", "حالة",
 * "تفاصيل") is a heading, not a button.
 *
 * Idea from Ultra-Agent's `agent/ActionGate.kt` (AGPL-3.0-only). That project is read as a
 * description only; nothing was copied from it and no code was taken, per the queue rule. The three
 * words Ultra-Agent excludes on purpose are excluded here too, for the same reason it gives: a
 * permission dialog says "allow", "sign" and "apply", and stopping on those stops the agent on the
 * very screen it is trying to get through.
 */
object CommitmentGate {

    /**
     * A control that commits something. [word] is the phrase that made it a commitment, as it reads
     * in the label; [risk] is how the existing classifier places it, or null when the classifier
     * knows nothing about the phrase and the loop should just ask.
     */
    data class Commitment(val word: String, val risk: Risk?)

    /** Tokens that can sit inside a phrase without changing it: "place **your** order". */
    private val skippable = setOf("your", "my", "our", "the", "a", "an", "all", "this", "that")

    /** Words that make a label a heading or a container rather than a button. */
    private val headings = setOf(
        "status", "details", "detail", "history", "summary", "info", "information", "number",
        "date", "tracking", "help", "settings", "policy", "terms", "list",
        "حاله", "تفاصيل", "تفصيل", "سجل", "ملخص", "معلومات", "رقم", "تاريخ", "تعقب",
        "مساعده", "اعدادات", "سياسه", "شروط", "قائمه"
    )

    /**
     * Whole labels that are navigation even though they carry a commitment word. Kept as an explicit
     * list because it is a decision about this product, not something a rule can derive.
     */
    private val navigation = setOf(
        "your orders", "my orders", "orders", "order history", "your order", "my order",
        "cart", "your cart", "my cart", "shopping cart", "wishlist", "your wishlist",
        "saved", "your saved", "sent", "drafts", "outbox", "archive",
        "طلباتي", "طلباتك", "طلبات", "سله التسوق", "السله", "المفضله", "المحفوظات",
        "المرسله", "المسودات", "الارشيف", "الاعدادات"
    )

    /** The phrases that commit. Arabic attaches its article, so the clitic rule below covers "للشراء". */
    private val phrases = listOf(
        listOf("buy"), listOf("buy", "now"), listOf("pay"), listOf("purchase"), listOf("checkout"),
        listOf("place", "order"), listOf("confirm", "order"), listOf("confirm", "and", "pay"),
        listOf("confirm"), listOf("send"), listOf("submit"), listOf("publish"), listOf("share"),
        listOf("delete"), listOf("remove"), listOf("uninstall"), listOf("erase"),
        listOf("clear", "data"), listOf("subscribe"), listOf("unsubscribe"), listOf("book"),
        listOf("reserve"), listOf("donate"), listOf("transfer"), listOf("withdraw"),
        listOf("اشتري"), listOf("اشتر"), listOf("شراء"), listOf("ادفع"), listOf("دفع"),
        listOf("تاكيد"), listOf("اكد"), listOf("احذف"), listOf("حذف"), listOf("امسح"), listOf("مسح"),
        listOf("ابعت"), listOf("ارسل"), listOf("ارسال"), listOf("احجز"), listOf("حجز"),
        listOf("اشترك"), listOf("سدد"), listOf("تحويل"), listOf("احفظ"), listOf("حفظ"),
        listOf("انشر"), listOf("شارك")
    )

    /**
     * Arabic prefixes that can sit in front of the word and leave it the same instruction. "حول" is
     * left out of the phrase list on purpose: in a settings screen it means "about", not "transfer".
     */
    private val prefixes = listOf("ال", "لل", "بال", "كال", "فال", "وال")

    /**
     * Of those, the ones that make the word a noun: "الدفع" and "طرق الدفع" name a thing. "لل" is not
     * one of them, because "اضغط هنا للشراء" is an instruction that has a noun inside it.
     */
    private val definite = prefixes - "لل"

    /** Arabic suffixes that keep the word an instruction: "احذفها" is still "delete". */
    private val verbSuffixes = listOf("ها", "ه", "هم", "ي", "ك", "نا", "لي", "لها", "لهم", "له")

    /** English endings that keep the word the same instruction: "deletes", "deleted", "placing". */
    private val verbEndings = listOf("s", "es", "ed", "d", "ing")

    /** Longest label that is still plausibly a button, in tokens. */
    private const val SHORT_LABEL = 4

    /**
     * The commitment in [label], or null when the label is not an instruction to commit anything.
     * An empty label is not judged: there is nothing to judge, and guessing is worse than saying so.
     */
    fun commitmentIn(label: String): Commitment? {
        val norm = IntentRouter.normalize(label)
        if (norm.isBlank()) return null
        if (isNavigation(norm)) return null
        val tokens = tokensOf(norm)
        if (tokens.isEmpty()) return null
        val heading = tokens.any { it in headings }
        for (phrase in phrases) {
            for (start in tokens.indices) {
                val end = matchAt(tokens, start, phrase) ?: continue
                if (isNounPhrase(tokens, start)) continue
                val counts = when {
                    end == tokens.lastIndex -> true
                    start == 0 && !heading -> true
                    !heading && tokens.size <= SHORT_LABEL -> true
                    else -> false
                }
                if (!counts) continue
                val word = tokens.subList(start, end + 1).joinToString(" ")
                val risk = RiskGate.classify(label).takeIf { it != Risk.SAFE }
                return Commitment(word, risk)
            }
        }
        return null
    }

    private fun isNavigation(norm: String): Boolean {
        if (norm in navigation) return true
        for (prefix in listOf("your ", "my ", "the ")) {
            if (norm.startsWith(prefix) && norm.removePrefix(prefix) in navigation) return true
        }
        return false
    }

    /** Letters and digits only, so punctuation and coordinates cannot join two words into one. */
    private fun tokensOf(norm: String): List<String> =
        Regex("[\\p{L}\\p{N}]+").findAll(norm).map { it.value }.toList()

    /**
     * The index of the last token of [phrase] when it starts at [at], or null. Skippable tokens are
     * allowed between the words of a phrase, which is what makes "place your order" one phrase.
     */
    private fun matchAt(tokens: List<String>, at: Int, phrase: List<String>): Int? {
        var i = at
        var last = -1
        for (word in phrase) {
            while (i < tokens.size && i > at && tokens[i] in skippable) i++
            if (i >= tokens.size) return null
            if (!sameWord(tokens[i], word)) return null
            last = i
            i++
        }
        return last
    }

    private fun sameWord(token: String, word: String): Boolean {
        if (token == word) return true
        if (word.all { it.code < 128 }) {
            if (!token.startsWith(word)) return false
            return token.removePrefix(word) in verbEndings
        }
        /* Arabic: a definite article in front makes the word a noun ("الدفع", "للشراء"), which the
           caller rejects separately; a pronoun on the end keeps it an instruction ("احذفها"). */
        if (prefixes.any { token.startsWith(it + word) }) return true
        return token.startsWith(word) && token.removePrefix(word) in verbSuffixes
    }

    /** "الدفع" and "الشراء" are the names of things, not things to do. */
    private fun isNounPhrase(tokens: List<String>, at: Int): Boolean {
        val token = tokens[at]
        return definite.any { token.startsWith(it) && token.length > it.length }
    }
}
