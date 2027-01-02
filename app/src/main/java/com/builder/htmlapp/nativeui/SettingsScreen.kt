package com.builder.htmlapp.nativeui

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.builder.htmlapp.engine.chat.AnswerSource
import com.builder.htmlapp.engine.chat.AnswerSourceSetting
import com.builder.htmlapp.engine.keys.SharedPrefsRawPrefs
import com.builder.htmlapp.engine.queue.CommandPollerAndroid
import com.builder.htmlapp.engine.queue.OneTapPairingAndroid
import com.builder.htmlapp.localbrain.EngineKind
import com.builder.htmlapp.net.NovaNet

/**
 * شاشة الإعدادات الأصلية — المرحلة الأولى منها: المحرك والموديلات.
 *
 * كل رقم هنا مقروء من الجهاز (رام فاضية، حالة الملف، نسبة التنزيل) مش من تخمين، وكل زرار
 * بينادي نفس المسار اللي الصفحة بتناديه. الشاشة بترسم بس.
 *
 * بتتحدّث كل ثانية وهي معروضة بس، وبتقف عن التحديث أول ما تتخبى، عشان ما تسحبش بطارية وهي مش
 * قدام صاحبها.
 */
class SettingsScreen(
    private val act: Activity,
    private val host: NativeShellActivity.Host
) : NativeShellActivity.Screen {

    override val title: String get() = "الإعدادات"
    override val view: View

    private lateinit var list: LinearLayout
    private lateinit var scroller: ScrollView
    private lateinit var noteLine: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var ticking = false
    private var last: NativeModels.Snapshot? = null
    /** السكرول بيترجع لفوق أول رسمة بس: التحديث كل ثانية مش المفروض يزحّط اللي بيقرا. */
    private var scrolledOnce = false
    /** سطر الحالة لكل تير، عشان التنزيل يحدّث كلمة واحدة بدل ما يعيد بناء الشاشة كلها كل ثانية. */
    private val stateViews = HashMap<String, TextView>()
    /** المسح بدوستين: دوسة واحدة مايمسحش موديل بحجم جيجابايت. */
    private val confirmDelete = DeleteConfirm()

    private val tick = object : Runnable {
        override fun run() {
            render()
            if (ticking) handler.postDelayed(this, 1000L)
        }
    }

    init {
        view = build()
    }

    override fun resume() {
        ticking = true
        handler.post(tick)
    }

    override fun pause() {
        ticking = false
        handler.removeCallbacks(tick)
    }

    override fun destroy() {
        /* السؤال بيقف لما الشاشة تتقفل: مفيش طلب في الخلفية وهو مش شايف حاجة. */
        try { OneTapPairingAndroid.cancel() } catch (t: Throwable) { }
        ticking = false
        handler.removeCallbacks(tick)
    }

    private fun build(): View {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL

        noteLine = TextView(act)
        noteLine.setTextColor(NOTE)
        noteLine.textSize = 12f
        noteLine.setPadding(dp(12), dp(6), dp(12), dp(6))
        root.addView(noteLine, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        scroller = ScrollView(act)
        list = LinearLayout(act)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(10), 0, dp(10), dp(12))
        scroller.addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun render() {
        val snap = try {
            NativeModels.snapshot(act)
        } catch (t: Throwable) {
            /* note() بينادي render() — فمن جوه catch كان بيرجع لنفس الـcatch تاني
               (StackOverflow على خيط الواجهة، والتطبيق بيقفل). هنا بنكتب السطر وبنقف. */
            showLine("مقدرتش أقرا حالة الموديلات: " + (t.message ?: t.javaClass.simpleName))
            return
        }
        if (snap == last) return
        val before = last
        last = snap
        /* نفس الصفوف بنفس الشكل؟ بيتغيّر سطر الحالة بس: إعادة بناء الشاشة كل ثانية عشان نسبة
           نزلت ١٪ بتخلي اللمس يتوه. */
        if (before != null && sameShape(before, snap)) {
            for (row in snap.rows) {
                stateViews[row.tier]?.let { v ->
                    v.text = row.stateText
                    v.setTextColor(if (row.ready) GOOD else NOTE)
                }
            }
            return
        }
        stateViews.clear()
        list.removeAllViews()

        val running = if (snap.runningTier.isBlank()) "مفيش" else snap.runningTier
        list.addView(
            line(
                "شغال دلوقتي: $running · رام فاضية: ${snap.freeRamText}",
                size = 13f,
                color = TEXT
            )
        )

        /* النسخ الاحتياطي: التصدير والاستيراد — بزرار واحد كل واحد، والملف في التنزيلات/Nova. */
        list.addView(header("النسخ الاحتياطي"))
        list.addView(
            line(
                "التصدير بيكتب ملف nova-export-…json في التنزيلات/Nova، والاستيراد بيقرا أحدث ملف من نفس النوع.",
                12f,
                NOTE
            )
        )
        val backupRow = LinearLayout(act)
        backupRow.orientation = LinearLayout.HORIZONTAL
        backupRow.setPadding(0, dp(2), 0, dp(6))
        backupRow.addView(
            action("صدّر البيانات", true) { startExport() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        backupRow.addView(
            action("استورد من التنزيلات", true) { startImport() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        list.addView(backupRow)

        /* المحرك */
        list.addView(header("المحرك"))
        val engineRow = LinearLayout(act)
        engineRow.orientation = LinearLayout.HORIZONTAL
        engineRow.setPadding(0, dp(2), 0, dp(6))
        engineRow.addView(
            action("llama.cpp", snap.engine != EngineKind.GGUF) { note(NativeModels.setEngine(act, EngineKind.GGUF)) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        engineRow.addView(
            action("LiteRT-LM", snap.engine == EngineKind.LITERTLM) { note(NativeModels.setEngine(act, EngineKind.LITERTLM)) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        list.addView(engineRow)

        /* الموديلات */
        list.addView(header("الموديلات اللي على الموبايل"))
        for (row in snap.rows) {
            list.addView(rowView(row, snap))
        }
        if (snap.anyDownloading) {
            list.addView(action("وقّف التنزيل", false) { note(NativeModels.cancelDownload(act)) })
        }

        /* الشات: النطق، محادثة جديدة، ووضع بدون نت (نفس مفتاح الصفحة). */
        list.addView(header("الشات"))
        val speakOn = NativeUiFlag.speakEnabled(act)
        list.addView(action("نوفا تنطق الردود: " + (if (speakOn) "أيوه" else "لأ"), false) {
            NativeUiFlag.setSpeakEnabled(act, !speakOn)
            last = null
            render()
        })
        list.addView(action("محادثة جديدة", false) {
            /* النص من نتيجة المسح مش من النية: كان بيقول «اتمسحت» حتى لما المسح يتأجّل أو يقع. */
            val cleared = host.newChat()
            note(if (cleared) "المحادثة القديمة اتمسحت." else "المحادثة مامسحتش — بص على الشات، فيه الرد اللي بيقول إيه اللي حصل.")
        })
        /* الوحش: مفتاح واحد بيشيله من فوق مربع الكتابة والمساحة ترجع. */
        val avatarOn = AvatarPreference(act).enabled
        list.addView(action("الوحش فوق مربع الكتابة: " + (if (avatarOn) "أيوه" else "لأ"), false) {
            AvatarPreference(act).enabled = !avatarOn
            note(if (!avatarOn) "اتفتح: الوحش بيظهر فوق مربع الكتابة وبيتحرك مع الكلام."
                 else "اتقفل: الوحش اتشال والمساحة رجعت.")
            last = null
            render()
        })
        /* المفتاح اللي بيخلي الشل هو اللي بيفتح من أيقونة نوفا العادية. مفتوح افتراضيًا من
           ٢ يناير؛ قفله بيرجّع الصفحة القديمة زي ما كانت بالحرف. */
        val asDefault = try { NativeUiFlag.chatEnabled(act) } catch (_: Throwable) { false }
        list.addView(action("الواجهة الجديدة هي الافتراضية: " + (if (asDefault) "أيوه" else "لأ"), false) {
            NativeUiFlag.setChatEnabled(act, !asDefault)
            note(if (!asDefault) "من المرة الجاية، أيقونة نوفا بتفتح الواجهة الجديدة." else "رجعنا للصفحة القديمة.")
        })
        /* أدوات الموديل والمخزن: المفتاحين دول كانوا مقفولين ومالهمش سويتش، يعني الأدوات كانت
           متسجلة في الكود ومش قابلة للتشغيل من غير ADB. السويتشين دول هما الطريق الوحيد لفتحهم. */
        list.addView(header("أدوات الموديل والمخزن"))
        val loopOn = try { NativeUiFlag.toolLoopEnabled(act) } catch (_: Throwable) { false }
        list.addView(action("الموديل يختار أدواته بنفسه: " + (if (loopOn) "أيوه" else "لأ"), false) {
            NativeUiFlag.setToolLoopEnabled(act, !loopOn)
            note(if (!loopOn) "اتفتح: الموديل يقدر يطلب أدوات في الشات الأصلي." else "اتقفل: الردود بترجع للمسار العادي.")
            last = null
            render()
        })
        val storeOn = try { NativeUiFlag.storeEnabled(act) } catch (_: Throwable) { false }
        list.addView(action("أدوات المخزن (ملاحظات ومهام وروتين): " + (if (storeOn) "أيوه" else "لأ"), false) {
            NativeUiFlag.setStoreEnabled(act, !storeOn)
            note(if (!storeOn) "اتفتح: نوفا تقدر تحفظ ملاحظة ومهمة من الشات." else "اتقفل: مفيش أداة مخزن متسجلة.")
            last = null
            render()
        })
        val offline = try { NovaNet.isOffline(act) } catch (_: Throwable) { false }
        list.addView(action("بدون نت: " + (if (offline) "أيوه" else "لأ"), false) {
            try { NovaNet.setOffline(act, !offline) } catch (_: Throwable) {}
            last = null
            render()
        })

        /* مين يرد: اختيار فا، بكلماته هو، ومابيتقررش من حالة الشبكة. */
        list.addView(header("مين يرد"))
        val source = try {
            AnswerSourceSetting(SharedPrefsRawPrefs(act.applicationContext)).value()
        } catch (t: Throwable) {
            AnswerSource.BOT
        }
        list.addView(
            line(
                "الاختيار ده بيحكم كل دور في الشات. بحث الكتب بيشتغل قبله في الحالتين. " +
                    "لو اخترت البوت وفشل، الشات بيقول فشل ومابيروحش للموديل لوحده.",
                11f,
                NOTE
            )
        )
        val sourceRow = LinearLayout(act)
        sourceRow.orientation = LinearLayout.HORIZONTAL
        sourceRow.setPadding(0, dp(2), 0, dp(6))
        sourceRow.addView(
            action(
                (if (source == AnswerSource.BOT) "✓ " else "") + "الرد من البوت",
                source == AnswerSource.BOT
            ) { setAnswerSource(AnswerSource.BOT) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        sourceRow.addView(
            action(
                (if (source == AnswerSource.MODEL) "✓ " else "") + "الرد من الموديل",
                source == AnswerSource.MODEL
            ) { setAnswerSource(AnswerSource.MODEL) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        list.addView(sourceRow)

        /* تليجرام من التليفون: أمر يتبعت في تليجرام، الموبايل ينفّذه، والرد يرجع في تليجرام. */
        list.addView(header("تليجرام من التليفون"))
        val paired = try { CommandPollerAndroid.isPaired(act) } catch (_: Throwable) { false }
        list.addView(line(try { CommandPollerAndroid.statusLine(act) } catch (_: Throwable) { "مش معروف" }, 12f, NOTE))
        if (paired) {
            list.addView(action("مقرون — افصل", false) {
                note(try { CommandPollerAndroid.forget(act) } catch (t: Throwable) { "الفصل وقع: " + t.javaClass.simpleName })
                last = null
                render()
            })
        } else {
            /* الدوسة الواحدة: بيطلب تذكرة، بيفتح تليجرام، وفا بيدوس Start — مفيش كود بيتكتب. */
            list.addView(action("اقترن بتليجرام", true) { pairOneTap() })
            list.addView(action("مش فتح؟ استخدم الكود", false) { askPairCode() })
        }
        list.addView(
            line(
                "الاقتران بيدوسة واحدة: بيفتح البوت في تليجرام وتدوس Start، وبعدها الأوامر بتوصل هنا. " +
                    "الأمر المدمّر (زي مسح حاجة) مايتنفّذش من تليجرام — بيوصلك إشعار إنه محتاج تأكيدك هنا.",
                11f,
                NOTE
            )
        )
        scrollToTopOnce()
    }

    private fun rowView(row: NativeModels.Row, snap: NativeModels.Snapshot): View {
        val card = LinearLayout(act)
        card.orientation = LinearLayout.VERTICAL
        card.setBackgroundColor(CARD)
        card.setPadding(dp(12), dp(10), dp(12), dp(10))
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(8)
        card.layoutParams = lp

        val head = TextView(act)
        head.text = ModelRowText.headline(
            row.label, row.sizeText, row.ramText, row.running, row.chosen, row.fitsRam, row.ready
        )
        head.setTextColor(TEXT)
        head.textSize = 14f
        head.setTypeface(head.typeface, Typeface.BOLD)
        card.addView(head)

        val state = TextView(act)
        state.text = row.stateText
        state.setTextColor(if (row.ready) GOOD else NOTE)
        state.textSize = 12f
        card.addView(state)
        stateViews[row.tier] = state

        /* سطر مش تير في الجدول (LiteRT-LM): بيتعرض بحالته بس. أزرار التيّرز مالهاش معنى عليه. */
        if (!row.managed) {
            val hint = TextView(act)
            hint.setTextColor(NOTE)
            hint.textSize = 11f
            hint.setPadding(0, dp(6), 0, 0)
            hint.text = "المحرك بيتغيّر من فوق (llama.cpp / LiteRT-LM)."
            card.addView(hint)
            return card
        }

        val actions = LinearLayout(act)
        actions.orientation = LinearLayout.HORIZONTAL
        actions.setPadding(0, dp(6), 0, 0)
        actions.addView(
            action(if (row.chosen) "مختار" else "اختار", false, enabled = !row.chosen) {
                note(NativeModels.choose(act, row.tier))
                last = null
                render()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        actions.addView(
            action("نزّل", false, enabled = !row.ready && !row.downloading) {
                /* التير بتاع الصف نفسه، مش اللي الخطة اختارته. */
                note(NativeModels.download(act, row.tier))
                last = null
                render()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val now = System.currentTimeMillis()
        val armed = confirmDelete.armed(row.tier, now)
        actions.addView(
            action(if (armed) "متأكد؟ امسح" else "امسح", false, enabled = row.ready || row.percent > 0) {
                if (armed) {
                    confirmDelete.clear()
                    note(NativeModels.delete(act, row.tier))
                } else {
                    confirmDelete.arm(row.tier, System.currentTimeMillis())
                    note("دوس «امسح» تاني عشان أمسح " + row.label + ".")
                }
                last = null
                render()
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        card.addView(actions)
        return card
    }

    /** نفس التيرز ونفس الأعلام: اللي اتغيّر هو الكلام مش الشكل. */
    private fun sameShape(a: NativeModels.Snapshot, b: NativeModels.Snapshot): Boolean {
        if (a.rows.size != b.rows.size) return false
        if (a.engine != b.engine || a.runningTier != b.runningTier || a.anyDownloading != b.anyDownloading) return false
        for (i in a.rows.indices) {
            val x = a.rows[i]
            val y = b.rows[i]
            if (x.tier != y.tier || x.ready != y.ready || x.downloading != y.downloading ||
                x.chosen != y.chosen || x.running != y.running
            ) return false
        }
        return true
    }

    private fun header(text: String): View {
        val tv = TextView(act)
        tv.text = text
        tv.setTextColor(NOTE)
        tv.textSize = 12f
        tv.setPadding(0, dp(12), 0, dp(2))
        return tv
    }

    private fun line(text: String, size: Float, color: Int): View {
        val tv = TextView(act)
        tv.text = text
        tv.setTextColor(color)
        tv.textSize = size
        return tv
    }

    private fun action(text: String, active: Boolean, enabled: Boolean = true, onTap: () -> Unit): Button {
        val b = Button(act)
        b.text = text
        b.textSize = 12f
        b.isEnabled = enabled
        b.alpha = if (active) 1f else if (enabled) 0.9f else 0.4f
        b.gravity = Gravity.CENTER
        b.setOnClickListener { onTap() }
        return b
    }

    private fun note(msg: String) {
        noteLine.text = msg
        Toast.makeText(act, msg, Toast.LENGTH_SHORT).show()
        last = null
        render()
    }

    /** كتابة سطر الحالة من غير ما تنادي render() — للمسارات اللي render() نفسه بيناديها. */
    private fun showLine(msg: String) {
        noteLine.text = msg
        try { Toast.makeText(act, msg, Toast.LENGTH_SHORT).show() } catch (t: Throwable) { }
    }

    private fun scrollToTopOnce() {
        if (scrolledOnce || list.childCount == 0) return
        scrolledOnce = true
        scroller.post { scroller.scrollTo(0, 0) }
    }

    /* ---------- مين يرد ---------- */

    private fun setAnswerSource(s: AnswerSource) {
        try {
            AnswerSourceSetting(SharedPrefsRawPrefs(act.applicationContext)).set(s)
            note(if (s == AnswerSource.BOT) "من دلوقتي كل رد بييجي من البوت." else "من دلوقتي كل رد بييجي من الموديل اللي على الموبايل.")
        } catch (t: Throwable) {
            note("مقدرتش أحفظ الاختيار: " + (t.message ?: t.javaClass.simpleName))
        }
        last = null
        render()
    }

    /* ---------- تليجرام ---------- */

    /**
     * الاقتران بدوسة: التطبيق بيطلب تذكرة، بيفتح تليجرام، وبيعمل Start اللي بيبعته تليجرام بنفسه.
     * الحالة بتتكتب في سطر الشاشة، والسؤال بيقف لو هو مشي من الشاشة ([destroy]).
     */
    private fun pairOneTap() {
        note("بفتح تليجرام…")
        OneTapPairingAndroid.begin(act) { msg ->
            try {
                act.runOnUiThread {
                    note(msg)
                    last = null
                    render()
                }
            } catch (t: Throwable) {
            }
        }
    }


    /** الكود بيتكتب هنا، والاقتران بيحصل في الخلفية: الشبكة مابتتناداش من خيط الواجهة. */
    private fun askPairCode() {
        val input = EditText(act)
        input.hint = "الكود اللي البوت بعته"
        input.inputType = InputType.TYPE_CLASS_TEXT
        input.setSingleLine(true)
        AlertDialog.Builder(act)
            .setTitle("إقران مع تليجرام")
            .setMessage("ابعت /start للبوت في تليجرام، وخد الكود اللي بيرجّعه وحطه هنا.")
            .setView(input)
            .setPositiveButton("إقران") { _, _ -> pairNow(input.text.toString()) }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun pairNow(code: String) {
        note("بقرن…")
        Thread {
            val msg = try {
                CommandPollerAndroid.pair(act, code)
            } catch (t: Throwable) {
                "الاقتران وقع: " + (t.message ?: t.javaClass.simpleName)
            }
            say(msg)
            /* الشاشة بتعيد رسم السطر اللي فوق، عشان الحالة تتغير من غير ما تتنقل. */
            try { act.runOnUiThread { last = null; render() } } catch (t: Throwable) { }
        }.start()
    }

    /* ---------- النسخ الاحتياطي ---------- */

    /**
     * التصدير: بيبني النص من المخزن، بيكتب الملف في التنزيلات/Nova، وبيقراه تاني من المكان
     * اللي اتكتب فيه — لو القراءة الراجعة مش مطابقة، النتيجة فشل مش «اتحفظ».
     */
    private fun startExport() {
        note("بصدّر البيانات…")
        Thread {
            val msg = try {
                val store = SqliteNovaStore(act)
                try {
                    val ts = System.currentTimeMillis()
                    val text = NovaBackup.exportText(store, ts)
                    val name = NovaBackup.exportName(ts)
                    val written = NovaFiles.save(AndroidDownloads(act), name, text)
                    when (written) {
                        is NovaFiles.Result.Ok -> NovaBackup.exported(
                            written.written.name, written.written.bytes, NovaExportNative.complete(text)
                        )
                        is NovaFiles.Result.Failed -> "التصدير فشل: " + written.message
                    }
                } finally {
                    try { store.close() } catch (t: Throwable) { }
                }
            } catch (t: Throwable) {
                "التصدير وقع: " + (t.message ?: t.javaClass.simpleName)
            }
            say(msg)
        }.start()
    }

    /**
     * الاستيراد: بيقرا أحدث ملف nova-export-*.json من التنزيلات وبيستورد في نفس المخزن.
     * التقرير أرقام: دخل كام، اتخطى كام، فشل إيه.
     */
    /**
     * الاستيراد: نفس مسار الشات بالظبط ([AndroidBackup.restore]) — بنسخة أمان قبل أي كتابة.
     * قبل كده كان بينادي NovaBackup.importText على طول، يعني يكتب فوق بيانات فا من غير نسخة.
     */
    private fun startImport() {
        note("بستورد من آخر ملف تصدير…")
        Thread {
            val msg = try {
                val (ok, text) = AndroidBackup(act).restore()
                (if (ok) "" else "الاستيراد ماخلصش: ") + text
            } catch (t: Throwable) {
                "الاستيراد وقع: " + (t.message ?: t.javaClass.simpleName)
            }
            say(msg)
        }.start()
    }

    /** الرد من خيط الخلفية على خيط الواجهة. */
    private fun say(msg: String) {
        try {
            act.runOnUiThread { note(msg) }
        } catch (t: Throwable) {
            /* الشاشة اتقفلت: الكلام مش هيظهر، ومفيش حاجة تتقال غلط. */
        }
    }

    private fun dp(v: Int): Int = Math.round(v * act.resources.displayMetrics.density)

    private companion object {
        val CARD = 0xFF1E1F20.toInt()
        val TEXT = 0xFFE3E3E3.toInt()
        val NOTE = 0xFF9AA0A6.toInt()
        val GOOD = 0xFF7FD1A0.toInt()
    }
}
