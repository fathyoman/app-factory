package com.builder.htmlapp.engine.keys

/**
 * مفتاح المزوّد للتطبيق الأصلي: بيتجاب من نفس المكان اللي الصفحة بتستخدمه، من غير ما يتطلب من فا
 * يدخّله تاني.
 *
 * اللي بيحصل على الموبايل: الصفحة بتحفظ مفتاح Gemini في `localStorage` بتاعها، وبتبعته للطبقة
 * الأصلية عن طريق `Android.agentConfig(...)` اللي بيكتبه في prefs «nova» باسم `geminiKey`. يعني
 * المفتاح موجود أصلًا في المكان اللي [KeyMigration] بيقرا منه — المشكلة كانت إن حد لازم ينادي
 * الترحيل. الدالة دي هي النداء ده: لو السجل المشفّر فاضي وفيه مفتاح قديم، بيتحوّل مرة واحدة.
 *
 * قاعدتان:
 *  - الأصل القديم **مابيتمسحش** (قاعدة فا: مفيش حاجة بتتمسح غير لما يطلبها). الترحيل بيضيف بس.
 *  - لو السجل فيه مفتاح شغال، مفيش لمس: الترحيل بيحصل مرة واحدة، مش كل دور.
 */
object CloudKeys {

    /** بيرجّع ids المفاتيح اللي اتحوّلت (فاضية = مفيش حاجة اتحوّلت). */
    fun ensure(
        vault: KeyVault,
        prefs: RawPrefs,
        geminiBase: String,
        geminiModel: String
    ): List<String> {
        val usable = try {
            vault.load().any { it.secret.isNotBlank() }
        } catch (t: Throwable) {
            false
        }
        if (usable) return emptyList()
        return try {
            KeyMigration.migrate(prefs, vault, geminiBase, geminiModel)
        } catch (t: Throwable) {
            emptyList()
        }
    }

    /** فيه مفتاح شغال بعد الترحيل؟ الشات بيسأل ده قبل ما يعد بالمسار السحابي. */
    fun ready(vault: KeyVault): Boolean = try {
        vault.load().any { it.secret.isNotBlank() }
    } catch (t: Throwable) {
        false
    }
}
