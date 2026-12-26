package com.builder.htmlapp.ocr

/**
 * A page as bytes, and the page arithmetic Waraqa's reader needs: contrast, ink, text bands,
 * line crops, and the scale to the model's line height.
 *
 * This file is plain Kotlin on purpose. It imports nothing from Android, so the same code that
 * runs on the phone also runs in a JVM test against a real page image. The Bitmap door is in
 * [WaraqaPage].
 *
 * Ported from waraqa (Apache-2.0, https://github.com/ieasybooks/waraqa) `src/waraqa/ocr.py`:
 * `normalize_contrast`, `text_bands`, `finder_rows`, `line_crops`, `scale_to_height`. The
 * morphological paper estimate is the one deliberate change: OpenCV closes with a kernel a third
 * of the page wide, which is not affordable in Kotlin, so the same close runs on a downscaled copy
 * and is scaled back up. The background it produces is the same smooth paper.
 */
internal class WaraqaGray(val w: Int, val h: Int, val px: ByteArray) {

    fun at(x: Int, y: Int): Int = px[y * w + x].toInt() and 0xFF

    fun copy(): WaraqaGray = WaraqaGray(w, h, px.copyOf())

    fun histogram(): IntArray {
        val hist = IntArray(256)
        for (b in px) hist[b.toInt() and 0xFF]++
        return hist
    }

    fun min(): Int {
        var m = 255
        for (b in px) {
            val v = b.toInt() and 0xFF
            if (v < m) m = v
        }
        return m
    }

    fun max(): Int {
        var m = 0
        for (b in px) {
            val v = b.toInt() and 0xFF
            if (v > m) m = v
        }
        return m
    }

    fun percentile(p: Double): Double = percentile(histogram(), p)

    companion object {
        /** Value at percentile [p] of a 256-bin histogram. */
        fun percentile(hist: IntArray, p: Double): Double {
            var total = 0L
            for (v in hist) total += v
            if (total == 0L) return 0.0
            val target = p / 100.0 * (total - 1)
            var acc = 0L
            for (v in hist.indices) {
                acc += hist[v]
                if (acc > target) return v.toDouble()
            }
            return 255.0
        }

        fun of(w: Int, h: Int, fill: Int = 255): WaraqaGray = WaraqaGray(w, h, ByteArray(w * h) { fill.toByte() })
    }
}

internal object WaraqaImage {

    /** Waraqa's knobs, kept at the values its reader ships with. */
    private const val UNEVEN = 40.0   // paper brightness range that counts as uneven lighting
    private const val INK_LEVEL = 0.5
    private const val GROW = 0.35
    private const val GAP = 0.18
    private const val FAINT = 100.0
    private const val FINDER_INK = 0.6

    // ---- contrast -------------------------------------------------------------------------

    private fun isDark(g: WaraqaGray): Boolean {
        val hist = g.histogram()
        val lo = WaraqaGray.percentile(hist, 1.0)
        val hi = WaraqaGray.percentile(hist, 99.0)
        if (hi - lo < 25) return false
        val mid = (lo + hi) / 2
        var bright = 0L
        for (v in mid.toInt() + 1..255) bright += hist[v]
        return bright.toDouble() / (g.w.toLong() * g.h) < 0.5
    }

    private fun stretch(g: WaraqaGray): WaraqaGray {
        val hist = g.histogram()
        val lo = WaraqaGray.percentile(hist, 1.0)
        val hi = WaraqaGray.percentile(hist, 99.0)
        if (hi - lo < 25) return g
        val scale = 255.0 / (hi - lo)
        val out = ByteArray(g.px.size)
        for (i in g.px.indices) {
            val v = (g.px[i].toInt() and 0xFF)
            out[i] = clip(v, lo, scale).toByte()
        }
        return WaraqaGray(g.w, g.h, out)
    }

    private fun clip(v: Int, lo: Double, scale: Double): Int {
        val f = (v - lo) * scale
        return when {
            f <= 0.0 -> 0
            f >= 255.0 -> 255
            else -> Math.round(f).toInt()
        }
    }

    private fun invert(g: WaraqaGray): WaraqaGray {
        val out = ByteArray(g.px.size)
        for (i in g.px.indices) out[i] = (255 - (g.px[i].toInt() and 0xFF)).toByte()
        return WaraqaGray(g.w, g.h, out)
    }

