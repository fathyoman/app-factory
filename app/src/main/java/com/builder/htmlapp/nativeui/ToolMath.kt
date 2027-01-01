package com.builder.htmlapp.nativeui

/**
 * أدوات الحساب: حساب تعبير، إحصاء، وتقدير مونت كارلو.
 *
 * من غير أندرويد ومن غير `eval`: التعبير بيتفكك ويتحسب بمُحلّل بسيط. السبب إن `eval` على نص
 * جاي من موديل هو باب تنفيذ كود، ومفيش حاجة هنا محتاجة الباب ده.
 */
object ToolMath {

    data class Out(val ok: Boolean, val text: String)

    /** الجمع والطرح والضرب والقسمة والباقي والأس، وأقواس، وأرقام بكسور. */
    fun calc(expr: String): Out {
        val src = expr.trim()
        if (src.isEmpty()) return Out(false, "مفيش تعبير أحسبه.")
        return try {
            val p = Parser(src)
            val v = p.expression()
            p.skipSpace()
            if (!p.done()) return Out(false, "في حاجة زيادة في التعبير: " + p.rest())
            Out(true, fmt(v))
        } catch (t: Throwable) {
            Out(false, "التعبير مش مفهوم: " + (t.message ?: t.javaClass.simpleName))
        }
    }

    /** إحصاء لأرقام مفصولة بفاصلة أو مسافة. */
    fun stats(raw: String): Out {
        val xs = numbers(raw)
        if (xs.isEmpty()) return Out(false, "مفيش أرقام.")
        val n = xs.size
        val mean = xs.sum() / n
        val sorted = xs.sorted()
        val median = if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0
        val sd = Math.sqrt(xs.sumOf { (it - mean) * (it - mean) } / n)
        val sb = StringBuilder()
        sb.append("العدد: ").append(n)
        sb.append("\nالمتوسط: ").append(fmt(mean))
        sb.append("\nالوسيط: ").append(fmt(median))
        sb.append("\nأقل: ").append(fmt(sorted.first()))
        sb.append("\nأكبر: ").append(fmt(sorted.last()))
        sb.append("\nالانحراف المعياري: ").append(fmt(sd))
        return Out(true, sb.toString())
    }

    /**
     * تقدير مونت كارلو من تلات نقاط (أقل، الأرجح، أكبر): توزيع مثلثي.
     * المتوسط = (أقل + ٤×الأرجح + أكبر) ÷ ٦، والانحراف = (أكبر − أقل) ÷ ٦.
     */
    fun monteCarlo(min: Double, likely: Double, max: Double, samples: Int = 20000): Out {
        if (!(min <= likely && likely <= max)) return Out(false, "لازم: أقل ≤ الأرجح ≤ أكبر.")
        val mean = (min + 4 * likely + max) / 6.0
        val sd = (max - min) / 6.0
        val rnd = java.util.Random(7L)
        val n = samples.coerceIn(1000, 200000)
        val xs = DoubleArray(n)
        for (i in 0 until n) xs[i] = triangular(rnd, min, likely, max)
        xs.sort()
        fun p(q: Double) = xs[((n - 1) * q).toInt().coerceIn(0, n - 1)]
        val sb = StringBuilder()
        sb.append("المتوسط المتوقع: ").append(fmt(mean))
        sb.append("\nالانحراف: ").append(fmt(sd))
        sb.append("\n١٠٪ تبقى أقل من: ").append(fmt(p(0.10)))
        sb.append("\n٥٠٪ (الأرجح): ").append(fmt(p(0.50)))
        sb.append("\n٩٠٪ تبقى أقل من: ").append(fmt(p(0.90)))
        return Out(true, sb.toString())
    }

    private fun triangular(r: java.util.Random, a: Double, c: Double, b: Double): Double {
        val u = r.nextDouble()
        val f = (c - a) / (b - a)
        return if (u < f) {
            a + Math.sqrt(u * (b - a) * (c - a))
        } else {
            b - Math.sqrt((1 - u) * (b - a) * (b - c))
        }
    }

    fun numbers(raw: String): List<Double> {
        val cleaned = raw.replace('\u060C', ',').replace('،', ',')
        return Regex("-?\\d+(?:\\.\\d+)?").findAll(cleaned).mapNotNull { it.value.toDoubleOrNull() }.toList()
    }

    fun fmt(v: Double): String {
        if (v.isNaN() || v.isInfinite()) return "مش رقم"
        val r = Math.round(v * 10000.0) / 10000.0
        return if (r == Math.floor(r) && Math.abs(r) < 1e15) {
            r.toLong().toString()
        } else {
            r.toString()
        }
    }

    /** محلّل تعبير بسيط: تعبير = حد ((+|-) حد)* … إلخ. */
    private class Parser(private val s: String) {
        private var i = 0

        fun done(): Boolean = i >= s.length
        fun rest(): String = s.substring(i.coerceAtMost(s.length))
        fun skipSpace() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun expression(): Double {
            var v = term()
            while (true) {
                skipSpace()
                if (done()) return v
                when (s[i]) {
                    '+' -> { i++; v += term() }
                    '-' -> { i++; v -= term() }
                    else -> return v
                }
            }
        }

        private fun term(): Double {
            var v = power()
            while (true) {
                skipSpace()
                if (done()) return v
                when (s[i]) {
                    '*' -> { i++; v *= power() }
                    '/' -> { i++; v /= power() }
                    '%' -> { i++; v %= power() }
                    else -> return v
                }
            }
        }

        private fun power(): Double {
            val base = unary()
            skipSpace()
            if (!done() && s[i] == '^') {
                i++
                return Math.pow(base, power())
            }
            return base
        }

        private fun unary(): Double {
            skipSpace()
            if (!done() && s[i] == '-') { i++; return -unary() }
            if (!done() && s[i] == '+') { i++; return unary() }
            return atom()
        }

        private fun atom(): Double {
            skipSpace()
            if (done()) throw IllegalArgumentException("التعبير خلص بدري")
            if (s[i] == '(') {
                i++
                val v = expression()
                skipSpace()
                if (done() || s[i] != ')') throw IllegalArgumentException("قوس مش مقفول")
                i++
                return v
            }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (start == i) throw IllegalArgumentException("حرف مش متوقع: " + s[i])
            return s.substring(start, i).toDoubleOrNull()
                ?: throw IllegalArgumentException("رقم مش مفهوم: " + s.substring(start, i))
        }
    }
}
