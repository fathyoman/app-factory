package com.builder.htmlapp.access

/**
 * البوابة الواحدة اللي كل جسر بيقف عليها: هل الصفحة اللي بتنادي دلوقتي صفحتنا المحلية؟
 *
 * الجسور بتاخدها وقت التركيب (attach) مش بتعمل الفحص بنفسها، فالجسر الجديد بياخد نفس البوابة
 * بالقوة بدل ما حد يفتكر يحط الفحص. الفحص نفسه في MainActivity.isTrustedCaller.
 */
fun interface TrustedCaller {
    fun ok(): Boolean

    companion object {
        /** للتستات بس. أي استخدام في الإنتاج معناه جسر مفتوح للكل. */
        @JvmField
        val ALWAYS: TrustedCaller = TrustedCaller { true }

        /** جسر ماتركّبش على بوابة بيفضل مقفول، مش مفتوح. الفشل في الاتجاه الآمن. */
        @JvmField
        val DENY: TrustedCaller = TrustedCaller { false }
    }
}
