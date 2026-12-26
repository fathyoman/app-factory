package com.builder.htmlapp.voice

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * قواعد أمر السماع من الشات: إيه اللي يشغّل، وإيه اللي يقفل، وإيه اللي **مايصحّش** يلمس الميك.
 *
 * الحالة السلبية أهم من الإيجابية: تشغيل السماع بالغلط معناه ميك مفتوح بيسمع كلام البيت من غير
 * ما حد طلبه. عشان كده كل جملة من الجمل اللي فتحي قال إنها مش أمر ليها تست هنا.
 */
class VoiceCommandTest {

    private fun start(text: String) = assertEquals(
        "«" + text + "» المفروض تشغّل السماع",
        VoiceCommand.Action.START, VoiceCommand.read(text)
    )

    private fun stop(text: String) = assertEquals(
        "«" + text + "» المفروض تقفل السماع",
        VoiceCommand.Action.STOP, VoiceCommand.read(text)
    )

    private fun none(text: String) = assertEquals(
        "«" + text + "» المفروض ماتعملش حاجة",
        VoiceCommand.Action.NONE, VoiceCommand.read(text)
    )

    /* ---------- ١) التشغيل: فعل أمر + كلمة السماع ---------- */

    @Test
    fun start_phrases_he_would_say() {
        start("شغّلي السماع")
        start("شغلي السماع")
        start("شغل السماع")
        start("ابدئي تسمعي")
        start("ابدأي تسمعي")
        start("خليكي سامعاني")
        start("افتحي المايك")
        start("افتح الميك")
        start("سمعيني")
        start("عايزك تسمعيني")
        start("محتاجك تسمعي")
    }

    @Test
    fun start_with_the_polite_prefixes_and_harakat() {
        start("يا نوفا شغلي السماع")
        start("لو سمحتي شغلي السماع")
        start("شَغِّلِي السَّمَاع")
        start("شغّلي السماع من فضلك")
        start("شغلي السماع؟")
    }

    /* ---------- ٢) الإيقاف ---------- */

    @Test
    fun stop_phrases_he_would_say() {
        stop("اقفلي السماع")
        stop("قفلي السماع")
        stop("بطّلي تسمعي")
        stop("بلاش تسمعي")
        stop("وقفي السماع")
        stop("اقفلي المايك")
        stop("الغي السماع")
        stop("كفاية تسمعي")
    }

    /* ---------- ٣) السلبي: الحاجات دي لازم تسيب الميك مقفول ---------- */

    @Test
    fun words_that_are_not_commands() {
        /* كلمة لوحدها مش طلب: «سامعاك» رد على كلام، و«سماع» كلمة ناقصة. */
        none("سامعاك")
        none("سماع")
        none("السماع")
        none("سمع")
        none("ميك")
    }

    @Test
    fun mic_inside_ordinary_talk() {
        none("المايك بتاع السماعة بايظ")
        none("المايك مش شغال في المكالمة")
        none("هو الميك بياخد كام ميجا")
        none("فين المايك في الموبايل")
    }

    @Test
    fun a_negated_sentence_does_not_start_listening() {
        none("مش عايزة تسمعي")
        none("مش عايزاك تسمعني")
        none("مش شغلي السماع")
        none("لا شغلي السماع")
        none("مفيش داعي تشغلي السماع")
    }

    @Test
    fun questions_and_other_tenses_do_not_start_listening() {
        none("السماع شغال؟")
        none("انتي بتسمعي؟")
        none("بتشغلي السماع؟")
        none("هو انتي شغالة سماع؟")
    }

    @Test
    fun the_same_words_for_something_else() {
        /* «شغلي» = شغلي أنا، و«سمعني أغنية» = شغّل حاجة، و«شغلي السماعة» = الصوت. */
        none("شغلي خلص النهاردة")
        none("شغلي النهاردة كان طويل")
        none("سمعني أغنية")
        none("سمعيني حاجة حلوة")
        none("شغلي السماعة")
        none("شغلي الصوت")
    }

    @Test
    fun nothing_or_too_long() {
        none("")
        none("   ")
        /* أمر جوه كلام طويل مش أمر: الجملة الطويلة بتروح للموديل زي ما هي. */
        none("امبارح كنت بتكلم مع صاحبي في الشغل وقال لي إن فكرة إن الواحد يقول شغلي السماع من الشات فكرة مش بطالة بس محتاجة ترتيب وتفكير")
        assertEquals("الحد لازم يكون ستين حرف", 60, VoiceCommand.MAX_COMMAND_CHARS)
    }

    /* ---------- ٤) شكل الجسر ---------- */

    @Test
    fun the_bridge_returns_the_three_words_the_page_reads() {
        /* الصفحة بتقارن النص بستة حروف بالظبط: start / stop / none. */
        assertEquals(VoiceCommand.Action.START, VoiceCommand.read("شغلي السماع"))
        assertEquals(VoiceCommand.Action.STOP, VoiceCommand.read("اقفلي السماع"))
        assertEquals(VoiceCommand.Action.NONE, VoiceCommand.read("سامعاك"))
    }
}