    /**
     * The paper with the text taken out: a wide closing (bright print closes away) and a blur.
     * Done on a copy shrunk by [factor] so a page-wide kernel costs nothing, then scaled back.
     */
    private fun paper(g: WaraqaGray): WaraqaGray {
        val k = maxOf(3, (minOf(g.w, g.h) / 3) or 1)
        val factor = maxOf(1, k / 24)
        val small = if (factor > 1) g.resized(maxOf(1, g.w / factor), maxOf(1, g.h / factor)) else g
        val win = maxOf(3, (k / factor) or 1)
        var closed = maxFilter(small, win)
        closed = minFilter(closed, win)
        closed = boxBlur(closed, win)
        return if (factor > 1) closed.resized(g.w, g.h) else closed
    }

    /** Dark text on light paper: invert dark mode, flatten uneven paper, stretch faint print. */
    fun normalizeContrast(input: WaraqaGray, gentle: Boolean): WaraqaGray {
        if (minOf(input.w, input.h) < 4) return input
        var g = input
        if (isDark(g)) g = invert(g)
        if (minOf(g.w, g.h) >= 8) {
            val p = paper(g)
            val ph = p.histogram()
            val pLo = WaraqaGray.percentile(ph, 5.0)
            val pHi = WaraqaGray.percentile(ph, 95.0)
            if (!gentle || pHi - pLo > UNEVEN) {
                val out = ByteArray(g.px.size)
                for (i in g.px.indices) {
                    val v = (g.px[i].toInt() and 0xFF).toDouble()
                    val base = maxOf((p.px[i].toInt() and 0xFF).toDouble(), 1.0)
                    val f = v / base * 255.0
                    out[i] = when {
                        f <= 0.0 -> 0
                        f >= 255.0 -> 255.toByte()
                        else -> Math.round(f).toInt().toByte()
                    }
                }
                g = WaraqaGray(g.w, g.h, out)
            }
        }
        val hist = g.histogram()
        val lo = WaraqaGray.percentile(hist, 1.0)
        val hi = WaraqaGray.percentile(hist, 99.0)
        if (!gentle || hi - lo < FAINT) g = stretch(g)
        return g
    }

    // ---- masks ----------------------------------------------------------------------------

    private fun maskLe(g: WaraqaGray, threshold: Double): BooleanArray {
        val out = BooleanArray(g.px.size)
        for (i in g.px.indices) out[i] = (g.px[i].toInt() and 0xFF) <= threshold
        return out
    }

