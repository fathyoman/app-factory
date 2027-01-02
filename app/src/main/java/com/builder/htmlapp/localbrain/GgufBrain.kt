package com.builder.htmlapp.localbrain

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.builder.htmlapp.engine.ModelDownloader
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Which tier this phone runs, and the one manager that owns it. Nothing loads at construction: the
 * model is opened on the first question, on a background thread, and stays open afterwards.
 */
object GgufBrain {
    const val PREFS = "nova_gguf_brain"

    /** Where the tier's three answers say what they did. */
    const val TAG_TIER = "NOVA_TIER"

    @Volatile private var manager: LocalBrainManager? = null
    @Volatile private var managerTier: String = ""
    /** عدد مرات بناء المحرك من الأول — للتشخيص: التحميل مش المفروض يتكرر في نفس الجلسة. */
    @Volatile private var reloads: Int = 0
    fun reloadCount(): Int = reloads
    /** كل تير فشل تحميله بالذاكرة في الجلسة دي — بيتخطّاهم المدير بعد كده بدل حلقة على نفس التير. */
    private val oom = OomExclusions()
    fun oomTierCount(): Int = oom.size()
    fun oomTiersSnapshot(): Set<String> = oom.snapshot()

    /**
     * المدير اللي تفريغه اتأجل: مرجعه محفوظ لحد ما التفريغ يحصل فعلًا. لو العامل خلص والتنظيف
     * فشل، أول تحميل جديد بيعيد المحاولة.
     */
    private val retiring = RetiringManager()
    fun retiringManager(): LocalBrainManager? = retiring.held()

    /** رسالة «المحرك علّق» لو فيه عامل اتأخر — الشاشة بتعرضها **قبل** تحرير الحجز. */
    fun hungMessage(): String? = retiring.stalled()?.stalledMessage()

    private fun clockMs(): Long = System.nanoTime() / 1_000_000L

    /** اختيار المالك الصريح بيمسح استبعادات الذاكرة: قراره أقوى من محاولة فشلت قبله. */
    fun clearOomExclusions() = oom.clear()

    /** كل الموديلات اللي ممكن تشتغل — المثبتين وموديل الكتالوج المختار — من الأكبر للأصغر. */
    private fun pool(ctx: Context): List<GgufPin> {
        val app = ctx.applicationContext
        val all = (BrainPins.ALL + listOfNotNull(catalogPin(app))).distinctBy { it.tier }
        return all.sortedByDescending { pin -> BrainPins.needBytes(pin, modelFile(app, pin)) }
    }

    /** أول تير متاح ومكتمل ومش مستبعد غير اللي وقع — من غير تغيير اختيار المالك. */
    private fun altPresent(ctx: Context, from: GgufPin, excluded: Set<String>): GgufPin? {
        val app = ctx.applicationContext
        val all = pool(ctx)
        val byTier = all.associateBy { it.tier }
        val tier = TierAfterOom.pick(
            all = all.map { it.tier },
            excluded = excluded,
            from = from.tier,
            present = { t -> byTier[t]?.let { pin ->
                File(modelFile(ctx, pin).path).isFile && isComplete(ctx, pin) } ?: false }
        ) ?: return null
        return byTier[tier]
    }

    /** سبب الرفض الحقيقي لما مفيش تير يشتغل — مش «كل التيرات فشلت» وهي ما اتجربتش. */
    private fun noTierReason(ctx: Context, wanted: GgufPin, excluded: Set<String>): String {
        val app = ctx.applicationContext
        val all = pool(ctx)
        val complete = all.filter { pin -> File(modelFile(ctx, pin).path).isFile && isComplete(ctx, pin) }
        if (complete.isEmpty()) {
            return "مفيش موديل مكتمل على الموبايل (" + all.joinToString(", ") { it.tier } + ") — نزّل موديل الأول."
        }
        if (complete.all { excluded.contains(it.tier) }) {
            return "كل تير على الجهاز فشل تحميله بالذاكرة في الجلسة دي (" + complete.joinToString(", ") { it.tier } +
                "). جرّب تاني بعد شوية، أو اقفل التطبيقات التانية."
        }
        /* اللي فاضل بس: فيه تير مكتمل ومش مستبعد، لكن مفيش واحد **أصغر** من المطلوب. الطلوع لتير
           أكبر ممنوع (بيان، ٣١ ديسمبر)، فالرفض بيقول السبب ده بالظبط. مفيش فرع تالت ميت. */
        return "مفيش تير أصغر من " + wanted.tier + " متاح ومكتمل ومش مستبعد على الجهاز (" +
            complete.joinToString(", ") { it.tier } + " · المستبعد: " +
            (if (excluded.isEmpty()) "مفيش" else excluded.joinToString(", ")) +
            "). الطلوع لتير أكبر ممنوع، فمفيش تحميل تاني."
    }

