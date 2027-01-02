package com.builder.htmlapp.nativeui

import android.util.Log
import com.builder.htmlapp.localbrain.Approval
import com.builder.htmlapp.localbrain.EngineChoice
import com.builder.htmlapp.localbrain.EngineKind
import com.builder.htmlapp.localbrain.GenResult
import com.builder.htmlapp.localbrain.GgufBrain
import com.builder.htmlapp.localbrain.LocalBrain
import com.builder.htmlapp.localbrain.QwenToolLoop
import com.builder.htmlapp.localbrain.ToolSkillAdapter
import java.util.concurrent.Executors

/**
 * المرحلة ٧: الموديل بيختار أداة بنفسه.
 *
 * الشات العادي بيمشي حتمي ([NativeIntent]) وبعدها رد متدفّق. ده مسار تالت، **مقفول افتراضيًا**
 * بمفتاح مستقل (`nova_tool_loop`)، بيتفتح بس لما الموديل يطلب أداة من القايمة المسموحة:
 * نفس أدوات القراءة، عن طريق [QwenToolLoop] اللي في المشروع أصلًا ومتست.
 *
 * حاجتين صريحتين:
 *  - الرد هنا **مش متدفّق**: الحلقة بتسأل الموديل خطوة خطوة، والنص بيظهر لما يخلص.
 *  - الحلقة بتقرا من محرك GGUF ([GgufBrain.generateRaw]) لأنها بتبني البرومبت كامل بنفسها.
 *    لو المحرك المختار LiteRT، بنرفض بهدوء وبنرجع للمسار العادي بدل ما نحمّل محرك تاني في الرام.
 */
object NativeAgent {

    const val TAG = "NOVA_TOOLS"

