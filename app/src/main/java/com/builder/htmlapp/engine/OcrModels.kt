package com.builder.htmlapp.engine

import java.io.File
import java.security.MessageDigest

/**
 * نماذج القراءة (OCR): مثبتة على tessdata_fast ومش جوّه الـAPK.
 *
 * السبب إنها مش في الـAPK: ٥.٤ ميجا بايت بايناري في المستودع (والمستودع بياخد نص، يعني ~٧ ميجا
 * base64)، والقراءة نفسها مابتحتاجش نت بعد التنزيل. ده نفس اللي بيتعمل مع كل موديل تاني في نوفا:
 * بينزل مرة واحدة بعد ما فا يطلب، ومابيتحمّلش غير لما الحجم والبصمة يطابقوا المثبتين.
 *
 * واللي كان غلط قبل كده: [com.builder.htmlapp.engine.OcrEngine] بيرجع null من غير النماذج، واللوحة
 * كانت بتقول «الموديلات على الجهاز» — وده كان كلام مش مقيس. [describe] هي اللي بتقول الحقيقة.
 */
object OcrModels {

    /** نسخة tessdata_fast المثبتة. نفس النسخة اللي في docs/engineers/scout.md. */
    const val COMMIT = "87416418657359cb625c412a48b6e1d6d41c29bd"

    /** المضيف الوحيد المسموح للتنزيل. */
    const val HOST = "raw.githubusercontent.com"

    data class Pin(val lang: String, val size: Long, val sha256: String) {
        val url: String get() = url(lang)
    }

    /** مثبتين: الحجم والبصمة اتأكدوا من الملفين الحقيقيين على نفس الـcommit. */
    val PINS: List<Pin> = listOf(
        Pin("ara", 1_432_056L, "e3206d3dc87fd50c24a0fb9f01838615911d25168f4e64415244b67d2bb3e729"),
        Pin("eng", 4_113_088L, "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2")
    )

    fun url(lang: String): String = "https://" + HOST + "/tesseract-ocr/tessdata_fast/" + COMMIT + "/" + lang + ".traineddata"

    /** نفس المكان اللي [OcrEngine] بيدوّر فيه. */
    fun file(dataDir: File, lang: String): File = File(dataDir, "tessdata/" + lang + ".traineddata")

    data class LangState(val lang: String, val present: Boolean, val bytes: Long, val verified: Boolean)

    /** حالة لغة واحدة: موجود؟ وحجمه وبصمته زي المثبتين؟ */
    fun state(dataDir: File, pin: Pin): LangState {
        val f = file(dataDir, pin.lang)
        if (!f.isFile) return LangState(pin.lang, false, 0L, false)
        val size = f.length()
        if (size != pin.size) return LangState(pin.lang, true, size, false)
        return LangState(pin.lang, true, size, sha256(f).equals(pin.sha256, ignoreCase = true))
    }

    fun states(dataDir: File): List<LangState> = PINS.map { state(dataDir, it) }

    /** اللي محتاج تنزيل فعلًا: مش موجود، أو موجود وغلط. */
    fun missing(dataDir: File): List<Pin> = PINS.filter { !state(dataDir, it).verified }

    /** كل النماذج موجودة ومتحقق منها — وده الشرط الوحيد اللي يخلي [OcrEngine] ينفع. */
    fun isReady(dataDir: File): Boolean = missing(dataDir).isEmpty()

    /** جملة واحدة للوحة: مثبتة ولا ناقصة، وبالاسم. مفيش «على الجهاز» من غير دليل. */
    fun describe(dataDir: File): String {
        val s = states(dataDir)
        if (s.all { it.verified }) return "Tesseract ara+eng مثبتين ومتحققين (" + s.joinToString(", ") { it.lang + " " + it.bytes } + " بايت) — القراءة نفسها لسه مش مقاسة"
        val bad = s.filter { !it.verified }.map { st ->
            when {
                !st.present -> st.lang + " مش موجود"
                st.bytes == 0L -> st.lang + " فاضي"
                else -> st.lang + " تالف أو ناقص (" + st.bytes + " بايت)"
            }
        }
        return "مش جاهز: " + bad.joinToString(" · ") + " — مفيش قراءة من غير النماذج دي"
    }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        val out = StringBuilder()
        for (b in md.digest()) out.append(String.format("%02x", b))
        return out.toString()
    }
}