    /**
     * Counts the moments the owner's wish changed: a tier picked, a job ended, the brain unloaded.
     * A generation that started before one of those stops instead of opening the model again.
     */
    /* التذكرة في GenEpoch عشان الإلغاء يبقى سلوك مقاس، مش عدّاد مدفون في object. */
    private val epochBox = GenEpoch()

    /** The last tier line that was logged, so the same line is not written on every read. */
    @Volatile private var lastTierLine: String = ""
    /** آخر سطر قرار تير، للعرض في التشخيص: تير مطلوب/شغال/خطوة/سبب. مفيش نص سؤال ولا رد. */
    @Volatile private var lastTierLineForStatus: String = ""
    fun tierLine(): String = lastTierLineForStatus

    fun epoch(): Int = epochBox.ticket()

    /**
     * التذكرة اللي التوليد الجاي بيشتغل بيها.
     *
     * بتتقرا في أول `generate`، **مش** وقت بناء الـmanager: التذكرة القديمة كانت بتتحفظ جوه الـengine
     * وقت البناء، فأي `cancelGeneration` بعد كده كان بيلغيها للأبد والـengine يفضل يرمي `Cancelled`
     * في أول توليد على طول — عيب حقيقي اتشاف ٣١ ديسمبر.
     */
    @Volatile private var genAt: Int = 0

    /**
     * يفتح تذكرة جديدة للتوليد اللي لسه بادي.
     *
     * مفيش `clearCancel()` هنا بقصد: مسار تاني ممكن يفتح تذكرة وقت ما فيه ديكود اتقطع فعلًا، ومسح
     * علم الإلغاء ساعتها بيخلّي الديكود المقطوع يكمّل للآخر. المسح مكانه في `GgufEngine` عند بداية
     * التوليد نفسه.
     */
    fun beginGeneration() {
        genAt = epochBox.ticket()
    }

    /** Called when the owner cancels or changes something the running model was planned around. */
    fun cancelGeneration() {
        epochBox.cancel()
        /* العلم ده هو الوحيد اللي بيقطع نداء JNI متزامن: epochBox بيتفحص بين الخطوات على
           الكوتلن، والحلقة في الـnative مابتشوفهاش. */
        try { com.builder.htmlapp.engine.LlamaNative.requestCancel() } catch (_: Throwable) {}
    }

    fun prefs(ctx: Context): SharedPreferences = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun tierOverride(ctx: Context): String? = prefs(ctx).getString("tier", null)?.takeIf { it.isNotBlank() }

    /** الموديل اللي فتحي اختاره من الكتالوج، لو فيه. محفوظ في نفس الـprefs اللي فيها الاختيار. */
    fun catalogPin(ctx: Context): GgufPin? = CatalogPin.load(prefs(ctx))

    /**
     * كل الـpins اللي المحرك ممكن يشغّلها: موديل الكتالوج (لو مختار) وفوقه التلاتة المثبتين.
     *
     * الكتالوجي بييجي الأول عشان `pick` بترجّع آخر واحد كأقل حل لما مفيش حاجة منزّلة — ولازم
     * تفضل «خفيف» زي ما كانت، مش موديل الكتالوج.
     */
    fun pins(ctx: Context): List<GgufPin> = listOfNotNull(catalogPin(ctx)) + BrainPins.ALL