    /**
     * سقف محافظ لطلبات الأدوات داخل الشات: خمس دورات كحد أقصى.
     * كل دورة قد تستدعي الموديل المحلي كاملًا، لذلك لا نرفع السقف إلى أرقام كبيرة قبل قياس
     * زمن الاستجابة والذاكرة على الهاتف الحقيقي. المهام الطويلة على الشاشة لها ScreenTask مستقل.
     */
    /** ٣ خطوات لحد ما يبقى فيه قياس يقول إن ٥ أحسن. الرقم مش مزوّد بالشعور. */
    const val MAX_STEPS = 3

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "nova-native-agent").apply { isDaemon = true }
    }

    /**
     * الحلقة متاحة على المحركين. قبل كده كانت GGUF بس، فلو فا مختار LiteRT الشات كان بيرجع
     * للمسار العادي من غير أدوات — نفس المفتاح بنفس الاسم ونتيجتين مختلفتين.
     */
    /**
     * هل فيه موديل جاهز فعلًا للمحرك المختار؟
     *
     * قبل كده كان السؤال «أي محرك مختار؟» — وده كان بيخلي الحلقة تختار مسار الموديل المحلي
     * وفيه مفيش ملف، فالسؤال العادي بيقف بفشل بدل ما ينزل على الكتب/السحابة. دلوقتي السؤال هو
     * نفس السؤال اللي شاشة المخ بتجاوب عليه: ملف جاهز للمحرك الشغال.
     */
    fun available(ctx: android.content.Context): Boolean = try {
        val app = ctx.applicationContext
        val snap = NativeModels.snapshot(app)
        ChatRoute.modelReady(
            litertEngine = snap.engine == EngineKind.LITERTLM,
            rows = snap.rows.map { ChatRoute.ModelRow(it.ready, it.managed) }
        )
    } catch (_: Throwable) {
        false
    }

    /**
     * التوليد للحلقة. GGUF بياخد النص زي ما هو (raw)، وLiteRT بيبني البرومبت بنفسه فبياخده كنص
     * عادي — الفرق ده مقصود ومكتوب، ومحتاج قياس على موديل حقيقي قبل ما يتقال عليه «تمام».
     */
    private fun generateFor(app: android.content.Context, prompt: String): String {
        val kind = try { EngineChoice.get(app.applicationContext) } catch (_: Throwable) { EngineKind.GGUF }
        val manager = if (kind == EngineKind.LITERTLM) LocalBrain.manager(app) else GgufBrain.manager(app)
        val r = manager.generate(null, prompt, {}, kind != EngineKind.LITERTLM)
        return when (r) {
            is GenResult.Ok -> r.text
            is GenResult.Failed -> throw IllegalStateException(r.reason)
        }
    }

    /**
     * توليد للمهمة على الشاشة: نفس المولّد اللي الشات بيستخدمه، بيتنادى من خيط المهمة.
     * الفشل بيرجع استثناء، والحلقة بتحوّله لوقوف بالتقرير — مش رد بيدّعي إنه كمل.
     */
    fun generateForScreenTask(app: android.content.Context, prompt: String): String =
        generateFor(app.applicationContext, prompt)

    /**
     * أدوات المخزن (ملاحظات/مهام/روتين). بتترجع فاضية لو المفتاح مقفول أو لو القاعدة ما فتحتش —
     * الفشل هنا بيرجّع أدوات قراءة بس، مش رد بيدّعي إنه حفظ.
     */
    private fun storeSkills(app: android.content.Context): List<com.builder.htmlapp.engine.ToolSkill> = try {
        if (!NativeUiFlag.storeEnabled(app)) emptyList()
        else {
            val store = SqliteNovaStore(app)
            val storeTools = NativeStoreSkills.build(true, VerifiedWrite(store), store) { System.currentTimeMillis() }
            /* الملفات مسارها مختلف (مجلد التنزيلات)، فبتتجمع مع أدوات المخزن مش جواه. */
            (storeTools +
                NativeFileSkills.build(true, AndroidDownloads(app), AndroidDownloads(app)) +
                NativeSettingsSkills.build(true, PrefsSettingsStore(app)) { System.currentTimeMillis() } +
                NativeDeviceSkills.build(true, AndroidUi(app)) +
                NativeThinkSkills.build(true, store) { System.currentTimeMillis() } +
                NativeScreenSkills.build(true, AndroidScreen()) { System.currentTimeMillis() } +
                NativeTaskSkills.build(true, ScreenTaskRunner) { System.currentTimeMillis() } +
                NativePhoneSkills.build(true, AndroidPhone(app)) { System.currentTimeMillis() } +
                NativeSystemSkills.build(true, AndroidSystem(app)) { System.currentTimeMillis() } +
                NativeSpeechSkills.build(true, AndroidVoice(app)) +
                NativeSpeechRateSkills.build(true, AndroidSpeechRate(app)) +
                NativeReminderSkills.build(true, AndroidReminders(app)) +
                NativeSummarySkills.build(true, store, AndroidReminders(app)) +
                NativePlaceSkills.build(true, AndroidPlaces(app)) { System.currentTimeMillis() } +
                NativeConnectSkills.build(true, AndroidConnect(app)) { System.currentTimeMillis() } +
                NativeControlSkills.build(true, AndroidControl(app)) { System.currentTimeMillis() } +
                NativeBackupSkills.build(true, AndroidBackup(app)) +
                NativeMemorySkills.build(true, VerifiedWrite(store), store) { System.currentTimeMillis() } +
                NativeMusicSkills.build(true, AndroidMusic(app)) { System.currentTimeMillis() } +
                NativePhotoSkills.build(true, AndroidPhotos(app)) { System.currentTimeMillis() } +
                NativeVoiceNoteSkills.build(true, AndroidVoiceNote(app)) +
                NativeSelfMap.build(true) {
                    listOf(
                        "قراءة" to NativeSkills.ids(),
                        "مخزن" to NativeStoreSkills.ids(true, VerifiedWrite(store), store),
                        "ملفات" to NativeFileSkills.ids(true, AndroidDownloads(app), AndroidDownloads(app)),
                        "إعدادات" to NativeSettingsSkills.ids(true, PrefsSettingsStore(app)),
                        "جهاز" to NativeDeviceSkills.ids(true, AndroidUi(app)),
                        "تفكير" to NativeThinkSkills.ids(true, store),
                        "شاشة" to NativeScreenSkills.ids(true, AndroidScreen()),
                        "مهمة" to NativeTaskSkills.ids(true, ScreenTaskRunner),
                        "تليفون" to NativePhoneSkills.ids(true, AndroidPhone(app)),
                        "نظام" to NativeSystemSkills.ids(true, AndroidSystem(app)),
                        "نطق" to NativeSpeechSkills.ids(true, AndroidVoice(app)),
                        "سرعة" to NativeSpeechRateSkills.ids(true, AndroidSpeechRate(app)),
                        "تذكير" to NativeReminderSkills.ids(true, AndroidReminders(app)),
                        "ملخص" to NativeSummarySkills.ids(true, store, AndroidReminders(app)),
                        "مكان" to NativePlaceSkills.ids(true, AndroidPlaces(app)),
                        "ربط" to NativeConnectSkills.ids(true, AndroidConnect(app)),
                        "تحكم" to NativeControlSkills.ids(true, AndroidControl(app)),
                        "نسخ" to NativeBackupSkills.ids(true, AndroidBackup(app)),
                        "ذاكرة" to NativeMemorySkills.ids(true, VerifiedWrite(store), store),
                        "موسيقى" to NativeMusicSkills.ids(true, AndroidMusic(app)),
                        "كاميرا" to NativePhotoSkills.ids(true, AndroidPhotos(app)),
                        "صوت" to NativeVoiceNoteSkills.ids(true, AndroidVoiceNote(app))
                    )
                }).let { base -> withFleetTools(app, store, withForgeTools(app, base)) }
        }
    } catch (t: Throwable) {
        /* الشجرة كلها فشلت: بنقولها في اللوج بدل ما نسيب ٢٢ مجموعة أدوات تختفي في السكات. */
        android.util.Log.e("NOVA_TOOLS", "storeSkills failed — every store tool is missing now", t)
        emptyList()
    }

    /**
     * أدوات مصنع البيئة بتتضاف لوحدها برضه: نفس القاعدة اللي اتعلّمت من مصنع الوكلاء —
     * فشل مجموعة جديدة مايفضّيش اللي قبلها، وبيتكتب في اللوج.
     */
    private fun withForgeTools(
        app: android.content.Context,
        base: List<com.builder.htmlapp.engine.ToolSkill>
    ): List<com.builder.htmlapp.engine.ToolSkill> = try {
        base + EnvironmentForgeSkills.build(app)
    } catch (t: Throwable) {
        android.util.Log.e("NOVA_TOOLS", "environment forge tools failed to build — the rest are intact", t)
        base
    }

    /**
     * أدوات مصنع الوكلاء بتتضاف لوحدها: لو فتح القاعدة فشل أو الجداول الجديدة مش موجودة،
     * الـ٢٢ مجموعة اللي فوق بتفضل زي ما هي، والفشل بيتكتب في اللوج.
     */
    private fun withFleetTools(
        app: android.content.Context,
        store: SqliteNovaStore,
        base: List<com.builder.htmlapp.engine.ToolSkill>
    ): List<com.builder.htmlapp.engine.ToolSkill> = try {
        base + AgentFleetWiring.build(app, store, base)
    } catch (t: Throwable) {
        android.util.Log.e("NOVA_TOOLS", "agent fleet tools failed to build — the rest are intact", t)
        base
    }

    /**
     * معرّفات الأدوات المتسجلة فعلًا في الشات الأصلي دلوقتي — من نفس القايمة اللي الحلقة بتاخدها.
     *
     * ليه موجودة: أداة `capabilities` كانت بتسرد `NativeSkills` + أدوات المخزن بس، وتقول إن التحكم
     * في التطبيقات والشاشة والملفات «في الواجهة القديمة». وده مش صح: `storeSkills` بيسجّلهم هنا.
     * القايمة بقت من التركيب نفسه، فمفيش قايمة تانية تقدر تختلف عنه.
     */
    fun registeredIds(app: android.content.Context): List<String> =
        try { storeSkills(app).map { it.id } } catch (_: Throwable) { emptyList() }

    /**
     * تنفيذ أداة كوتلن بمعرّفها من بره الحلقة (مسار الأوامر المباشرة).
     * بيرجّع (نجح؟، النص) زي الأداة نفسها؛ ومش بيدّعي حاجة: النص هو رد الأداة بالحرف.
     */
    fun runTool(ctx: android.content.Context, id: String, args: Map<String, String>): Pair<Boolean, String> {
        val app = ctx.applicationContext
        return try {
            val skill = storeSkills(app).firstOrNull { it.id == id }
                ?: return false to ("مفيش أداة اسمها «" + id + "» في النسخة دي.")
            skill.execute(args)
        } catch (t: Throwable) {
            false to ("الأداة «" + id + "» وقعت: " + (t.message ?: t.javaClass.simpleName))
        }
    }

    fun reply(ctx: android.content.Context, system: String, said: String, done: (NativeBrain.Answer) -> Unit) {
        val app = ctx.applicationContext
        worker.execute {
            val answer = try {
                val read = NativeSkills.read { tool, args ->
                    val a = NativeToolRunner.runBlocking(app, tool, args, said)
                    a.ok to a.text
                }
                /* أدوات المخزن بتتسجل بس لو مفتاحها مفتوح. مقفول = القايمة فاضية = مفيش مسار كتابة. */
                /* والكتب: من غير الأداة دي الحلقة مكانتش تقدر تسأل الفهرس أصلًا، فكان أي سؤال عن
                   الكتب بيتجاوب من الموديل. */
                val bookTool = NativeBookSkills.build { q ->
                    com.builder.htmlapp.brain.BrainAnswer.answer(app, q)
                }
                val skills = read + storeSkills(app) + listOf(bookTool)
                val loop = QwenToolLoop(
                    generate = { prompt -> generateFor(app, prompt) },
                    skills = skills.map { ToolSkillAdapter(it) },
                    /* كل الأدوات قراءة، فالموافقة مش بتتسأل. لو أداة محتاجة موافقة دخلت يوم،
                       الجواب الافتراضي «مرفوض» — مش «موافق» بالغلط. */
                    approve = { Approval.DENIED },
                    log = { line -> Log.i(TAG, line) },
                    maxSteps = MAX_STEPS,
                    system = system
                )
                NativeBrain.Answer.Ok(loop.run(said).trim())
            } catch (t: Throwable) {
                NativeBrain.Answer.Failed(t.message ?: t.javaClass.simpleName, "ENGINE")
            }
            done(answer)
        }
    }
}
