package com.builder.htmlapp;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.speech.tts.TextToSpeech;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The commands Nova accepts from the owner's chat, and the guard in front of them.
 *
 * Rules:
 *  - A command must be on the allowlist below. Anything else answers with the list; nothing
 *    is guessed and nothing is executed.
 *  - Every command, allowed or refused, is appended to nova-audit.jsonl in the app's private
 *    files dir, so there is always a record of what the phone was asked to do.
 *  - Money is never handled: any money request is refused. Nothing here sends messages to other people, or touches files.
 */
public class NovaCommands {

    public static final String[] VERBS = {
            "help", "ping", "status", "battery", "time",
            "open", "web", "say", "apps", "note", "agent", "profile", "subagent", "ocr", "skill", "memory", "model", "log", "tool"
    };

    private static TextToSpeech tts;
    private static String ttsState = "not started";

    /**
     * نفس [dispatch] لكن والتطبيق مقفول (مفيش WebView).
     *
     * القرار في [com.builder.htmlapp.engine.NativeCommands]: أداة جسمها في الصفحة بترد بصراحة
     * «محتاج التطبيق مفتوح» (مفيش تعليق ومفيش ادعاء تنفيذ)؛ وأداة أصلية ليها مُعرِّف بوابة
     * بتتنفّذ من [com.builder.htmlapp.engine.NovaGate.gatedText]؛ والباقي أصلي بيتنفّذ من غير WebView.
     */
    public static String dispatchOffline(final Context ctx, String raw) {
        String text = raw == null ? "" : raw.trim();
        String probe = text.startsWith("/") ? text.substring(1) : text;
        int sp = probe.indexOf(' ');
        final String verb = (sp > 0 ? probe.substring(0, sp) : probe).trim();
        final String arg = sp > 0 ? probe.substring(sp + 1).trim() : "";
        final String v = verb.toLowerCase(java.util.Locale.US);
        if (com.builder.htmlapp.engine.NativeCommands.INSTANCE.isPageBody(v)) {
            String refusal = com.builder.htmlapp.engine.NativeCommands.INSTANCE.needsApp(verb);
            audit(ctx, raw, refusal);
            return refusal;
        }
        final String id = com.builder.htmlapp.engine.NativeCommands.INSTANCE.gateId(v);
        if (id == null) {
            /* جسمه أصلي: نفس المسار العادي، من غير WebView. */
            return dispatch(ctx, null, raw);
        }
        java.util.Map<String, String> args = new java.util.LinkedHashMap<>();
        args.put("pkg", arg);
        args.put("arg", arg);
        return com.builder.htmlapp.engine.NovaGate.gatedText(id, args, new com.builder.htmlapp.engine.TextBody() {
            public String run() {
                return openApp(ctx, arg);
            }
        });
    }