    /**
     * يختار موديل الكتالوج ويحفظه، ويرجّع سبب الرفض لو البيانات مش مقبولة.
     *
     * الاختيار بيتحفظ قبل أي unload، زي setTierOverride: الصفحة بتقرا الاختيار بعد ٢٥٠ مللي،
     * فلو الحفظ اتأخر كانت الشاشة ترجع للاختيار القديم وتحس إن الدوسة ماحصلتش.
     */
    fun selectCatalog(ctx: Context, json: String?): String {
        val app = ctx.applicationContext
        return when (val r = CatalogPin.parse(json)) {
            is CatalogPin.Parsed.Bad -> r.why
            is CatalogPin.Parsed.Ok -> {
                CatalogPin.store(prefs(app), r.pin)
                setTierOverride(app, r.pin.tier)
                ""
            }
        }
    }

    /**
     * حذف موديل الكتالوج من الجهاز.
     *
     * لو هو اللي شغال: الاختيار بيتشال، والمحرك بيرجع يختار من التلاتة المثبتين اللي على الجهاز.
     * الاختيار مايفضلش ماسك مسار مش موجود — ده اللي بيخلّي أول سؤال بعده يفشل بلا سبب مفهوم.
     */
    fun deleteCatalog(ctx: Context): Pair<Boolean, String> {
        val app = ctx.applicationContext
        val cp = catalogPin(app) ?: return false to "مفيش موديل كتالوج مختار."
        unload()
        val f = modelFile(app, cp)
        val gone = !f.exists() || f.delete()
        val wasChosen = tierOverride(app) == cp.tier
        if (wasChosen) setTierOverride(app, null)
        CatalogPin.clear(prefs(app))
        val next = if (wasChosen) pin(app) else chosen(app)
        return gone to next.label
    }

    fun setTierOverride(ctx: Context, tier: String?) {
        val e = prefs(ctx).edit()
        if (tier.isNullOrBlank()) e.remove("tier") else e.putString("tier", tier.trim().lowercase())
        e.apply()
        /* The owner's own choice replaces whatever job pin was held, and stops a chain that is
           running on the old one. */
        jobPin.clear()
        cancelGeneration()
        /* قرار المالك الصريح بيمسح استبعادات الذاكرة: تير جديد يتجرب من الأول. */
        clearOomExclusions()
        /* ٣١ ديسمبر (مراجعة): تغيير التير بيقاعد المدير بنفسه، مش يعتمد على إن كل مستدعي يفتكر
           ينادي unload(). الـunload بيتأجل لو فيه توليد شغال، فمفيش حجز عامل بيتحرر وهو شغال. */
        unload()
    }

    /** Whether a tier's own file is on disk and looks like the pinned file. Cheap: no sha256. */
    fun isInstalled(ctx: Context, pin: GgufPin): Boolean =
        GgufCheck.check(modelFile(ctx, pin), pin).ok

    /**
     * Whether a tier's file is certainly complete: the pinned size, the magic, and a walked header
     * whose tensors and byte count account for the file. This is what the tier decision is allowed to
     * treat as proof, because a size alone is not.
     */
    fun isComplete(ctx: Context, pin: GgufPin): Boolean =
        GgufCheck.complete(modelFile(ctx, pin), pin)

