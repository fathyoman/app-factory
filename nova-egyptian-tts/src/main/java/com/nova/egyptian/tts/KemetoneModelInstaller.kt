package com.nova.egyptian.tts

import java.io.File

/** Downloads the pinned public KemeTone int8 checkpoint; after this succeeds synthesis is offline. */
object KemetoneModelInstaller {
    private const val BASE = "https://huggingface.co/ramy-ai-voice-7k3q/kemetone-onnx/resolve/main/"
    private val ITEMS = arrayOf(
        KemetoneDownload.Item("encoder_qdq.onnx", 61873845L, "8bd6ae468641b974210e969914b8c029f1c96cfe2b2e33ef0540d516c6faf0e7"),
        KemetoneDownload.Item("dec_head_q.onnx", 33774356L, "459d8addb0ca71c12a2265904b303a12c9f41dd2f66cc50e5935822d8ae5934a"),
        KemetoneDownload.Item("dec_gen_q.onnx", 29169973L, "fd0cada3716a34db9d976fc02bb4d1dd752d392a35d2dc6a346cc16d991a54a2"),
        KemetoneDownload.Item("voice.npy", 522368L, "36e3c1e7a44ae301115b57d4871bac9e61cf9fb15cc79aab87d631b9805f98c4")
    )

    @JvmStatic fun isInstalled(directory: File): Boolean =
        KemetoneDownload(directory, BASE, ITEMS, null).ready()

    @JvmStatic @Throws(Exception::class)
    fun install(directory: File, progress: KemetoneDownload.Progress? = null) {
        val downloader = KemetoneDownload(directory, BASE, ITEMS, progress)
        if (!downloader.ready()) downloader.fetch()
        check(downloader.ready()) { "KemeTone model verification did not complete" }
    }

    @JvmStatic fun requiredBytes(): Long = ITEMS.sumOf { it.size }
}