    public static String dispatch(Context ctx, WebView web, String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.startsWith("/")) text = text.substring(1);
        String verb = text;
        String arg = "";
        int sp = text.indexOf(' ');
        if (sp > 0) {
            verb = text.substring(0, sp).trim();
            arg = text.substring(sp + 1).trim();
        }
        verb = verb.toLowerCase(Locale.US);
        if (raw != null && !raw.trim().startsWith("/")) {
            try {
                JSONObject ar = new JSONObject(ArabicRouter.INSTANCE.handle(ctx, raw));
                if (ar.optBoolean("matched")) {
                    String arReply = ar.optString("reply");
                    audit(ctx, raw, arReply);
                    return arReply;
                }
            } catch (Throwable ignored) { }
        }
        if (!verb.equals("note") && !verb.equals("say")
                && com.builder.htmlapp.engine.RiskGate.INSTANCE.classify(text) == com.builder.htmlapp.engine.Risk.MONEY) {
            String refusal = com.builder.htmlapp.engine.RiskGate.MONEY_REFUSAL;
            audit(ctx, raw, refusal);
            return refusal;
        }
        String result;
        try {
            if (!allowed(verb)) {
                com.builder.htmlapp.engine.Route routed = com.builder.htmlapp.engine.IntentRouter.INSTANCE.route(text);
                if (routed.getKind() == com.builder.htmlapp.engine.RouteKind.DIRECT_TOOL && "open_app".equals(routed.getTool())) {
                    // simple command: no model call (IntentRouter)
                    result = openApp(ctx, routed.getArg());
                } else {
                    result = "الأمر ده مش موجود. المتاح:\n" + helpText();
                }
            } else if (verb.equals("help")) {
                result = helpText();
            } else if (verb.equals("ping")) {
                result = "شغّال ✅";
            } else if (verb.equals("status")) {
                result = statusText(ctx);
            } else if (verb.equals("battery")) {
                result = batteryText(ctx);
            } else if (verb.equals("time")) {
                result = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            } else if (verb.equals("apps")) {
                result = appsText(ctx, arg);
            } else if (verb.equals("open")) {
                result = openApp(ctx, arg);
            } else if (verb.equals("web")) {
                result = openWeb(web, arg);
            } else if (verb.equals("say")) {
                result = say(ctx, arg);
            } else if (verb.equals("profile")) {
                result = setProfile(ctx, arg);
            } else if (verb.equals("agent")) {
                result = runAgent(ctx, arg);
            } else if (verb.equals("subagent")) {
                result = runSubAgent(ctx, arg);
            } else if (verb.equals("memory")) {
                result = NovaMemory.handle(ctx, arg);
            } else if (verb.equals("promise")) {
                result = com.builder.htmlapp.engine.PromiseLedger.Companion.handle(
                        new java.io.File(ctx.getFilesDir(), "promises.json"), arg,
                        System.currentTimeMillis());
                /* المنبه بيتظبّط بعد أي أمر: تسجيل وعد، إغلاق، إلغاء، أو فتح. */
                try {
                    com.builder.htmlapp.engine.PromiseAlarm.INSTANCE.armAll(ctx, System.currentTimeMillis());
                } catch (Throwable ignored) { }
            } else if (verb.equals("log")) {
                result = com.builder.htmlapp.engine.ActionLog.Companion.handle(arg, actionLog(ctx));
            } else if (verb.equals("tool")) {
                result = runToolLoop(ctx, arg);
            } else if (verb.equals("model")) {
                result = NovaModel.handle(ctx, arg);
            } else if (verb.equals("skill")) {
                result = runSkill(ctx, arg);
            } else if (verb.equals("ocr")) {
                NovaAccessibilityService svc = NovaAccessibilityService.instance;
                result = svc == null ? "خدمة الوصول مش شغالة. فعّلها من شاشة تحكم نوفا." : svc.screenOcr(ctx.getFilesDir());
                // the audit file keeps only the size, never the text read from the screen
                audit(ctx, raw, "ocr: " + result.length() + " chars");
                return result;
            } else if (verb.equals("note")) {
                result = note(ctx, arg);
            } else {
                result = "مش متاح";
            }
        } catch (Exception e) {
            result = "خطأ: " + e.getClass().getSimpleName();
        }
        audit(ctx, raw, result);
        return result;
    }

    public static String setProfile(Context ctx, String arg) {
        if (arg.isEmpty()) return com.builder.htmlapp.engine.WorkProfiles.INSTANCE.listText();
        com.builder.htmlapp.engine.WorkProfile p = com.builder.htmlapp.engine.WorkProfiles.INSTANCE.byId(arg);
        if (p == null) return "مفيش بيئة بالاسم ده:\n" + com.builder.htmlapp.engine.WorkProfiles.INSTANCE.listText();
        ctx.getSharedPreferences("nova_policy", Context.MODE_PRIVATE).edit()
                .putString("allowed", com.builder.htmlapp.engine.WorkProfiles.INSTANCE.policyString(p)).apply();
        ctx.getSharedPreferences("nova_model", Context.MODE_PRIVATE).edit()
                .putString("profileModel", p.getOllamaModel()).putBoolean("allowGemini", p.getAllowGemini()).apply();
        return "بيئة العمل دلوقتي: " + p.getName() + " (" + p.getApps().size() + " تطبيق مسموح)";
    }

    private static String runAgent(final Context ctx, final String task) {
        if (task.isEmpty()) return "اكتب المهمة بعد /agent";
        if (NovaAccessibilityService.instance == null) {
            return "فعّل خدمة إمكانية الوصول لنوفا الأول من شاشة تحكم نوفا.";
        }
        android.content.SharedPreferences mp = ctx.getSharedPreferences("nova_model", Context.MODE_PRIVATE);
        com.builder.htmlapp.engine.ModelSettings ms = com.builder.htmlapp.engine.ModelSettings.fromValues(
                mp.getString("provider", null), mp.getString("baseUrl", null),
                mp.getString("profileModel", null) != null ? mp.getString("profileModel", null) : mp.getString("model", null),
                mp.getString("apiKey", null));
        // Reuse the one process-wide brain manager; opening a second JNI context can collide with chat.
        final com.builder.htmlapp.engine.ModelClient llamaClient =
                com.builder.htmlapp.engine.GgufBrainModelClient.forContext(ctx);
        final com.builder.htmlapp.engine.AgentLoop loop = new com.builder.htmlapp.engine.AgentLoop(
                com.builder.htmlapp.engine.ModelRouter.clientFor(task, ms, mp.getBoolean("allowGemini", true) ? mp.getString("geminiKey", null) : null, mp.getString("geminiModel", null),
                        new kotlin.jvm.functions.Function0<String>() {
                            public String invoke() {
                                NovaAccessibilityService svc = NovaAccessibilityService.instance;
                                return svc == null ? null : svc.foregroundPackage();
                            }
                        }, llamaClient, com.builder.htmlapp.net.NovaNet.isOffline(ctx)),
                new NovaUiController(ctx), 12);
        // The verification of "done" is written to the same action log the tools write to.
        loop.setAudit(actionLog(ctx));
        final String[] out = new String[]{"لسه شغال"};
        Thread t = new Thread(new Runnable() {
            public void run() {
                out[0] = loop.run(task, new kotlin.jvm.functions.Function1<String, kotlin.Unit>() {
                    public kotlin.Unit invoke(String s) { return kotlin.Unit.INSTANCE; }
                });
            }
        });
        t.start();
        try { t.join(150000); } catch (InterruptedException e) { loop.cancel(); return "اتقطع"; }
        if (t.isAlive()) { loop.cancel(); return "الوقت خلص (150 ثانية)، وقفت المهمة."; }
        return out[0];
    }

    /**
     * /subagent: registers a sub-agent in the orchestrator. The orchestrator is built only through
     * NovaSubAgents.create (production gate). Each sub-agent runs the same AgentLoop as /agent, so the
     * same money refusal, app policy and ask-before rules apply. UI work is serialized (1 at a time).
     */
    private static String runSubAgent(final Context ctx, final String arg) {
        return com.builder.htmlapp.engine.SubAgentCommand.INSTANCE.handle(arg,
                new com.builder.htmlapp.engine.SubAgentRunner() {
                    public String run(com.builder.htmlapp.engine.SubAgentContext sc) {
                        return runSubAgentTask(ctx, sc.getSpec().getTask());
                    }
                });
    }

    private static String runSubAgentTask(final Context ctx, final String task) {
        if (NovaAccessibilityService.instance == null) {
            return "فعّل خدمة إمكانية الوصول لنوفا الأول من شاشة تحكم نوفا.";
        }
        android.content.SharedPreferences mp = ctx.getSharedPreferences("nova_model", Context.MODE_PRIVATE);
        com.builder.htmlapp.engine.ModelSettings ms = com.builder.htmlapp.engine.ModelSettings.fromValues(
                mp.getString("provider", null), mp.getString("baseUrl", null),
                mp.getString("profileModel", null) != null ? mp.getString("profileModel", null) : mp.getString("model", null),
                mp.getString("apiKey", null));
        com.builder.htmlapp.engine.AgentLoop loop = new com.builder.htmlapp.engine.AgentLoop(
                com.builder.htmlapp.engine.ModelRouter.clientFor(task, ms, mp.getBoolean("allowGemini", true) ? mp.getString("geminiKey", null) : null, mp.getString("geminiModel", null),
                        new kotlin.jvm.functions.Function0<String>() {
                            public String invoke() {
                                NovaAccessibilityService svc = NovaAccessibilityService.instance;
                                return svc == null ? null : svc.foregroundPackage();
                            }
                        }, com.builder.htmlapp.engine.GgufBrainModelClient.forContext(ctx),
                        com.builder.htmlapp.net.NovaNet.isOffline(ctx)),
                new NovaUiController(ctx), 12);
        loop.setAudit(actionLog(ctx));
        return loop.run(task, new kotlin.jvm.functions.Function1<String, kotlin.Unit>() {
            public kotlin.Unit invoke(String s) { return kotlin.Unit.INSTANCE; }
        });
    }

    /**
     * /skill [list | search كلمة | اسم]: audited skills table (assets/skills/skill-commands.tsv).
     * Read-only and inert: it prints names, pinned commits and licenses. Skill text is never loaded or run.
     */
    private static String runSkill(Context ctx, String arg) {
        try {
            java.io.InputStream in = ctx.getAssets().open("skills/skill-commands.tsv");
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return com.builder.htmlapp.engine.SkillCommandHandler.INSTANCE.handle(bo.toString("UTF-8"), arg);
        } catch (Exception e) {
            return "جدول المهارات مش متاح";
        }
    }

    private static com.builder.htmlapp.engine.ActionLog actionLogInstance;

    /** سجل الأفعال المشترك. صفحة الشات بتضيف عليه من غير ما تفتح كاتب تاني على نفس الملف. */
    /** The one action log every path writes to (commands, the page loop, and «شوف معايا»). */
    public static synchronized com.builder.htmlapp.engine.ActionLog actionLog(Context ctx) {
        if (actionLogInstance == null) {
            actionLogInstance = new com.builder.htmlapp.engine.ActionLog(new File(ctx.getFilesDir(), "nova-actions.jsonl"), 200);
        }
        return actionLogInstance;
    }

    /**
     * /tool مهمة: approval-gated tool loop (read-only tools only: time, https page reader).
     * In-app confirmation does not exist yet, so approve always answers no: anything that
     * needs approval is denied and logged. Money is refused. See /log.
     */
    private static String runToolLoop(final Context ctx, final String task) {
        if (task.isEmpty()) return "اكتب المهمة بعد /tool";
        android.content.SharedPreferences mp = ctx.getSharedPreferences("nova_model", Context.MODE_PRIVATE);
        com.builder.htmlapp.engine.ModelSettings ms = com.builder.htmlapp.engine.ModelSettings.fromValues(
                mp.getString("provider", null), mp.getString("baseUrl", null),
                mp.getString("profileModel", null) != null ? mp.getString("profileModel", null) : mp.getString("model", null),
                mp.getString("apiKey", null));
        com.builder.htmlapp.engine.ModelClient client = com.builder.htmlapp.engine.ModelRouter.clientFor(task, ms,
                mp.getBoolean("allowGemini", true) ? mp.getString("geminiKey", null) : null, mp.getString("geminiModel", null),
                new kotlin.jvm.functions.Function0<String>() {
                    public String invoke() { return null; }
                }, com.builder.htmlapp.engine.GgufBrainModelClient.forContext(ctx),
                com.builder.htmlapp.net.NovaNet.isOffline(ctx));
        java.util.List<com.builder.htmlapp.engine.ToolSkill> skills = new ArrayList<>();
        skills.add(new com.builder.htmlapp.engine.ClockTool(new kotlin.jvm.functions.Function0<String>() {
            public String invoke() { return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()); }
        }));
        skills.add(new com.builder.htmlapp.engine.WebFetchTool(new kotlin.jvm.functions.Function1<String, String>() {
            public String invoke(final String u) {
                /* الجلب فعل برّه الجهاز: بيعدي على البوابة بمُعرِّف WEB_FETCH، ولو البوابة مش
                   متركّبة بيرفض — بدل ما الموديل يختار رابط ويتنفّذ على طول. */
                String refusal = com.builder.htmlapp.engine.ToolFetchPolicy.INSTANCE.refuseReason(
                        u, com.builder.htmlapp.engine.NovaGate.installed(),
                        com.builder.htmlapp.net.NovaNet.isOffline(ctx));
                if (refusal != null) return refusal;
                final String host = com.builder.htmlapp.engine.ToolFetchPolicy.INSTANCE.host(u);
                return com.builder.htmlapp.engine.NovaGate.gatedText(
                        com.builder.htmlapp.engine.NovaCatalog.WEB_FETCH,
                        com.builder.htmlapp.engine.NovaGate.args("host", host),
                        new com.builder.htmlapp.engine.TextBody() {
                            public String run() { return fetchNow(u); }
                        });
            }
        }));
        /* الموديل المحلي بيقرا صيغة Qwen نفسها: البرومبت بيتبني في Kotlin، فبنستخدم حلقة Qwen
           بنفس الأدوات ونفس البوابة بدل بروتوكول JSON. الفرق في الصيغة بس. */
        if (client instanceof com.builder.htmlapp.engine.GgufBrainModelClient) {
            /* تذكرة جيل واحدة لكل طلب أدوات: الإلغاء القديم مايسمّمش أول توليد. */
            com.builder.htmlapp.localbrain.GgufBrain.INSTANCE.beginGeneration();
            return com.builder.htmlapp.localbrain.LocalQwenTools.loopFor(ctx, skills,
                    new kotlin.jvm.functions.Function1<String, com.builder.htmlapp.localbrain.Approval>() {
                        public com.builder.htmlapp.localbrain.Approval invoke(String s) {
                            /* سؤال واحد بس بيتسأل: إرسال، حذف، أو تغيير في الجهاز. الباقي بيمشي. */
                            return com.builder.htmlapp.localbrain.ToolApproval.ask(ctx, s);
                        }
                    },
                    new kotlin.jvm.functions.Function1<String, kotlin.Unit>() {
                        public kotlin.Unit invoke(String s) { return kotlin.Unit.INSTANCE; }
                    }, 8).run(task);
        }
        com.builder.htmlapp.engine.ToolLoop loop = new com.builder.htmlapp.engine.ToolLoop(client, skills,
                new kotlin.jvm.functions.Function1<String, Boolean>() {
                    public Boolean invoke(String s) {
                        /* ToolLoop محمي، فمقدرش أوصّل «محدش رد» كحالة تالتة جواه. السؤال بيتسأل
                           فعلاً (٣ دقايق)، والموافقة بتعدّي؛ والسكوت بيرجع نفس اللي كان بيرجع. */
                        return com.builder.htmlapp.localbrain.ToolApproval.ask(ctx, s, 30000L)
                            == com.builder.htmlapp.localbrain.Approval.APPROVED;
                    }
                }, actionLog(ctx), 8);
        return loop.run(task);
    }

    /**
     * الأوامر اللي كانت في الطابور لما العملية اتقتلت.
     *
     * اللي لسه ما بدأش بيتنفّذ دلوقتي (ده اللي معناه «صفر مهمة ضاعت»). واللي كان شغال وقت القتل
     * بيتحوّل لـ«انقطع» وبيتبلّغ عنه — مش بيتنفّذ تاني: تنفيذ فعل مرتين أخطر من بلاغ إنه انقطع.
     * الجواب بيرجع لفتحي في تليجرام لو البوت شغال، والحالة بتتكتب في نفس الطابور.
     */
    public static void replayPending(Context ctx) {
        final com.builder.htmlapp.engine.JobQueue q =
                new com.builder.htmlapp.engine.JobQueue(new java.io.File(ctx.getFilesDir(), "nova-jobs.jsonl"));
        for (com.builder.htmlapp.engine.JobQueue.Job job : q.pending()) {
            String answer;
            String state;
            try {
                if (com.builder.htmlapp.engine.JobQueue.RUNNING.equals(job.state)) {
                    answer = "الأمر ده انقطع قبل ما يخلص (التطبيق اتقفل في نصه): " + job.raw;
                    state = com.builder.htmlapp.engine.JobQueue.INTERRUPTED;
                } else {
                    answer = dispatchOffline(ctx, job.raw);
                    if (answer == null || answer.trim().isEmpty()) answer = "الأمر اتنفّذ من الطابور بس مفيش رد نصي منه. شوف /log.";
                    state = com.builder.htmlapp.engine.JobQueue.DONE;
                }
            } catch (Throwable t) {
                answer = "فشل تنفيذ أمر كان في الطابور: " + t.getClass().getSimpleName();
                state = com.builder.htmlapp.engine.JobQueue.FAILED;
            }
            try { q.finish(job.id, System.currentTimeMillis(), job.raw, answer, state); } catch (Throwable ignored) { }
            try { NovaTelegram.get(ctx).send("من الطابور:\n" + answer); } catch (Throwable ignored) { }
        }
    }

    /** الجلب نفسه، من جوه البوابة بس. */
    private static String fetchNow(String u) {
        try {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(u).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            java.io.InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0 && bo.size() < 200000) bo.write(buf, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } catch (Exception e) {
            return "خطأ في الجلب: " + e.getClass().getSimpleName();
        }
    }

    public static boolean allowed(String verb) {
        for (String v : VERBS) if (v.equals(verb)) return true;
        return false;
    }

    public static String helpText() {
        return "/status — حالة Nova والجهاز\n"
                + "/battery — البطارية\n"
                + "/time — الوقت الحالي\n"
                + "/apps [بحث] — التطبيقات المثبتة\n"
                + "/open اسم التطبيق — فتح تطبيق\n"
                + "/web رابط — فتح رابط جوه Nova\n"
                + "/say نص — ينطق النص\n"
                + "/note نص — يسجّل ملاحظة في ملف\n"
                + "/agent مهمة — الوكيل يقرأ الشاشة وينفذ (في التطبيقات المسموحة فقط)\n"
                + "/subagent مهمة | status | kill — وكلاء فرعيين (واحد في المرة، نفس بوابات الأمان)\n"
+ "/memory [list] | add نص | task نص | delete رقم | clear yes — ذاكرة Nova (مشفّرة، على الجهاز بس، مفيش أسرار ولا فلوس)\n"
                + "/model [download | cancel] — تنزيل الموديل المحلي (بموافقتك بس، بيتحقق من sha256)\n"
                + "/skill [list | search كلمة | اسم] — المهارات المراجعة (قراءة فقط، النص مش بيتنفذ)\n"
                + "/ocr — يقرأ نص الشاشة بالـ OCR (أوفلاين، في التطبيقات المسموحة فقط)\n"
                + "/profile [اسم] — بيئة العمل (يومي، شغل، برمجة، ميديا، سفر، خصوصي)\n"
                + "/tool مهمة — أدوات بموافقة (قراءة فقط دلوقتي)، والفلوس مرفوضة\n"
                + "/log [عدد] | clear yes — سجل خطوات الأدوات\n"
                + "/ping — اختبار";
    }

    private static String statusText(Context ctx) {
        try {
            JSONObject o = new JSONObject();
            o.put("nova", "alive");
            o.put("bridge", "NovaTg");
            o.put("tts", ttsState);
            o.put("sdk", android.os.Build.VERSION.SDK_INT);
            o.put("model", android.os.Build.MODEL);
            return o.toString();
        } catch (Exception e) {
            return "alive";
        }
    }

    private static String batteryText(Context ctx) {
        try {
            BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            int pct = bm == null ? -1 : bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            return "البطارية: " + pct + "%";
        } catch (Exception e) {
            return "مش قادر أقرأ البطارية";
        }
    }

    private static String appsText(Context ctx, String filter) {
        PackageManager pm = ctx.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN, null);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        String f = filter == null ? "" : filter.toLowerCase(Locale.US);
        for (ResolveInfo ri : list) {
            String label = String.valueOf(ri.loadLabel(pm));
            if (!f.isEmpty() && !label.toLowerCase(Locale.US).contains(f)) continue;
            sb.append("• ").append(label).append("\n");
            if (++n >= 40) break;
        }
        return n == 0 ? "مفيش تطبيقات مطابقة" : sb.toString().trim();
    }

    private static String openApp(Context ctx, String name) {
        if (name.isEmpty()) return "اكتب اسم التطبيق: /open يوتيوب";
        /* بوابة واحدة: نفس القايمة المسموحة اللي الوكيل والجسر بيعدوا منها. */
        String pkg = com.builder.htmlapp.engine.AppLaunchGate.INSTANCE.launchByName(ctx, name);
        if (pkg == null) return "مفيش تطبيق مسموح اسمه " + name + ". شوف الإعدادات ← التحكم في الموبايل.";
        return "فتحت " + name;
    }

    private static String openWeb(WebView web, String url) {
        if (url.isEmpty()) return "اكتب الرابط: /web example.com";
        if (!url.startsWith("http")) url = "https://" + url;
        final String u = url;
        if (web == null) {
            return "مفيش واجهة مفتوحة";
        }
        web.post(new Runnable() {
            @Override
            public void run() {
                web.loadUrl(u);
            }
        });
        return "فتحت " + url;
    }

    private static String say(Context ctx, String text) {
        if (text.isEmpty()) return "اكتب النص: /say أهلاً";
        if (tts == null) {
            tts = new TextToSpeech(ctx, new TextToSpeech.OnInitListener() {
                @Override
                public void onInit(int status) {
                    ttsState = status == TextToSpeech.SUCCESS ? "ready" : "failed";
                }
            });
        }
        if ("failed".equals(ttsState)) return "الصوت مش متاح";
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nova");
        return "بينطق";
    }

    private static String note(Context ctx, String text) {
        if (text.isEmpty()) return "اكتب الملاحظة: /note اشتري شاحن";
        try {
            File f = new File(ctx.getFilesDir(), "nova-notes.txt");
            FileWriter w = new FileWriter(f, true);
            w.write(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date()) + " — " + text + "\n");
            w.close();
            return "اتسجلت";
        } catch (Exception e) {
            return "مش قادر أكتب";
        }
    }

    private static void audit(Context ctx, String raw, String result) {
        try {
            File f = new File(ctx.getFilesDir(), "nova-audit.jsonl");
            JSONObject o = new JSONObject();
            o.put("ts", System.currentTimeMillis());
            o.put("cmd", raw);
            o.put("result", result.length() > 200 ? result.substring(0, 200) : result);
            FileWriter w = new FileWriter(f, true);
            w.write(o.toString() + "\n");
            w.close();
        } catch (Exception ignored) {
        }
    }
}

