package com.builder.htmlapp.engine.chat

/**
 * البلوك اللي بيروح للبوت في `system_block`، واللي بيرجع في `prompt_source`.
 *
 * القاعدة: البلوك بيتبعت **بس** لما يكون فيه مهارة مختارة. غياب الحقل معناه «البوت يختار
 * مهارته بنفسه»؛ وحقل فاضي معناه حاجة تالتة عنده — فالفاضي مابيتبعتش خالص، مش بيتبعت فاضي.
 *
 * و`prompt_source` هو الدليل: البوت بيرجّعه `client_system_block` لما استخدم بلوكنا، و
 * `server_prompt` لما بنى برومبته بنفسه. سطر اللوج بيقول أي واحد حصل بالعربي، عشان البيلد
 * الجاي يتأكد من غير ما حد يقرا JSON خام.
 */
object BotPrompt {

    /** سقف البوت: أطول من كده بيتقص عنده، فبنقصه هنا ونحنا عارفين. */
    const val MAX_BLOCK = 8000

    /** البوت استخدم البلوك اللي بعتناه. */
    const val CLIENT_BLOCK = "client_system_block"

    /** البوت بنى برومبته بنفسه. */
    const val SERVER_PROMPT = "server_prompt"

    /**
     * اللي بيتبعت فعلًا. `null` معناها «مفيش حقل خالص» — مش سترينج فاضي.
     *
     * القص عند [MAX_BLOCK] من غير كسر حرف: النص عربي، والتقطيع عند بايت نص مشكلة، فبنقطع عند
     * حد الحروف ونشيل أي نصف سيروجيت في الآخر.
     */
    fun payload(block: String): String? {
        val t = block.trim()
        if (t.isEmpty()) return null
        if (t.length <= MAX_BLOCK) return t
        var cut = t.substring(0, MAX_BLOCK)
        if (cut.isNotEmpty() && Character.isHighSurrogate(cut[cut.length - 1])) {
            cut = cut.substring(0, cut.length - 1)
        }
        return cut.trim()
    }

    /** سطر اللوج: اللي رجع من البوت، ومعناه. */
    fun logLine(promptSource: String, sent: Boolean): String {
        val s = promptSource.trim()
        if (!sent) return "prompt_source=" + (if (s.isEmpty()) "مفيش" else s) + " (مفيش بلوك اتبعت)"
        return when (s) {
            CLIENT_BLOCK -> "prompt_source=client_system_block (البوت استخدم بلوك المهارة)"
            SERVER_PROMPT -> "prompt_source=server_prompt (البوت بنى برومبته بنفسه — البلوك ماوصلش)"
            "" -> "prompt_source=مفيش (البوت مارجّعش الحقل)"
            else -> "prompt_source=" + s
        }
    }
}
