package com.builder.htmlapp.nativeui

import com.builder.htmlapp.NovaAccessibilityService

/**
 * [NativeScreenSkills.Screen] فوق خدمة إمكانية الوصول الموجودة.
 *
 * الكتابة بتتأكد بقراءة الحقل تاني ([NovaAccessibilityService.readFieldText]) — لو القراءة رجعت
 * null، الكتابة ماتعتبرش حاصلة، لأننا مش قادرين نأكدها.
 */
class AndroidScreen : NativeScreenSkills.Screen {

    private fun svc(): NovaAccessibilityService? = try {
        NovaAccessibilityService.instance
    } catch (t: Throwable) {
        null
    }

    override fun available(): Boolean = svc() != null

    override fun read(): String? = try {
        svc()?.screenText()
    } catch (t: Throwable) {
        null
    }

    override fun version(): Long = try {
        svc()?.screenVersion() ?: 0L
    } catch (t: Throwable) {
        0L
    }

    override fun tap(index: Int, version: Long): Boolean = try {
        svc()?.tap(index, version) ?: false
    } catch (t: Throwable) {
        false
    }

    override fun typeInto(field: String, value: String): String? {
        return try {
            val s = svc() ?: return null
            val code = s.typeIntoField(field, value)
            if (code != "ok") null else s.readFieldText(field)
        } catch (t: Throwable) {
            null
        }
    }

    override fun fields(): String? = try {
        svc()?.formFieldsJson(30)
    } catch (t: Throwable) {
        null
    }

    override fun scroll(): Boolean = try {
        svc()?.scroll() ?: false
    } catch (t: Throwable) {
        false
    }

    override fun back(): Boolean = try {
        svc()?.back() ?: false
    } catch (t: Throwable) {
        false
    }
}
