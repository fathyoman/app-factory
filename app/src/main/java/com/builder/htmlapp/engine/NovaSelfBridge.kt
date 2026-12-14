package com.builder.htmlapp.engine

import android.content.Context
import android.webkit.JavascriptInterface
import java.util.function.BooleanSupplier

/**
 * جسر `window.NovaSelf`: قراءة وكتابة الذات، وبس.
 *
 * زي باقي الجسور في `MainActivity`: كل نداء بيتأكد من [trusted] الأول، وأي استثناء بيرجع نص
 * فاضي أو `false` بدل ما يوقّع الصفحة. مفيش منطق هنا: الصفحة بتحسب بـ`nova-state.js` وبتكتب
 * الناتج. الاسم من [Persona] مش من هنا، عشان الاسم يفضل مصدر واحد.
 *
 * العقد:
 *   read()        → نص JSON (فاضي لو مفيش حاجة)
 *   write(json)   → true لو اتحفظ
 *   wipe()        → true لو اتمسح
 *   name()        → الاسم المختار
 */
class NovaSelfBridge(
    private val ctx: Context,
    private val trusted: BooleanSupplier
) {

    @JavascriptInterface
    fun read(): String = if (!trusted.asBoolean) "" else NovaSelfStore.readText(NovaSelfStore.file(ctx))

    @JavascriptInterface
    fun write(json: String): Boolean {
        if (!trusted.asBoolean) return false
        val text = json.orEmpty()
        if (text.isEmpty() || text.length > MAX_BYTES) return false
        return NovaSelfStore.writeText(NovaSelfStore.file(ctx), text)
    }

    @JavascriptInterface
    fun wipe(): Boolean = if (!trusted.asBoolean) false else NovaSelfStore.wipe(ctx)

    @JavascriptInterface
    fun name(): String = if (!trusted.asBoolean) "" else try {
        Persona.name()
    } catch (t: Throwable) {
        ""
    }

    private companion object {
        /** الذات نص صغير. أي حاجة أكبر من ده مش ذات، ومش هتدخل ملف. */
        const val MAX_BYTES = 8 * 1024
    }
}
