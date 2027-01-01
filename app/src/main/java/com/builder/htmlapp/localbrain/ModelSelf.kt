package com.builder.htmlapp.localbrain

import android.content.Context
import java.io.InputStream
import java.util.Locale

/**
 * «نوفا تدير موديلاتها»: أربع جمل في الشات (كتابة أو صوت) بتخلي التطبيق يقرر الموديل بنفسه.
 *
 * ليه الهوك في [com.builder.htmlapp.ArabicRouter] قبل الموزّع العادي: «نزّلي موديل» كان بيتقري
 * «تنزيل تطبيق» ويروح لبلاي ستور، و«ظبط الموديل» مكانش بيعمل حاجة. القاعدة الحاكمة هنا إن أي جملة
 * من غير كلمة «موديل» بترجع `null` وبتكمل طريقها الطبيعي — «نزّل واتساب» و«ظبط المنبه» زي ما هما.
 *
 * الحساب كله من الملف نفسه، مش من رقم مكتوب بإيد: الموديل المنزّل بيتقرا راسه من القرص، واللي مش
 * منزّل بيتقرا راسه من أول ٥١٢ كيلو على Hugging Face بـRange، والقراية بتقف أول ما الحقول توصل.
 * الحساب ده هو [BrainPins.needBytes] و[GgufRam] نفسهم اللي المحرك بيستخدمهم، فمفيش رقمين ل نفس الموديل.
 */
object ModelSelf {

    /** أسماء الأوامر. */
    const val CMD_TUNE = "tune"
    const val CMD_BEST = "best"
    const val CMD_DOWNLOAD = "download"
    const val CMD_STATUS = "status"

    /** «قيس الموديل»: قياس واحد بالأرقام على الجهاز ده، بدل ما نستنى رد. */
    const val CMD_BENCH = "bench"

    /** أكتر حاجة بنقراها من راس الموديل اللي على النت. الجدول اللي بعدها مش محتاجينه. */
    const val HEADER_BYTES = 512L * 1024L

    /** رام نوفا نفسها لما المقاس يفشل. الرقم ده اتحط احتياطي، مش قياس. */
    const val NOVA_RAM_FALLBACK = 250L * 1024L * 1024L

    /** مدة صلاحية الراس المقروء: الملف على Hugging Face مثبّت بـrevision، فمش بيتغير. */
    const val HEADER_TTL_MS = 6L * 60 * 60 * 1000

    /** قراية فشلت: مابنعيدهاش مع كل أمر، بس بعد شوية. */
    const val HEADER_MISS_TTL_MS = 10L * 60 * 1000

    /**
     * ميزانية الأمر الواحد للنت. بعدها أي تير لسه مجاوبش يبقى «مش معروف» والأمر بيكمّل،
     * عشان الشات ما يقفش دقيقة ونص ورا تلات قرايات راس.
     */
    const val BUDGET_MS = 6000L

    /** أقصى انتظار لقراية راس واحد، جزء من الميزانية مش فوقها. */
    const val WAIT_MS = 2500L

    const val V_FITS = "fits"
    const val V_SHORT = "short"
    const val V_NEVER = "never"

    /** أرقام التليفون اللي القرار بيتاخد عليها. */
    data class Phone(
        val freeRam: Long,
        val totalRam: Long,
        val freeDisk: Long,
        val cores: Int,
        val is64: Boolean,
        val sdk: Int,
        /** رام نوفا نفسها. بتتحسب في «حالة الموديل» بس، عشان مش كل أمر يقرا الذاكرة. */
        val novaRam: Long = 0L
    )

    /** موديل واحد بحاجته الحقيقية وحالته على الجهاز. */
    data class Candidate(
        val pin: GgufPin,
        val needRam: Long,
        val installed: Boolean,
        /** false = الرقم من جدول مكتوب بإيد، مش مقروء من راس الملف. */
        val measured: Boolean = true
    )

    /** القرار: مين يتشغّل، ولازم يتفضّى رام ولا مفيش أمل خالص. */
    data class Plan(
        val verdict: String,
        val pin: GgufPin,
        val needRam: Long,
        val installed: Boolean,
        val smallest: GgufPin,
        val smallestNeed: Long,
        /** هل رقم الموديل المختار مقروء من ملفه؟ لو لأ، الرد بيقول إنه تقديري. */
        val measured: Boolean = true
    )

    // ---------------------------------------------------------------- الكلام