    fun otsu(g: WaraqaGray): Double {
        val hist = g.histogram()
        val total = g.px.size.toLong()
        var sum = 0.0
        for (v in 0..255) sum += v.toDouble() * hist[v]
        var sumB = 0.0
        var wB = 0L
        var best = 0.0
        var bestVar = -1.0
        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0L) continue
            val wF = total - wB
            if (wF == 0L) break
            sumB += t.toDouble() * hist[t]
            val mB = sumB / wB
            val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF.toDouble() * (mB - mF) * (mB - mF)
            if (between > bestVar) {
                bestVar = between
                best = t.toDouble()
            }
        }
        return best
    }

    /** Parts of [mask] connected to a seed pixel; falls back to [seeds] if it would flood the page. */
    private fun joined(mask: BooleanArray, seeds: BooleanArray, w: Int, h: Int): BooleanArray {
        val cc = components(mask, w, h)
        if (cc.count <= 1) return seeds
        val keep = BooleanArray(cc.count)
        for (i in mask.indices) if (seeds[i] && mask[i]) keep[cc.labels[i]] = true
        keep[0] = false
        val out = BooleanArray(mask.size)
        var n = 0
        var seedCount = 0
        for (i in mask.indices) {
            out[i] = keep[cc.labels[i]] || seeds[i]
            if (out[i]) n++
            if (seeds[i]) seedCount++
        }
        if (n.toDouble() / mask.size > 0.3 && n > 3 * maxOf(1, seedCount)) return seeds
        return out
    }

    /** Keeps components of [rawInk] connected to [seeds] plus thin isolated strokes (not speckles). */
    private fun preserveThinStrokes(rawInk: BooleanArray, seeds: BooleanArray, w: Int, h: Int): BooleanArray {
        val cc = components(rawInk, w, h)
        if (cc.count <= 1) return seeds
        val keep = BooleanArray(cc.count)
        for (i in rawInk.indices) if (seeds[i] && rawInk[i]) keep[cc.labels[i]] = true
        for (c in 1 until cc.count) {
            if (keep[c]) continue
            if (cc.area[c] >= 4 && (cc.width[c] >= 4 || cc.height[c] >= 4)) keep[c] = true
        }
        keep[0] = false
        val out = BooleanArray(rawInk.size)
        var n = 0
        var seedCount = 0
        for (i in rawInk.indices) {
            out[i] = keep[cc.labels[i]] || seeds[i]
            if (out[i]) n++
            if (seeds[i]) seedCount++
        }
        if (n.toDouble() / rawInk.size > 0.3 && n > 3 * maxOf(1, seedCount)) {
            return if (seeds.any { it }) joined(rawInk, seeds, w, h) else out
        }
        return out
    }

    class Components(val count: Int, val labels: IntArray, val area: IntArray, val width: IntArray, val height: IntArray)

    /** 8-connected components with a union-find second pass. Label 0 is background. */
    fun components(mask: BooleanArray, w: Int, h: Int): Components {
        val labels = IntArray(w * h)
        val parent = IntArray(maxOf(2, w * h / 4 + 16))
        var next = 1
        fun find(a: Int): Int {
            var x = a
            while (parent[x] != x) {
                parent[x] = parent[parent[x]]
                x = parent[x]
            }
            return x
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[maxOf(ra, rb)] = minOf(ra, rb)
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                if (!mask[i]) continue
                var left = 0
                var up = 0
                var upLeft = 0
                var upRight = 0
                if (x > 0 && mask[i - 1]) left = labels[i - 1]
                if (y > 0) {
                    if (mask[i - w]) up = labels[i - w]
                    if (x > 0 && mask[i - w - 1]) upLeft = labels[i - w - 1]
                    if (x + 1 < w && mask[i - w + 1]) upRight = labels[i - w + 1]
                }
                val found = intArrayOf(left, up, upLeft, upRight).filter { it != 0 }
                if (found.isEmpty()) {
                    // A mask with more components than this is speckle, not print: extra specks
                    // join the first component instead of growing the label table.
                    if (next >= parent.size) {
                        labels[i] = 1
                        continue
                    }
                    parent[next] = next
                    labels[i] = next
                    next++
                } else {
                    val l = found.min()
                    labels[i] = l
                    for (o in found) if (o != l) union(l, o)
                }
            }
        }
        // resolve roots into compact labels; a root always has the smallest label of its set,
        // so it is remapped before any member that points at it.
        val remap = IntArray(next)
        var count = 1
        for (l in 1 until next) {
            val r = find(l)
            if (remap[r] == 0) {
                remap[r] = count
                count++
            }
            remap[l] = remap[r]
        }
        for (i in labels.indices) if (labels[i] != 0) labels[i] = remap[labels[i]]
        val area = IntArray(count)
        val minX = IntArray(count) { Int.MAX_VALUE }
        val maxX = IntArray(count) { -1 }
        val minY = IntArray(count) { Int.MAX_VALUE }
        val maxY = IntArray(count) { -1 }
        for (y in 0 until h) {
            for (x in 0 until w) {
                val l = labels[y * w + x]
                if (l == 0) continue
                area[l]++
                if (x < minX[l]) minX[l] = x
                if (x > maxX[l]) maxX[l] = x
                if (y < minY[l]) minY[l] = y
                if (y > maxY[l]) maxY[l] = y
            }
        }
        val width = IntArray(count)
        val height = IntArray(count)
        for (c in 1 until count) {
            width[c] = if (maxX[c] >= 0) maxX[c] - minX[c] + 1 else 0
            height[c] = if (maxY[c] >= 0) maxY[c] - minY[c] + 1 else 0
        }
        return Components(count, labels, area, width, height)
    }

    // ---- bands ----------------------------------------------------------------------------

    /** Row ranges holding text lines, with dots and harakat attached to their line. */
    fun textBands(ink: BooleanArray, w: Int, h: Int): List<IntArray> {
        val rowInk = IntArray(h)
        for (y in 0 until h) {
            var n = 0
            val base = y * w
            for (x in 0 until w) if (ink[base + x]) n++
            rowInk[y] = n
        }
        val minInk = maxOf(1, (0.003 * w).toInt())
        val runs = ArrayList<IntArray>()
        var y = 0
        while (y < h) {
            if (rowInk[y] > minInk) {
                var end = y
                while (end + 1 < h && rowInk[end + 1] > minInk) end++
                runs.add(intArrayOf(y, end + 1))
                y = end + 1
            } else y++
        }
        if (runs.isEmpty()) return emptyList()
        var tallest = 0
        for (r in runs) tallest = maxOf(tallest, r[1] - r[0])
        val joinedRuns = ArrayList<IntArray>()
        joinedRuns.add(intArrayOf(runs[0][0], runs[0][1]))
        for (i in 1 until runs.size) {
            val r = runs[i]
            val last = joinedRuns[joinedRuns.size - 1]
            if (r[0] - last[1] <= maxOf(1, (GAP * tallest).toInt())) last[1] = r[1]
            else joinedRuns.add(intArrayOf(r[0], r[1]))
        }
        tallest = 0
        for (r in joinedRuns) tallest = maxOf(tallest, r[1] - r[0])
        val bands = ArrayList<IntArray>()
        for (r in joinedRuns) if (r[1] - r[0] >= 0.4 * tallest) bands.add(intArrayOf(r[0], r[1]))
        val small = joinedRuns.filter { it[1] - it[0] < 0.4 * tallest }.sortedBy { it[0] - it[1] }
        for (r in small) {
            if (bands.isEmpty()) continue
            var near: IntArray? = null
            var nearGap = Int.MAX_VALUE
            for (b in bands) {
                val gap = maxOf(r[0] - b[1], b[0] - r[1])
                if (gap < nearGap) { nearGap = gap; near = b }
            }
            val b = near!!
            if (nearGap <= 0.55 * (b[1] - b[0])) {
                b[0] = minOf(b[0], r[0])
                b[1] = maxOf(b[1], r[1])
            } else if (r[1] - r[0] >= 0.25 * tallest) {
                bands.add(intArrayOf(r[0], r[1]))
            }
        }
        bands.sortBy { it[0] }
        val full = bands.filter { !((it[0] == 0 || it[1] == h) && it[1] - it[0] < 0.75 * tallest) }
        return if (full.isNotEmpty()) full else bands
    }

    /** Row ranges from the line finder's boxes, cut halfway between neighbours. */
    fun finderRows(boxes: List<FloatArray>, ink: BooleanArray, w: Int, h: Int): List<IntArray> {
        val rows = ArrayList<FloatArray>()
        for (b in boxes.sortedBy { it[1] - it[3] }) {
            var merged = false
            for (r in rows) {
                val overlap = minOf(r[1], b[3]) - maxOf(r[0], b[1])
                if (overlap >= 0.5 * minOf(r[1] - r[0], b[3] - b[1])) {
                    r[0] = minOf(r[0], b[1])
                    r[1] = maxOf(r[1], b[3])
                    merged = true
                    break
                }
            }
            if (!merged) rows.add(floatArrayOf(b[1], b[3]))
        }
        if (rows.isEmpty()) return emptyList()
        var tallest = 0f
        for (r in rows) tallest = maxOf(tallest, r[1] - r[0])
        val kept = rows.filter { it[1] - it[0] >= 0.4 * tallest }.sortedBy { it[0] }.toMutableList()
        if (kept.isEmpty()) return emptyList()
        val edge = kept.filter { (it[0] <= 1f || it[1] >= h - 1f) && it[1] - it[0] < 0.75 * tallest }
        if (edge.isNotEmpty() && kept.size > edge.size) kept.removeAll(edge)
        val cuts = ArrayList<Int>()
        cuts.add(0)
        for (i in 0 until kept.size - 1) cuts.add(Math.round((kept[i][1] + kept[i + 1][0]) / 2f).toInt())
        cuts.add(h)
        val out = ArrayList<IntArray>()
        for (i in kept.indices) {
            val r = kept[i]
            val margin = 0.2f * (r[1] - r[0])
            val top = maxOf(cuts[i], (r[0] - margin).toInt())
            val bottom = minOf(cuts[i + 1], Math.ceil((r[1] + margin).toDouble()).toInt())
            var first = -1
            var last = -1
            for (y in top until bottom) {
                var any = false
                val base = y * w
                for (x in 0 until w) if (ink[base + x]) { any = true; break }
                if (any) {
                    if (first < 0) first = y
                    last = y
                }
            }
            if (first >= 0) out.add(intArrayOf(first, last + 1))
        }
        return out
    }

    private fun inkIn(boxes: List<FloatArray>, ink: BooleanArray, w: Int, h: Int): Double {
        val inside = BooleanArray(w * h)
        for (b in boxes) {
            val x0 = maxOf(0, b[0].toInt())
            val x1 = minOf(w, Math.ceil(b[2].toDouble()).toInt())
            val y0 = maxOf(0, b[1].toInt())
            val y1 = minOf(h, Math.ceil(b[3].toDouble()).toInt())
            for (y in y0 until y1) for (x in x0 until x1) inside[y * w + x] = true
        }
        var total = 0L
        var hit = 0L
        for (i in ink.indices) {
            if (ink[i]) {
                total++
                if (inside[i]) hit++
            }
        }
        return if (total == 0L) 0.0 else hit.toDouble() / total
    }

    // ---- line crops -----------------------------------------------------------------------

    /**
     * Each text line cut out of the page the way training lines are framed (margins ~20% of the
     * line height). [finderBoxes] is the line finder's answer, or null when there is none.
     */
    fun lineCrops(
        gray: WaraqaGray,
        finderBoxes: List<FloatArray>?,
        onProgress: ((Int) -> Unit)? = null,
    ): List<WaraqaGray> {
        val g = normalizeContrast(gray, gentle = false)
        val read = normalizeContrast(gray, gentle = true)
        if (minOf(g.w, g.h) < 4 || g.max() - g.min() < 25) return listOf(read)
        var blurred = if (minOf(g.w, g.h) < 36) g else median3(g)
        if (blurred.max() - blurred.min() < 25) blurred = g
        val otsu = otsu(blurred)
        val bHist = blurred.histogram()
        val lo = blurred.min().toDouble()
        val hi = WaraqaGray.percentile(bHist, 99.0)
        val strict = minOf(otsu, lo + INK_LEVEL * (hi - lo))
        val loose = minOf(otsu, lo + 0.8 * (hi - lo))
        var ink = maskLe(blurred, strict)
        ink = preserveThinStrokes(maskLe(g, strict), ink, g.w, g.h)
        val soft = joined(maskLe(g, loose), ink, g.w, g.h)
        var bands = textBands(ink, g.w, g.h)
        if (finderBoxes != null) {
            val rows = finderRows(finderBoxes, ink, g.w, g.h)
            if (rows.size > bands.size && inkIn(finderBoxes, ink, g.w, g.h) >= FINDER_INK) bands = rows
        }
        if (bands.isEmpty()) return listOf(read)
        if (bands.size == 1) {
            var best = bands[0]
            for (b in bands) if (b[1] - b[0] > best[1] - best[0]) best = b
            bands = listOf(best)
        }
        val height = g.h
        val width = g.w
        val crops = ArrayList<WaraqaGray>(bands.size)
        for (i in bands.indices) {
            val band = bands[i]
            var top = band[0]
            var bottom = band[1]
            var firstCol = -1
            var lastCol = -1
            for (x in 0 until width) {
                var any = false
                for (y in top until bottom) if (ink[y * width + x]) { any = true; break }
                if (any) {
                    if (firstCol < 0) firstCol = x
                    lastCol = x
                }
            }
            if (firstCol < 0) continue
            val th0 = bottom - top
            val up = if (i > 0) (bands[i - 1][1] + top) / 2 else 0
            val down = if (i + 1 < bands.size) (bottom + bands[i + 1][0]) / 2 else height
            val grow = maxOf(1, Math.round(GROW * th0).toInt())
            var left = firstCol
            var right = lastCol + 1
            val need = maxOf(1, (0.003 * (right - left)).toInt())
            var t = top
            var b = bottom
            while (t > maxOf(up, top - grow) && softSum(soft, width, left, right, t - 1) >= need) t--
            while (b < minOf(down, bottom + grow) && softSum(soft, width, left, right, b) >= need) b++
            while (left > maxOf(0, firstCol - grow) && softAnyColumn(soft, width, t, b, left - 1)) left--
            while (right < minOf(width, lastCol + 1 + grow) && softAnyColumn(soft, width, t, b, right)) right++
            val th = b - t
            val pv = maxOf(2, Math.round(0.2 * th).toInt())
            val ph = maxOf(2, Math.round(0.4 * th).toInt())
            val y0Want = t - pv
            val y1Want = b + pv
            val x0Want = left - ph
            val x1Want = right + ph
            val y0 = maxOf(up, y0Want)
            val y1 = minOf(down, y1Want)
            val x0 = maxOf(0, x0Want)
            val x1 = minOf(width, x1Want)
            if (x1 <= x0 || y1 <= y0) continue
            val padT = if (i == 0) maxOf(0, y0 - y0Want) else 0
            val padB = if (i == bands.size - 1) maxOf(0, y1Want - y1) else 0
            val padL = maxOf(0, x0 - x0Want)
            val padR = maxOf(0, x1Want - x1)
            val cw = (x1 - x0) + padL + padR
            val ch = (y1 - y0) + padT + padB
            val out = WaraqaGray.of(cw, ch, 255)
            // paper colour of this crop, used for the padding (as OpenCV does)
            var paperValue = 255
            if (padT != 0 || padB != 0 || padL != 0 || padR != 0) {
                val hist = IntArray(256)
                for (y in y0 until y1) for (x in x0 until x1) hist[read.at(x, y)]++
                paperValue = WaraqaGray.percentile(hist, 90.0).toInt()
                java.util.Arrays.fill(out.px, paperValue.toByte())
            }
            for (y in 0 until (y1 - y0)) {
                for (x in 0 until (x1 - x0)) {
                    out.px[(y + padT) * cw + (x + padL)] = read.px[(y0 + y) * width + (x0 + x)].toByte()
                }
            }
            crops.add(out)
            onProgress?.invoke(i + 1)
        }
        return if (crops.isEmpty()) listOf(read) else crops
    }

    private fun softSum(soft: BooleanArray, w: Int, left: Int, right: Int, y: Int): Int {
        if (y < 0 || y * w >= soft.size) return 0
        var n = 0
        val base = y * w
        for (x in left until minOf(right, w)) if (soft[base + x]) n++
        return n
    }

    private fun softAnyColumn(soft: BooleanArray, w: Int, top: Int, bottom: Int, x: Int): Boolean {
        if (x < 0 || x >= w) return false
        for (y in top until bottom) if (soft[y * w + x]) return true
        return false
    }

    /** Scale a line to the model's height; ink is 1, paper is 0. */
    fun scaleToHeight(g: WaraqaGray, lineHeight: Int, maxWidth: Int): WaraqaGray {
        val newWidth = maxOf(8, minOf(maxWidth, Math.round(g.w.toDouble() * lineHeight / g.h).toInt()))
        return g.resized(newWidth, lineHeight)
    }

    /** Ink as the model's input: 1.0 - pixel/255, row-major, one line. */
    fun ink(g: WaraqaGray): FloatArray {
        val out = FloatArray(g.px.size)
        for (i in g.px.indices) out[i] = 1.0f - ((g.px[i].toInt() and 0xFF) / 255.0f)
        return out
    }

    // ---- pixel filters --------------------------------------------------------------------

    fun median3(g: WaraqaGray): WaraqaGray {
        val w = g.w
        val h = g.h
        val out = ByteArray(g.px.size)
        val buf = IntArray(9)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var n = 0
                for (dy in -1..1) {
                    val yy = minOf(h - 1, maxOf(0, y + dy))
                    for (dx in -1..1) {
                        val xx = minOf(w - 1, maxOf(0, x + dx))
                        buf[n++] = g.px[yy * w + xx].toInt() and 0xFF
                    }
                }
                java.util.Arrays.sort(buf)
                out[y * w + x] = buf[4].toByte()
            }
        }
        return WaraqaGray(w, h, out)
    }

    private fun maxFilter(g: WaraqaGray, win: Int): WaraqaGray {
        val r = win / 2
        val tmp = WaraqaGray.of(g.w, g.h)
        for (y in 0 until g.h) {
            for (x in 0 until g.w) {
                var m = 0
                for (dx in -r..r) {
                    val xx = minOf(g.w - 1, maxOf(0, x + dx))
                    val v = g.at(xx, y)
                    if (v > m) m = v
                }
                tmp.px[y * g.w + x] = m.toByte()
            }
        }
        val out = WaraqaGray.of(g.w, g.h)
        for (y in 0 until g.h) {
            for (x in 0 until g.w) {
                var m = 0
                for (dy in -r..r) {
                    val yy = minOf(g.h - 1, maxOf(0, y + dy))
                    val v = tmp.at(x, yy)
                    if (v > m) m = v
                }
                out.px[y * g.w + x] = m.toByte()
            }
        }
        return out
    }

    private fun minFilter(g: WaraqaGray, win: Int): WaraqaGray {
        val r = win / 2
        val tmp = WaraqaGray.of(g.w, g.h)
        for (y in 0 until g.h) {
            for (x in 0 until g.w) {
                var m = 255
                for (dx in -r..r) {
                    val xx = minOf(g.w - 1, maxOf(0, x + dx))
                    val v = g.at(xx, y)
                    if (v < m) m = v
                }
                tmp.px[y * g.w + x] = m.toByte()
            }
        }
        val out = WaraqaGray.of(g.w, g.h)
        for (y in 0 until g.h) {
            for (x in 0 until g.w) {
                var m = 255
                for (dy in -r..r) {
                    val yy = minOf(g.h - 1, maxOf(0, y + dy))
                    val v = tmp.at(x, yy)
                    if (v < m) m = v
                }
                out.px[y * g.w + x] = m.toByte()
            }
        }
        return out
    }

    private fun boxBlur(g: WaraqaGray, win: Int): WaraqaGray {
        val r = win / 2
        val tmp = IntArray(g.px.size)
        for (y in 0 until g.h) {
            var sum = 0
            for (dx in -r..r) sum += g.at(minOf(g.w - 1, maxOf(0, dx)), y)
            val n = 2 * r + 1
            for (x in 0 until g.w) {
                tmp[y * g.w + x] = sum / n
                val outX = maxOf(0, x - r)
                val inX = minOf(g.w - 1, x + r + 1)
                sum += g.at(inX, y) - g.at(outX, y)
            }
        }
        val out = WaraqaGray.of(g.w, g.h)
        for (x in 0 until g.w) {
            var sum = 0
            for (dy in -r..r) sum += tmp[minOf(g.h - 1, maxOf(0, dy)) * g.w + x]
            val n = 2 * r + 1
            for (y in 0 until g.h) {
                out.px[y * g.w + x] = (sum / n).toByte()
                val outY = maxOf(0, y - r)
                val inY = minOf(g.h - 1, y + r + 1)
                sum += tmp[inY * g.w + x] - tmp[outY * g.w + x]
            }
        }
        return out
    }
}

