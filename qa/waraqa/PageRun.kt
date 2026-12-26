// Run the page reader on a real page image, outside Android, against the same Kotlin files the app
// ships. This is the check that says the reader works before a phone is involved: it compiles
// WaraqaGray.kt, WaraqaBidi.kt and WaraqaEngine.kt with the desktop ONNX Runtime and prints what
// the reader got from the page.
//
// Usage: qa/waraqa/run-page.sh <page.png> [out.txt]
package com.builder.htmlapp.ocr

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

fun main(args: Array<String>) {
    require(args.isNotEmpty()) { "usage: PageRun <page.png> [out.txt]" }
    val image = ImageIO.read(File(args[0])) ?: error("cannot read ${args[0]}")
    val w = image.width
    val h = image.height
    val px = ByteArray(w * h)
    val row = IntArray(w)
    for (y in 0 until h) {
        image.getRGB(0, y, w, 1, row, 0, w)
        for (x in 0 until w) {
            val c = row[x]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            px[y * w + x] = (0.299 * r + 0.587 * g + 0.114 * b).toInt().toByte()
        }
    }
    val dir = File("app/src/main/assets/waraqa")
    val reader = File(dir, "v1-int8.onnx")
    val finder = File(dir, "lines.onnx")
    require(reader.isFile) { "missing ${reader.path} - run scripts/fetch-waraqa-model.sh" }
    val engine = WaraqaEngine(reader.readBytes(), if (finder.isFile) finder.readBytes() else null)
    val page = WaraqaGray(w, h, px)
    val t0 = System.currentTimeMillis()
    val result = engine.readPage(page)
    val wall = System.currentTimeMillis() - t0
    println("page: ${args[0]} (${w}x$h)")
    println("finder: ${if (engine.finderWhy().isEmpty()) "used" else "not used: " + engine.finderWhy()}")
    println("lines: ${result.lines}  chars: ${result.text.length}  confidence: ${Math.round(result.confidence * 1000) / 1000.0}  read: ${result.ms} ms  total: $wall ms")
    if (args.size > 1) File(args[1]).writeText(result.text)
    if (System.getenv("WARAQA_DEBUG") == "1") println("lineFailure: " + (engine.lineFailure ?: ""))
    println("---- text ----")
    println(result.text)
}