    /** The live pick, with the reason, for the status line. */
    fun pick(ctx: Context): TierChoice {
        val app = ctx.applicationContext
        val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "models")
        return BrainPins.pick(
            tierOverride(app),
            AndroidProbes.availRamBytes(app),
            AndroidProbes.freeBytes(dir),
            isInstalled = { candidate -> GgufCheck.check(modelFile(app, candidate), candidate).ok },
            pins = pins(app),
            /* الرام المطلوبة من رأس الملف اللي على الجهاز، مش رقم مكتوب في الجدول. */
            needFor = { candidate -> BrainPins.needBytes(candidate, modelFile(app, candidate)) }
        )
    }

    fun pin(ctx: Context): GgufPin = pick(ctx).pin

    /**
     * The pin for the job in hand, chosen once and then held.
     *
     * The tier is chosen from live RAM and free space, and a download changes free space as it runs.
     * Recomputing per call meant the file that was downloaded, the file that was verified and the
     * file that was loaded could be three different files: the download would finish into one name
     * and the check would look for another. Chosen once, held until the job ends, and cleared when
     * the owner changes the tier himself.
     */
    private val jobPin = JobPin()

    fun pinForJob(ctx: Context): GgufPin = jobPin.get {
        /* Download what the owner selected, not the smaller installed fallback that may answer
           meanwhile: pin(ctx) is the tier that RUNS, and that is not the same question. */
        BrainPins.downloadTarget(tierOverride(ctx), pin(ctx), pins(ctx))
    }

    /** Called when the install finishes, when it is abandoned or fails, and when the owner picks. */
    fun endJob() {
        /* Ending a job is not cancelling one: this fires after a download finishes, and stopping a
           chain here would cancel a generation the owner never touched. */
        jobPin.clear()
    }

    /** Whether a job pin is being held right now. */
    fun jobHeld(): Boolean = jobPin.isHeld()

    fun modelFile(ctx: Context, pin: GgufPin): File =
        pathFor(File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "models"), pin)

    /**
     * مسار ملف الموديل جوه مجلد الموديلات.
     *
     * التلاتة المثبتين فضلوا في جذر `models/` زي ما كانوا بالحرف — نقلهم كان هيسيب موديل
     * منزّل عند فتحي من غير ما التطبيق يلاقيه.
     *
     * موديل الكتالوج بياخد **مجلد باسمه**، مش اسم الملف لوحده: الكتالوج فيه موديلات من مستودعات
     * مختلفة بنفس اسم الملف (‎Q4_K_M.gguf‎ مثلاً)، ولو اتخزنوا في مكان واحد، تنزيل موديل بيدوس على
     * موديل تاني — عيب صامت: الشاشة تقول منزّل واللي شغال موديل مختلف.
     */
    fun pathFor(modelsRoot: File, pin: GgufPin): File {
        val name = pin.file.replace("\\", "/").substringAfterLast('/')
        if (!pin.tier.startsWith(CatalogPin.TIER_PREFIX)) return File(modelsRoot, name)
        val id = CatalogPin.idOf(pin).replace(Regex("[^a-z0-9._-]"), "_")
        return File(File(modelsRoot, "cat"), if (id.isEmpty()) "_" else id).let { File(it, name) }
    }

    /**
     * The tier that will actually run, and the one the screen must name.
     *
     * It is read from the file on disk, not from the number the job holds: a held pin whose file is
     * not there used to be reported as the tier while another one was what the phone could load.
     * [TierFallback] holds the three answers and their order; the pin comes back unchanged when
     * nothing is on disk, so a caller always has something to work with.
     */
    fun chosen(ctx: Context): GgufPin {
        val app = ctx.applicationContext
        val held = pinForJob(app)
        val freeRam = AndroidProbes.availRamBytes(app)
        /* ٣١ ديسمبر: قراءة الهيدر ممكن تفشل مرة واحدة (IO على eMMC). بنعيد المحاولة مرة قبل ما
           نقول إن الملف مش مكتمل، عشان تير سليم مايتنزلش لتير تاني بسبب قراءة ضايعة. */
        val certain = { p: GgufPin -> isComplete(app, p) || isComplete(app, p) }
        val r = TierFallback.resolve(
            held,
            exists = { File(modelFile(app, it).path).isFile },
            certain = certain,
            ramKnown = { BrainPins.ramFromFile(it, modelFile(app, it)) },
            freeRamBytes = freeRam,
            needOf = { BrainPins.needBytes(it, modelFile(app, it)) }
        )
        /* Once per change, not once per read: the status line asks for this several times a second. */
        if (r.step != TierFallback.Step.END_JOB) {
            val line = "tier held=" + held.tier + " running=" + (r.pin?.tier ?: "none") +
                " step=" + r.step.label + " | " + r.log.joinToString("; ")
            if (line != lastTierLine) {
                lastTierLine = line
                /* نفس السطر للتشخيص على الشاشة، مش اللوجات بس. */
                lastTierLineForStatus = line
                android.util.Log.i(TAG_TIER, line)
            }
        } else if (lastTierLine.isNotEmpty()) {
            lastTierLine = ""
        }
        /* Nothing fits: the held pin is only a name for the screen, and [tierRefusal] carries the
           sentence. manager() refuses to open it, so a tier above the phone's memory is never loaded. */
        return r.pin ?: held
    }

    /**
     * Why no tier can run on this phone right now, in words with the numbers; empty when one can.
     * Read on the same pass as [chosen] so the two cannot describe different states.
     */
    fun tierRefusal(ctx: Context): String {
        val app = ctx.applicationContext
        val freeRam = AndroidProbes.availRamBytes(app)
        return TierFallback.resolve(
            pinForJob(app),
            exists = { modelFile(app, it).isFile },
            certain = { isComplete(app, it) },
            ramKnown = { BrainPins.ramFromFile(it, modelFile(app, it)) },
            freeRamBytes = freeRam,
            needOf = { BrainPins.needBytes(it, modelFile(app, it)) }
        ).refusal
    }

    /**
     * The ready-prompt path for the agent tool loop: the caller owns the whole text, so no chat
     * template is applied on the way in.
     */
    fun generateRaw(ctx: Context, prompt: String): GenResult {
        /* عامل علّق: الرد بيقولها فورًا بدل ما يبدأ تحميل تاني فوق محرك ممكن يكون لسه شغال. */
        retiring.refusal()?.let { return it }
        return manager(ctx).generate(null, prompt, raw = true)
    }

    /**
     * The manager that is running right now, or null.
     *
     * Reading the status used to call [manager], which reads `chosen(app)` - and `chosen` depends on the
     * free RAM and disk at that moment. A status read could therefore flip the tier, unload the running
     * engine and build a fresh, NOT_LOADED one: the screen said "not loaded" while the old engine was
     * still answering. Reading must never change what is running (31 December).
     */
    fun current(): LocalBrainManager? = manager

    /**
     * التير اللي المحرك المحمّل اتبنى عليه، أو "" لو مفيش محرك محمّل.
     *
     * [pinForJob] و[pin] بيرجّعوا **خطة** (الرام الفاضية والملف المطلوب للتنزيل)، مش اللي شغال.
     * الشاشة كانت بتكتب «شغال دلوقتي» من الخطة، فكانت بتقول تير مش محمّل. الرقم ده من المدير نفسه.
     */
    fun liveTier(): String = LiveTier.of(manager != null, managerTier)

    fun manager(ctx: Context): LocalBrainManager {
        val app = ctx.applicationContext
        /* ٣١ ديسمبر (فا: المحرك رجع LOADING في نفس الجلسة بعد ما كان شغال): التير بيتثبت للجلسة.
           قبل كده كل نداء كان بيعيد `chosen(app)`، و`chosen` بيدخل فيه الرام الفاضي، والمحرك نفسه
           ماسك ~٥٣٣ ميجا — فأي فرق في التير بين نداءين كان بيعمل unload ويعيد التحميل من الأول.
           إعادة الحساب بقت بس بعد حدث صريح بينادي `unload()`: تبديل التير (NovaBrain.setTier)،
           تبديل نوع المحرك (setEngineKind)، حذف موديل (deleteCatalog)، أو إعادة تحميل صريحة. */
        /* ٣١ ديسمبر (مراجعة): القراءة والحجز تحت نفس القفل. قبل كده ممكن `unload()` يقاعد المدير
           بين قراءته وبين رجوعه، فأول طلب بعد تغيير التير يمسك مدير متقاعد. */
        synchronized(this) {
            /* أول تحميل جديد: لو التفريغ المؤجل بقى ممكن (العامل خلص) بيتنفّذ هنا، فالمرجع
               مايتوهش والتنظيف بيتكرر بدل ما يضيع. */
            retiring.cleanupFinished()
            val existing = manager
            if (existing != null && !retired(existing)) return existing
            if (existing != null) {
                /* مدير فشل بالذاكرة: تير بيتبنى تاني من نفسه = حلقة. بنسجّل **كل** تير وقع
                   بالذاكرة في الجلسة، مش آخر واحد بس، عشان مايرجعش لتير فشل قبل كده.
                   والـunload بيتملكه المدير نفسه (بيتأجل لو فيه شغل)، فإسقاط المرجع هنا آمن. */
                if (retired(existing)) { oom.add(managerTier) }
                existing.unload()
                /* التفريغ بيتأجل لو فيه توليد شغال: المرجع بيتحفظ هنا لحد ما يحصل فعلًا. */
                retiring.hold(existing)
                manager = null
                managerTier = ""
            }
            val wanted = chosen(app)
            /* الذاكرة ممكن تكون اتحسنت بعد مهلة — بشرط تحسّن **مقاس**: الرام الفاضية بقت تكفي
               المطلوب، وفي سقف محاولات للجلسة. مش مجرد إن الوقت عدّى. */
            if (oom.retryDue(clockMs(), AndroidProbes.availRamBytes(app), BrainPins.needBytes(wanted, modelFile(app, wanted)))) {
                android.util.Log.i("NovaGgufBrain", "retry after OOM cooldown: memory improved (retries=" + oom.retriesUsed() + ")")
            }
            val pin = if (oom.contains(wanted.tier)) {
                val alt = altPresent(app, wanted, oom.snapshot())
                if (alt == null) {
                    /* مفيش تير متاح: مفيش إعادة بناء ولا حلقة، والرسالة تقول السبب الحقيقي —
                       مستبعدين كلهم، ولا مفيش مكتمل أصلًا — مش «كل التيرات فشلت» على العموم. */
                    val why = noTierReason(app, wanted, oom.snapshot())
                    oom.noteRefused(clockMs())
                    android.util.Log.i("NovaGgufBrain", "refused after OOM: " + why + " (excluded=" + oom.snapshot() + ")")
                    manager = null
                    managerTier = ""
                    return LocalBrainManager(
                        engineFactory = { throw java.io.IOException(why) },
                        modelFile = { modelFile(app, wanted) },
                        cacheDir = { File(app.cacheDir, "gguf").also { it.mkdirs() } },
                        freeSpaceBytes = { BrainStorage.freeBytesFor(modelFile(app, wanted)) },
                        freeRamBytes = { AndroidProbes.availRamBytes(app) },
                        memoryProbe = AndroidMemoryProbe(),
                        check = { f -> GgufCheck.check(f, wanted) },
                        log = BrainLog(200) { android.util.Log.i("NovaGgufBrain", it) },
                        mmapWeights = true,
                        mmapContextTokens = BrainPins.engineContext(wanted),
                        mmapNeedBytes = { GgufRam.pinnedMmapRequirement(wanted, BrainPins.engineContext(wanted)) }
                    ).also { manager = it; managerTier = wanted.tier }
                }
                alt
            } else wanted
            if (pin.tier != wanted.tier) {
                android.util.Log.i("NovaGgufBrain", "fallback after OOM: wanted=" + wanted.tier + " running=" + pin.tier + " (owner choice kept)")
            }
            reloads++
            val why = if (managerTier.isEmpty()) "first-use" else "tier-changed"
            android.util.Log.i("NovaGgufBrain", "reload reason=" + why + " tier=" + pin.tier + " count=" + reloads)
            /* التذكرة بقت بتتقرا في أول كل توليد (`beginGeneration`)، مش هنا: الـengine بيقارن
               `genAt` اللي بيتحدّث، فإلغاء قديم مابيسمّمش التوليد الجاي. */
            val refusal = tierRefusal(app)
            val fresh = LocalBrainManager(
                engineFactory = {
                    /* مفيش تير يشتغل على رام التليفون: الرفض بكلام ورقم، مش محاولة تحميل بتقع بـOOM. */
                    if (refusal.isNotEmpty()) throw java.io.IOException(refusal)
                    /* The phone's memory is read at the moment the engine is used, not once at start:
                       the context ceiling is computed from it, because growing the context on a phone
                       eats the same RAM the model sits in. */
                    GgufEngine(pin, stillWanted = { epochBox.stillWanted(genAt) }, freeRamBytes = { AndroidProbes.availRamBytes(app) })
                },
                modelFile = { modelFile(app, pin) },
                cacheDir = { File(app.cacheDir, "gguf").also { it.mkdirs() } },
                /* The directory the model file is actually in, not filesDir: the two can be
                   different volumes, and only one of them is where the file is written. */
                freeSpaceBytes = { BrainStorage.freeBytesFor(modelFile(app, pin)) },
                freeRamBytes = { AndroidProbes.availRamBytes(app) },
                memoryProbe = AndroidMemoryProbe(),
                check = { f -> GgufCheck.check(f, pin) },
                log = BrainLog(200) { android.util.Log.i("NovaGgufBrain", it) },
                mmapWeights = true,
                mmapContextTokens = BrainPins.engineContext(pin),
                mmapNeedBytes = { file ->
                    GgufRam.pinnedMmapRequirement(pin, BrainPins.engineContext(pin))
                }
            )
            manager = fresh
            managerTier = pin.tier
            return fresh
        }
    }

    /** مدير فشل بالذاكرة بيتقاعد بدل ما يفضل يتبني من نفس التير في حلقة. */
    private fun retired(m: LocalBrainManager): Boolean = m.state == BrainState.ERROR && m.lastFailureKind == FailureKind.OUT_OF_MEMORY

    fun unload() {
        cancelGeneration()
        synchronized(this) {
            val m = manager
            m?.unload()
            /* لو التفريغ اتأجل، المرجع بيفضل محفوظ لحد ما العامل يخلص. */
            retiring.hold(m)
            manager = null
            managerTier = ""
        }
    }
}