    /**
     * توحيد الحروف اللي بتتكتب بأكتر من شكل: التشكيل والتطويل وألف بأشكالها وى/ي وة/ه.
     * من غير كده «ظبّطي» و«ظبطي» كانوا جملتين مختلفتين.
     */
    fun norm(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                in '\u064B'..'\u0652', '\u0640', '\u0670' -> { }
                'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
                'ى' -> sb.append('ي')
                'ة' -> sb.append('ه')
                'ؤ' -> sb.append('و')
                'ئ' -> sb.append('ي')
                else -> sb.append(ch)
            }
        }
        return sb.toString().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
    }

    /** كلمة الموديل بأشكالها. غير كده الأمر مش بتاعنا. */
    fun modelWord(n: String): Boolean =
        n.contains("موديل") || n.contains("مودل") || n.contains("model")

    /**
     * الأمر اللي في الجملة، أو null.
     *
     * الترتيب مقصود: «حالة الموديل» و«الموديل جاهز؟» قبل «نزّلي»، عشان «نزّلي أحسن موديل» تروح
     * للتنزيل و«الموديل جاهز؟» تروح للحالة. و«ظبط» مش شرط تكون لوحدها.
     */
    fun command(text: String): String? {
        val n = norm(text)
        if (!modelWord(n)) return null
        /* القياس قبل «الحالة»: «قيس الموديل» جملة مختلفة عن «حالة الموديل»، والترتيب بيمنع إن
           الاتنين يتقروا واحد. */
        if (n.contains("قيس") || n.contains("قياس") || n.contains("اختبر")) return CMD_BENCH
        if (n.contains("حاله") || n.contains("جاهز") || n.contains("شغال") || n.contains("status")) return CMD_STATUS
        if (n.contains("نزل") || n.contains("تنزيل") || n.contains("حمل") || n.contains("تحميل")) return CMD_DOWNLOAD
        if (n.contains("ظبط") || n.contains("ضبط")) return CMD_TUNE
        if (n.contains("احسن") || n.contains("افضل")) return CMD_BEST
        return null
    }

    // ---------------------------------------------------------------- القرار

    /**
     * الأقوى اللي رامه الفاضية تكفي. لو مفيش، أصغر واحد ممكن يشتغل لو فضّى رام. لو حتى أصغر واحد
     * أكبر من رام التليفون كله، مفيش موديل ينفع — والرد بيسمّي الأصغر برقمه بدل ما يوعد بحاجة مستحيلة.
     */
    fun decide(cands: List<Candidate>, freeRam: Long, totalRam: Long): Plan {
        require(cands.isNotEmpty()) { "no candidates" }
        val smallest = cands.minByOrNull { it.needRam } ?: cands.first()
        val fits = cands.firstOrNull { freeRam >= it.needRam }
        if (fits != null) {
            return Plan(V_FITS, fits.pin, fits.needRam, fits.installed, smallest.pin, smallest.needRam, fits.measured)
        }
        val verdict = if (smallest.needRam < totalRam) V_SHORT else V_NEVER
        return Plan(verdict, smallest.pin, smallest.needRam, smallest.installed, smallest.pin, smallest.needRam, smallest.measured)
    }

    /** الجملة اللي المستخدم بيقراها. الأرقام من [BrainPins.sizeLabel] زي باقي الشاشات. */
    fun sentence(plan: Plan, freeRam: Long, totalRam: Long): String {
        /* الرقم اللي مقدرناش نقراه من الملف بيتقال عليه تقديري، بدل ما يتقدّم كقياس. */
        val guess = if (plan.measured) "" else " (الرقم تقديري — مقدرتش أقرا راس الملف)"
        return sentenceBody(plan, freeRam, totalRam) + guess
    }

    private fun sentenceBody(plan: Plan, freeRam: Long, totalRam: Long): String {
        val p = plan.pin
        val size = BrainPins.sizeLabel(p.bytes)
        val need = BrainPins.sizeLabel(plan.needRam)
        val free = BrainPins.sizeLabel(freeRam)
        return when (plan.verdict) {
            V_FITS -> buildString {
                append("أحسن موديل لتليفونك: ${p.model} (${p.label}) — حجمه $size، ومحتاج $need رام فاضية. ")
                append("فاضل عندك $free رام — يعني يشتغل مرتاح. ")
                append(
                    if (plan.installed) "وهو منزّل عندك."
                    else "لسه مش منزّل — قول «ظبطي الموديل» وأنا أنزّله."
                )
            }
            V_SHORT -> "أحسن حاجة على تليفونك: ${p.model} (${p.label}) — محتاج $need رام فاضية، " +
                "وفاضل عندك $free بس. اقفل شوية تطبيقات وقول «ظبطي الموديل» تاني."
            else -> "مفيش موديل ينفع على التليفون ده: أصغر واحد (${p.model}) محتاج $need، " +
                "والتليفون كله ${BrainPins.sizeLabel(totalRam)}."
        }
    }

    /**
     * سطر الحالة: الشغال والمنزّل والفاضي، من غير نت — كل الأرقام من الجهاز.
     */
    fun statusLine(
        plan: Plan,
        running: GgufPin?,
        installed: List<GgufPin>,
        freeRam: Long,
        device: String = ""
    ): String {
        val run = running?.let { "${it.model} (${it.label})" } ?: "مفيش — لسه محتاج تحميل"
        val here = if (installed.isEmpty()) "مفيش حاجة منزّلة"
        else installed.joinToString("، ") { "${it.model} (${BrainPins.sizeLabel(it.bytes)})" }
        val ram = "${BrainPins.sizeLabel(freeRam)} رام فاضية"
        return "الشغال: $run. المنزّل: $here. الفاضي: $ram." + if (device.isBlank()) "" else " " + device
    }

    /** سطر التليفون: الأنوية والمعمار وإصدار أندرويد ورام نوفا نفسها. */
    fun deviceLine(ph: Phone): String {
        val nova = if (ph.novaRam > 0L) "، ونوفا نفسها بتاخد ${BrainPins.sizeLabel(ph.novaRam)}" else ""
        return "التليفون: ${ph.cores} أنوية، ${if (ph.is64) "٦٤-بت" else "٣٢-بت"}، أندرويد API ${ph.sdk}$nova."
    }

    // ---------------------------------------------------------------- راس الملف

    /** قراية محدودة: بترجع -1 بعد [limit] بايت، فقراية راس مقصوص بتفشل بدل ما تعلّق. */
    class Bounded(private val ins: InputStream, val limit: Long) : InputStream() {
        var read: Long = 0L
            private set

        override fun read(): Int {
            if (read >= limit) return -1
            val b = ins.read()
            if (b >= 0) read++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (read >= limit) return -1
            val n = ins.read(b, off, minOf(len.toLong(), limit - read).toInt())
            if (n > 0) read += n
            return n
        }

        override fun close() = ins.close()
    }

    private class Cached(val meta: GgufRam.Meta?, val at: Long)

    /**
     * الرؤوس المقروءة، مفتاحها مسار الملف على Hugging Face. من غير الكاش كان كل أمر موديل
     * بيعيد تلات قرايات شبكة، والشات واقف يستنى.
     */
    private val headerCache = java.util.concurrent.ConcurrentHashMap<String, Cached>()

    fun clearHeaderCache() = headerCache.clear()

    fun headerCached(url: String, nowMs: Long): GgufRam.Meta? {
        val c = headerCache[url] ?: return null
        val ttl = if (c.meta != null) HEADER_TTL_MS else HEADER_MISS_TTL_MS
        if (nowMs - c.at > ttl) { headerCache.remove(url); return null }
        return c.meta
    }

    fun headerCachedMiss(url: String, nowMs: Long): Boolean {
        val c = headerCache[url] ?: return false
        val ttl = if (c.meta != null) HEADER_TTL_MS else HEADER_MISS_TTL_MS
        if (nowMs - c.at > ttl) { headerCache.remove(url); return false }
        return c.meta == null
    }

    fun headerRemember(url: String, meta: GgufRam.Meta?, nowMs: Long) {
        headerCache[url] = Cached(meta, nowMs)
    }

    private val net: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
            Thread(r, "nova-model-header").apply { isDaemon = true }
        }

    /**
     * راس من الشبكة بحد زمني. القراية بتحصل على ثريد لوحده، فلو النت بطيء الأمر بيرجع
     * «مش معروف» بدل ما يعلّق الشات.
     */
    fun headerWithin(
        url: String,
        totalBytes: Long,
        waitMs: Long,
        /* للتست: مصدر بايتات بدل الشبكة، عشان الميزانية تتجرّب من غير نت. */
        open: ((Long) -> InputStream)? = null
    ): GgufRam.Meta? {
        if (waitMs <= 0L) return null
        val fut = net.submit(java.util.concurrent.Callable {
            val source = open ?: { from: Long -> com.builder.htmlapp.engine.HttpModelOpener.openAt(url, from) }
            headerMeta(source, totalBytes)
        })
        return try {
            fut.get(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            fut.cancel(true)
            null
        }
    }

    /**
     * راس تير مش منزّل: من الكاش لو موجود، وإلا قراية واحدة في حدود الميزانية.
     * null = «مش معروف» (والفشل بيتحفظ في الكاش عشان ما نعيدش المحاولة مع كل أمر).
     */
    fun remoteMeta(pin: GgufPin, deadlineMs: Long): GgufRam.Meta? {
        val url = pin.url()
        val now = System.currentTimeMillis()
        headerCached(url, now)?.let { return it }
        if (headerCachedMiss(url, now)) return null
        val wait = minOf(deadlineMs - now, WAIT_MS)
        if (wait <= 0L) return null
        val meta = headerWithin(url, pin.bytes, wait)
        headerRemember(url, meta, System.currentTimeMillis())
        return meta
    }

    /**
     * راس موديل من الشبكة: بيفتح Range من أول الملف، بيقرا لغاية ما الحقول توصل أو الـ٥١٢ كيلو
     * تخلص، وبعدها بيقفل. [open] هو اللي بيعمل الاتصال (وفي التست بيبقى مصدر بايتات في الذاكرة).
     */
    fun headerMeta(open: (Long) -> InputStream, totalBytes: Long, limit: Long = HEADER_BYTES): GgufRam.Meta? {
        val raw = try { open(0L) } catch (_: Throwable) { return null }
        val bounded = Bounded(raw, limit)
        return try {
            GgufMeta.readStream(bounded, totalBytes)
        } catch (_: Throwable) {
            null
        } finally {
            try { bounded.close() } catch (_: Throwable) { }
        }
    }

    /** حاجة التير: من الملف المنزّل لو موجود، ومن راس النت لو لأ، وإلا رقم الجدول. */
    fun needFor(pin: GgufPin, file: java.io.File?, remote: () -> GgufRam.Meta?): Long {
        if (file != null && file.isFile) return BrainPins.needBytes(pin, file)
        val meta = try { remote() } catch (_: Throwable) { null } ?: return pin.needFreeRamBytes
        return needFromMeta(pin, meta)
    }

    /** نفس حساب [BrainPins.needBytes] بالظبط، بس على [GgufRam.Meta] مش على ملف. */
    fun needFromMeta(pin: GgufPin, meta: GgufRam.Meta): Long {
        val est = GgufRam.estimate(meta) ?: return pin.needFreeRamBytes
        val want = BrainPins.engineContext(pin)
        val ctx = if (meta.contextTrain > 0 && meta.contextTrain < want) meta.contextTrain else want
        val kv = GgufRam.kvBytes(meta, ctx)
        return if (kv <= 0L) est.totalBytes else est.weightsBytes + kv + GgufRam.COMPUTE_BUFFER
    }

    // ---------------------------------------------------------------- التليفون

    /** قراية التليفون: رام كلية وفاضية، مساحة، أنوية، ٦٤-بت، إصدار أندرويد، ورام نوفا نفسها. */
    fun phone(ctx: Context, withNovaRam: Boolean = false): Phone {
        val free = AndroidProbes.availRamBytes(ctx)
        val total = AndroidProbes.totalRamBytes(ctx)
        val nova = if (!withNovaRam) 0L
        else try { AndroidMemoryProbe().snapshot().pssKb * 1024L } catch (_: Throwable) { 0L }
        val disk = AndroidProbes.freeBytes(java.io.File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, StoragePlan.MODELS))
        return Phone(
            freeRam = free,
            totalRam = total,
            freeDisk = disk,
            cores = Runtime.getRuntime().availableProcessors(),
            is64 = android.os.Build.SUPPORTED_64_BIT_ABIS.isNotEmpty(),
            sdk = android.os.Build.VERSION.SDK_INT,
            novaRam = if (!withNovaRam) 0L else if (nova > 0L) nova else NOVA_RAM_FALLBACK
        )
    }

    // ---------------------------------------------------------------- التنفيذ

    /**
     * الهوك اللي [com.builder.htmlapp.ArabicRouter] بينادي عليه. بيرجع نص الرد، أو null لما الجملة
     * مش بتاعتنا (فبتكمل للموزّع العادي).
     */
    fun reply(ctx: Context, text: String): String? {
        val cmd = command(text) ?: return null
        return try {
            run(ctx, cmd)
        } catch (t: Throwable) {
            "مش قادر أقرا التليفون دلوقتي: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    private fun candidates(ctx: Context, readRemote: Boolean, deadlineMs: Long): List<Candidate> {
        val pins = GgufBrain.pins(ctx)
        return pins.map { pin ->
            val installed = GgufBrain.isInstalled(ctx, pin)
            val file = if (installed) GgufBrain.modelFile(ctx, pin) else null
            var measured = file != null
            val need = needFor(pin, file) {
                if (!readRemote) return@needFor null
                val meta = remoteMeta(pin, deadlineMs)
                if (meta != null) measured = true
                meta
            }
            Candidate(pin, need, installed, measured)
        }
    }

    private fun run(ctx: Context, cmd: String): String {
        val ph = phone(ctx, withNovaRam = cmd == CMD_STATUS)
        // الحالة من غير نت خالص: بنقرا المنزّل بس.
        val cands = candidates(
            ctx,
            /* القياس مابيحتاجش نت: بيقيس الموديل اللي على الجهاز، فقراية راس من الشبكة بتضيف
               ثواني على قياس مالوش علاقة بيها. */
            readRemote = cmd != CMD_STATUS && cmd != CMD_BENCH,
            deadlineMs = System.currentTimeMillis() + BUDGET_MS
        )
        val plan = decide(cands, ph.freeRam, ph.totalRam)
        return when (cmd) {
            CMD_BEST -> sentence(plan, ph.freeRam, ph.totalRam)
            CMD_BENCH -> BrainBench.run(ctx).line
            CMD_STATUS -> {
                val installed = cands.filter { it.installed }.map { it.pin }
                val running = try { GgufBrain.pick(ctx).pin.takeIf { GgufBrain.isInstalled(ctx, it) } } catch (_: Throwable) { null }
                statusLine(plan, running, installed, ph.freeRam, deviceLine(ph))
            }
            else -> tune(ctx, ph, plan)
        }
    }

    /** نتيجة التحميل بكلام. Ok وAlreadyLoaded الاتنين نجاح، والفرق في الصياغة. */
    fun loadLine(pin: GgufPin, state: String): String = when (state) {
        "ok" -> "شغال على ${pin.model} (${pin.label}) — جاهز، اسألني."
        "already" -> "${pin.model} (${pin.label}) شغال أصلًا — جاهز، اسألني."
        else -> "الملف موجود بس التحميل فشل: ${pin.model}."
    }

    /** «ظبطي الموديل» و«نزّلي أحسن موديل»: نفس الطريق — قرار، مساحة، اختيار، تنزيل، وبعدها تحميل. */
    private fun tune(ctx: Context, ph: Phone, plan: Plan): String {
        val pin = plan.pin
        if (plan.verdict == V_NEVER) return sentence(plan, ph.freeRam, ph.totalRam)
        if (plan.verdict == V_SHORT) return sentence(plan, ph.freeRam, ph.totalRam)
        if (plan.installed) {
            /* منزّل: التحميل الحقيقي هو اللي بيخلي «جاهز» كلمة حقيقية، مش وعد. */
            val loaded = try { GgufBrain.manager(ctx).load() } catch (_: Throwable) { null }
            return loadLine(pin, when (loaded) {
                is LoadResult.Ok -> "ok"
                /* المحرك شغال أصلًا: ده نجاح مش فشل، والرد بيقول إنه شغال بدل ما يقول وقع. */
                is LoadResult.AlreadyLoaded -> "already"
                else -> "failed"
            })
        }
        if (ph.freeDisk in 1..(pin.needDiskBytes() - 1)) {
            return "محتاج ${BrainPins.sizeLabel(pin.needDiskBytes())} مساحة عشان أنزّل ${pin.model}، " +
                "وفاضل ${BrainPins.sizeLabel(ph.freeDisk)}."
        }
        GgufBrain.setTierOverride(ctx, pin.tier)
        /* طلب المستخدم في الشات فعل صريح زي دوسة الزرار: أول طلب بيشرح، والتاني بيأكد. */
        ModelDownloadService.start(ctx, userTap = true)
        return "بنزّل ${pin.model} (${BrainPins.sizeLabel(pin.bytes)}) — قول «حالة الموديل» تتابع."
    }
}