/** Bilinear resize, the one geometric operation the reader needs. */
internal fun WaraqaGray.resized(nw: Int, nh: Int): WaraqaGray {
    if (nw == w && nh == h) return this
    val out = ByteArray(nw * nh)
    val xRatio = if (nw > 1) (w - 1).toDouble() / (nw - 1) else 0.0
    val yRatio = if (nh > 1) (h - 1).toDouble() / (nh - 1) else 0.0
    for (y in 0 until nh) {
        val sy = y * yRatio
        val y0 = sy.toInt().coerceIn(0, h - 1)
        val y1 = minOf(y0 + 1, h - 1)
        val fy = sy - y0
        for (x in 0 until nw) {
            val sx = x * xRatio
            val x0 = sx.toInt().coerceIn(0, w - 1)
            val x1 = minOf(x0 + 1, w - 1)
            val fx = sx - x0
            val v00 = px[y0 * w + x0].toInt() and 0xFF
            val v01 = px[y0 * w + x1].toInt() and 0xFF
            val v10 = px[y1 * w + x0].toInt() and 0xFF
            val v11 = px[y1 * w + x1].toInt() and 0xFF
            val top = v00 + (v01 - v00) * fx
            val bottom = v10 + (v11 - v10) * fx
            val v = top + (bottom - top) * fy
            out[y * nw + x] = Math.round(v).toInt().coerceIn(0, 255).toByte()
        }
    }
    return WaraqaGray(nw, nh, out)
}
