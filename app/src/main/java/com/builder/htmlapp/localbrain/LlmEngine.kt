package com.builder.htmlapp.localbrain

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** The only seam to the native runtime. Tests use a fake; the app uses [LiteRtLmEngine]. */
interface LlmEngine {
    fun load(modelPath: String, cacheDir: String?, maxTokens: Int?)
    /** Blocking. Calls [onChunk] for each streamed piece. Returns the full reply. */
    fun generate(system: String?, prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String
    fun close()

    /**
     * What the last reply cost: five ints as nativeStats returns them, or null when this engine does
     * not count. The default is null so an engine that cannot measure says so instead of inventing a
     * number the screen would then show as if it were real.
     */
    fun lastStats(): IntArray? = null

    /**
     * Sends a prompt that is already the model's own format, with no chat template applied on top.
     * Null when this engine has no such path: LiteRT-LM builds the prompt itself, so a caller that
     * owns the whole text (the Qwen tool loop) can only run on the llama.cpp engine.
     */
    fun generateRaw(prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String? = null

    /**
     * «وقف» من صاحب الجهاز: بيقطع التوليد الجاري في المحرك ده.
     *
     * الافتراضي فاضي: محرك مابيعرفش يتقطع بيقول كده بدل ما يدّعي. اللي بيقطعه بيرمي
     * [EngineCancelled] من [generate]، فالنتيجة تبقى فشل معلن مش رد ناقص بيتقدّم كأنه كامل.
     */
    fun requestCancel() {}

    /**
     * حدود طلب جديد: أي إلغاء قديم بيتصفّر **قبل** أي تحميل أو توليد.
     *
     * التصفير مكانه هنا مش جوّه `generate`: المدير بينادي `load()` الأول، والتحميل على الجهاز
     * بياخد ثواني والزرار بيبان في الوقت ده بالظبط. تصفير جوّه `generate` كان بيمسح إلغاء جاي
     * أثناء التحميل، فالتوليد يكمل وياخد حجز، والسؤال اللي بعده يرد «busy» (٣١ ديسمبر).
     */
    fun beginRequest() {}
}

/**
 * التوليد اتقطع بأمر صاحبه. مش عطل: الرسالة اللي بتوصل للمستخدم بتقول «اتوقف»، مش «فشل».
 * `open` مقصودة: محرك llama.cpp بيرمي نوعه هو (`GgufEngine.Cancelled`) اللي بيمتد ده،
 * فالمدير بيمسك الاتنين بنفس الرسالة والعدّاد النضيف.
 */
open class EngineCancelled(message: String) : IllegalStateException(message)

/**
 * LiteRT-LM 0.18.1 (Kotlin API): Engine, Conversation, MessageCallback.
 *
 * The pinned model is Qwen3-1.7B 4-bit. Its model card says the GPU path is the fast one and the CPU
 * path decodes slowly, so load() tries the GPU backend first and falls back to the CPU when the
 * device cannot bring it up. The card also says thinking is on unless enable_thinking is false, so
 * every conversation carries that flag: without it the reply arrives on the thought channel.
 */
class LiteRtLmEngine : LlmEngine {
    @Volatile private var engine: Engine? = null

    /** Which backend actually came up, for the setup screen. */
    @Volatile var backendInUse: String = "none"
        private set

    override fun load(modelPath: String, cacheDir: String?, maxTokens: Int?) {
        var last: Throwable? = null
        for (backend in listOf(Backend.GPU(), Backend.CPU())) {
            val e = Engine(
                EngineConfig(
                    modelPath = modelPath,
                    backend = backend,
                    maxNumTokens = maxTokens,
                    cacheDir = cacheDir
                )
            )
            try {
                e.initialize()
                engine = e
                backendInUse = backend.toString()
                return
            } catch (t: Throwable) {
                last = t
                try { e.close() } catch (_: Throwable) {}
            }
        }
        backendInUse = "none"
        throw last ?: IllegalStateException("engine failed to load")
    }

    private fun conversationConfig(system: String?): ConversationConfig {
        val noThinking = mapOf<String, Any>("enable_thinking" to false)
        return if (system.isNullOrBlank()) ConversationConfig(extraContext = noThinking)
        else ConversationConfig(systemInstruction = Contents.of(system), extraContext = noThinking)
    }

    /** المحادثة اللي بتولّد دلوقتي: «وقف» بيوصلها من برّه. */
    @Volatile private var active: Conversation? = null
    @Volatile private var cancelRequested: Boolean = false

    override fun requestCancel() {
        cancelRequested = true
        try { active?.cancelProcess() } catch (_: Throwable) {}
    }

    override fun beginRequest() {
        cancelRequested = false
    }

    override fun generate(system: String?, prompt: String, timeoutMs: Long, onChunk: (String) -> Unit): String {
        val e = engine ?: throw IllegalStateException("engine not loaded")
        val conv = e.createConversation(conversationConfig(system))
        try {
            val sb = StringBuilder()
            val latch = CountDownLatch(1)
            /* الخطأ بيتكتب على خيط الـcallback وبيتقرا على خيط النداء: مرجع ذرّي، مش متغيّر عادي. */
            val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
            active = conv
            /* إلغاء جه أثناء التحميل: بيتقال هنا قبل ما أي توكن يتولد. */
            if (cancelRequested) throw EngineCancelled("generation stopped by the owner")
            conv.sendMessageAsync(Message.user(prompt), object : MessageCallback {
                override fun onMessage(message: Message) {
                    val piece = message.contents.contents
                        .filterIsInstance<Content.Text>()
                        .joinToString("") { it.text }
                    if (piece.isNotEmpty()) {
                        synchronized(sb) { sb.append(piece) }
                        onChunk(piece)
                    }
                }
                override fun onDone() { latch.countDown() }
                override fun onError(throwable: Throwable) { failure.set(throwable); latch.countDown() }
            })
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                try { conv.cancelProcess() } catch (_: Throwable) {}
                throw TimeoutException("generation timed out after $timeoutMs ms")
            }
            failure.get()?.let { throw it }
            /* الإلغاء بيرمي: النص المقطوع مايتقدّمش كرد كامل، والمدير بيحوّله لفشل معلن. */
            if (cancelRequested) throw EngineCancelled("generation stopped by the owner")
            return synchronized(sb) { sb.toString() }
        } finally {
            active = null
            try { conv.close() } catch (_: Throwable) {}
        }
    }

    override fun close() {
        val e = engine
        engine = null
        backendInUse = "none"
        try { e?.close() } catch (_: Throwable) {}
    }
}