/**
 * Gets the pinned GGUF onto the phone: download with Range resume, or import a file the owner picked.
 * Nothing is called ready until the size, the GGUF header and the pinned sha256 all match.
 */
class GgufBrainInstall(
    private val ctx: Context,
    val pin: GgufPin,
    /**
     * Free space on the model's own directory. Android answers this through StatFs, which a JVM test
     * cannot call, so it is a parameter: the harness runs this whole class off the phone with the
     * real downloader, the real opener and the real check, and only the disk probe differs.
     */
    private val freeBytesProbe: (File) -> Long = { AndroidProbes.freeBytes(it) }
) {

    companion object {
        /** Whether this process has already judged the stored download flag. */
        @Volatile private var staleChecked = false

        /**
         * Which hosts a redirect may land on. The download starts on the pinned host, but Hugging Face
         * answers /resolve/ with a 302 to its own CDN (us.aws.cdn.hf.co), so a single-host check kills
         * the download on the first hop with nothing written. This is the rule the older model path
         * already used ([com.builder.htmlapp.engine.HttpModelOpener.hostAllowed]): https, and only
         * Hugging Face's own domains. The starting URL is still pinned, and the bytes are still
         * verified against the pinned size and sha256 before they become the model.
         */
        fun hostAllowedForRedirect(host: String?): Boolean =
            com.builder.htmlapp.engine.HttpModelOpener.hostAllowed(host ?: "")
    }

    fun target(): File = GgufBrain.modelFile(ctx, pin)

    fun part(): File = File(target().parentFile, pin.file + ".part")

    fun state(): BrainInstall {
        val final = target()
        val part = part()
        val check = if (final.isFile) GgufCheck.check(final, pin) else null
        val p = GgufBrain.prefs(ctx)
        /* A process killed mid-download leaves the flag true, and the screen then says "downloading
           42%" for ever. On the first read in a new process the flag is believed only when the
           service that writes it is actually running; after that it is trusted, because a download
           can start later in this process. */
        val firstRead = !staleChecked
        staleChecked = true
        val downloading = DownloadFlags.stored(
            p.getBoolean("downloading", false),
            ModelDownloadService.isRunning(),
            firstRead
        )
        if (!downloading && p.getBoolean("downloading", false)) {
            try { p.edit().putBoolean("downloading", false).apply() } catch (_: Throwable) {}
        }
        val storedError = p.getString("error", "") ?: ""
        val currentError = BrainInstallError.current(
            storedError,
            com.builder.htmlapp.net.NovaNet.isOffline(ctx),
            com.builder.htmlapp.net.NovaNet.refuse("تنزيل الموديل")
        )
        /* A refusal from an earlier offline session must not keep an online, absent model in FAILED. */
        if (storedError.isNotBlank() && currentError.isBlank()) {
            try { p.edit().remove("error").apply() } catch (_: Throwable) {}
        }
        return BrainInstaller.inspect(
            configured = true,
            finalBytes = if (final.isFile) final.length() else 0L,
            partialBytes = if (part.isFile) part.length() else 0L,
            check = check,
            downloading = downloading,
            lastError = currentError,
            expectedBytes = pin.bytes,
            fileName = pin.file
        )
    }

    fun delete(): BrainInstall {
        try { target().delete() } catch (_: Throwable) {}
        try { part().delete() } catch (_: Throwable) {}
        GgufBrain.prefs(ctx).edit().remove("error").apply()
        return state()
    }

    fun download(onProgress: (Int) -> Unit, onDone: (BrainInstall) -> Unit, cancelled: () -> Boolean = { false }) {
        val p = GgufBrain.prefs(ctx)
        /* Offline is a refusal with a sentence, not a download that hangs on a dead socket. */
        if (com.builder.htmlapp.net.NovaNet.isOffline(ctx)) {
            p.edit().putBoolean("downloading", false)
                .putString("error", com.builder.htmlapp.net.NovaNet.refuse("تنزيل الموديل")).apply()
            onDone(state())
            return
        }
        p.edit().putBoolean("downloading", true).remove("error").apply()
        try {
            val part = part()
            val resumeFrom = if (part.isFile) part.length() else 0L
            val result = ModelDownloader.download(
                confirmed = true,
                dest = target(),
                open = { url -> openRange(url, 0L) },
                openAt = { url, from -> openRange(url, from) },
                freeBytes = { freeBytesProbe(target().parentFile ?: ctx.filesDir) },
                url = pin.url(),
                size = pin.bytes,
                sha256 = pin.sha256,
                onProgress = { written -> onProgress(((written * 100) / pin.bytes).toInt().coerceIn(0, 100)) },
                cancelled = cancelled,
                resumeFrom = resumeFrom,
                verify = { candidate -> GgufCheck.verify(candidate, pin) },
                needDiskBytes = pin.needFreeDiskBytes
            )
            p.edit().putBoolean("downloading", false).apply()
            when (result) {
                ModelDownloader.Result.Done -> p.edit().remove("error").apply()
                is ModelDownloader.Result.Refused -> p.edit().putString("error", result.reason).apply()
                is ModelDownloader.Result.Failed -> p.edit().putString("error", result.reason).apply()
            }
        } catch (t: Throwable) {
            p.edit().putBoolean("downloading", false).putString("error", t.message ?: "فشل التنزيل").apply()
        }
        onDone(state())
    }

    fun importFrom(uri: Uri, onProgress: (Int) -> Unit, onDone: (BrainInstall) -> Unit) {
        val p = GgufBrain.prefs(ctx)
        p.edit().remove("error").apply()
        val part = part()
        try {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                part.parentFile?.mkdirs()
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress(((done * 100) / pin.bytes).toInt().coerceIn(0, 100))
                        if (done > pin.bytes) throw java.io.IOException("الملف أكبر من المتوقع")
                    }
                }
            } ?: throw java.io.IOException("مش قادر أقرا الملف المختار")
            finish()
        } catch (t: Throwable) {
            p.edit().putString("error", t.message ?: t.javaClass.simpleName).apply()
        }
        onDone(state())
    }

    private fun finish() {
        val p = GgufBrain.prefs(ctx)
        val part = part()
        val final = target()
        if (!part.isFile) { p.edit().putString("error", "مفيش ملف نازل").apply(); return }
        if (!GgufCheck.verify(part, pin)) {
            val why = GgufCheck.check(part, pin).reason
            part.delete()
            p.edit().putString("error", if (why == "ok") "بصمة الملف مش متطابقة" else why).apply()
            return
        }
        if (final.exists()) final.delete()
        if (!part.renameTo(final)) { p.edit().putString("error", "مش قادر أنقل الملف لمكانه").apply(); return }
        p.edit().remove("error").apply()
    }

    /**
     * The download starts on the pinned host, but Hugging Face answers with a 302 to its own CDN
     * (us.aws.cdn.hf.co), so the redirect target has to be allowed or the download dies on the first
     * hop with nothing written. This is the same rule the older model path already used
     * ([com.builder.htmlapp.engine.HttpModelOpener.hostAllowed]): https, and only Hugging Face's own
     * domains. The starting URL is still pinned by [ModelDownloader] and the bytes are still verified
     * against the pinned size and sha256 before they become the model.
     *
     * Resume is [HttpModelOpener.openAt]: HTTPS only, pinned host only, Range honoured, and a server
     * that answers 200 to a Range request makes the download start over instead of appending a whole
     * file onto a part. One definition of those rules, not two.
     */
    private fun openRange(url: String, from: Long): InputStream =
        com.builder.htmlapp.engine.HttpModelOpener.openAt(url, from)
}
