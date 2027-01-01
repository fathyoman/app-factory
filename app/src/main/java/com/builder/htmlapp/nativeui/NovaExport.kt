package com.builder.htmlapp.nativeui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * خطاف تصدير بيانات الصفحة — البوابة اللي بتمنع شيل الصفحة قبل ما البيانات تطلع منها.
 *
 * ليه ده موجود: بيانات فا القديمة (ملاحظات، مهام، كروت، مشاريع...) عايشة في `localStorage`
 * جوه الـWebView. لحظة شيل الصفحة بتموت معاها. السكربت ده بيقرا كل المفاتيح ويرجّعها JSON،
 * **قراءة بس**: مفيش `setItem` ولا `removeItem` ولا `clear` — الصفحة زي ما هي بعد التصدير.
 *
 * التنفيذ الحقيقي: `evaluateJavascript(NovaExport.script())` على الـWebView، والناتج بيتحفظ ملف.
 */
object NovaExport {

    /**
     * السكربت: بيلف على كل مفاتيح localStorage ويرجّع
     * `{"ts":<ms>,"keys":{"<key>":"<raw value>"}}`. القيم خام زي ما هي — مفيش تفسير ولا تصليح،
     * عشان التصدير مايغلطش في حاجة الصفحة كانت شايفاها صح.
     */
    fun script(): String = "(function(){" +
        "try{" +
        "var out={ts:Date.now(),keys:{}};" +
        "for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);out.keys[k]=localStorage.getItem(k);}" +
        "return JSON.stringify(out);" +
        "}catch(e){return JSON.stringify({ts:Date.now(),error:String((e&&e.message)||e)});}" +
        "})()"

    /**
     * `evaluateJavascript` بترجّع الناتج كـJSON string (يعني السلسلة ملفوفة في علامات تنصيص
     * ومهرّبة). الدالة دي بترجّع النص الحقيقي، وبترجّع null لو الشكل مش مفهوم.
     */
    fun unquote(raw: String?): String? {
        if (raw == null) return null
        val s = raw.trim()
        if (s.isEmpty()) return null
        /* بيبدأ بعلامة تنصيص وماقفلش: الشكل مش مفهوم، وماينفعش نبني عليه. */
        if (s.first() == '"' && s.last() != '"') return null
        if (s.length < 2 || s.first() != '"' || s.last() != '"') return s.ifEmpty { null }
        val body = s.substring(1, s.length - 1)
        val out = StringBuilder(body.length)
        var i = 0
        while (i < body.length) {
            val c = body[i]
            if (c != '\\') { out.append(c); i++; continue }
            i++
            if (i >= body.length) return null
            when (body[i]) {
                'n' -> out.append('\n')
                't' -> out.append('\t')
                'r' -> out.append('\r')
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                '"' -> out.append('"')
                '\\' -> out.append('\\')
                '/' -> out.append('/')
                'u' -> {
                    if (i + 4 >= body.length) return null
                    val hex = body.substring(i + 1, i + 5).toIntOrNull(16) ?: return null
                    out.append(hex.toChar())
                    i += 4
                }
                else -> out.append(body[i])
            }
            i++
        }
        return out.toString()
    }

    /** المفاتيح اللي الأدوات بتملكها واللي ناقصة من نص التصدير. فاضية = التصدير فيه كل حاجة. */
    fun missingDataKeys(json: String): List<String> =
        NovaStoreSchema.pageDataKeys.filter { !json.contains("\"" + it + "\":") }

    /** اسم الملف: nova-export-2027-01-01-1215.json */
    fun fileName(ts: Long): String =
        "nova-export-" + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date(ts)) + ".json"

    /** التصدير ميعتبرش ناجح غير لما المفاتيح تكون موجودة فعلًا في الناتج. */
    fun isComplete(json: String?): Boolean {
        val s = unquote(json) ?: return false
        if (s.contains("\"error\":")) return false
        return missingDataKeys(s).isEmpty()
    }
}
