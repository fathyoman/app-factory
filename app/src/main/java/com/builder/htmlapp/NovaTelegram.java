package com.builder.htmlapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import com.builder.htmlapp.access.TrustedCaller;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import com.builder.htmlapp.engine.JobQueue;

/**
 * Nova Telegram bridge.
 *
 * Lets Fa command Nova from his own Telegram chat: the phone polls the Telegram Bot API
 * (long polling, no inbound ports, no server) and hands every allowed command to the web
 * layer through window.__novaTg.onCommand(json).
 *
 * Rules baked in on purpose:
 *  - The bot token and the allowed chat id live only in SharedPreferences on the device.
 *    Nothing is compiled into the APK and nothing is sent anywhere except api.telegram.org.
 *  - Until an allowed chat id is set, every incoming update is ignored.
 *  - This class only moves text. It never executes an action by itself: the web layer
 *    decides, through Nova's risk gate, what a command is allowed to do.
 *  - Free/open-source path: plain HTTPS to the official Bot API, no paid service, no SDK.
 */
public class NovaTelegram implements Runnable {

    public static final String TAG = "NovaTelegram";
    private static final String API = "https://api.telegram.org/bot";
    private static final String PREFS = "nova_tg";

    private static NovaTelegram instance;

    private final Context ctx;
    private WebView web;
    /** البوابة. مقفولة لحد ما حد يركّبها، لأن جسر من غير بوابة لازم يفضل مقفول. */
    private volatile TrustedCaller trusted = TrustedCaller.DENY;
    private Thread thread;
    private volatile boolean running;
    private volatile String lastError = "";
    private volatile long lastPollAt = 0;
    private long offset = 0;

    /**
     * زر الإيقاف: طلب واحد بيوقف الأمر اللي جاي قبل ما يبدأ.
     *
     * ده مش تعطيل للمهلة ولا للبوابة: الفلاج بيقرأ قبل التنفيذ بس، ولو اتقرأ بيترد على فتحي بنص
     * واضح إنه اتوقف. رفعه وتنزيله عمليتين في الذاكرة، فالإيقاف بيرجع في أقل من ثانية.
     */
    private static volatile boolean stopRequested = false;

    public static void requestStop() { stopRequested = true; }

    public static void clearStop() { stopRequested = false; }

    public static boolean stopped() { return stopRequested; }

    /** طابور الأوامر على القرص: الأمر بيتكتب قبل ما يتنفّذ. */
    public JobQueue jobs() {
        return new JobQueue(new java.io.File(ctx.getFilesDir(), "nova-jobs.jsonl"));
    }

    private NovaTelegram(Context c) {
        this.ctx = c.getApplicationContext();
    }

    public static synchronized NovaTelegram get(Context c) {
        if (instance == null) instance = new NovaTelegram(c);
        return instance;
    }

    /** Attach the WebView that receives commands. Safe to call again after a reload. */
    public void attach(WebView w) {
        this.web = w;
    }

    /** نفس attach مع البوابة اللي كل نداء من الصفحة بيعدي عليها. */
    public void attach(WebView w, TrustedCaller trusted) {
        this.web = w;
        if (trusted != null) this.trusted = trusted;
    }

    @JavascriptInterface
    public String status() {
        if (!trusted.ok()) return "{\"ok\":false,\"error\":\"untrusted caller\"}";
        try {
            JSONObject o = new JSONObject();
            o.put("running", running);
            o.put("hasToken", !token().isEmpty());
            o.put("chatId", chatId());
            o.put("bot", botUser());
            o.put("botError", botError());
            o.put("lastError", lastError);
            o.put("lastPollAt", lastPollAt);
            return o.toString();
        } catch (Exception e) {
            return "{\"running\":" + running + "}";
        }
    }

    /** Save the token + the one chat allowed to command Nova, then start polling. */
    @JavascriptInterface
    public String start(String token, String allowedChatId) {
        if (!trusted.ok()) return "{\"ok\":false,\"error\":\"untrusted caller\"}";
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        p.edit().putString("token", token == null ? "" : token.trim())
                .putString("chat", allowedChatId == null ? "" : allowedChatId.trim()).apply();
        /* الاسم بيتسأل مرة واحدة بعد الحفظ: من غيره فتحي مابيلاقيش البوت في تليجرام أصلًا.
           النداء على ثريد مستقل عشان الحفظ مايتعلّقش على الشبكة. */
        fetchBotLater();
        startPolling();
        return status();
    }

    @JavascriptInterface
    public String stop() {
        if (!trusted.ok()) return "{\"ok\":false,\"error\":\"untrusted caller\"}";
        stopPolling();
        return status();
    }

    /** Push a line back to Fa's chat (e.g. the result of a task). */
    @JavascriptInterface
    public String send(String text) {
        if (!trusted.ok()) return "{\"ok\":false,\"error\":\"untrusted caller\"}";
        String chat = chatId();
        if (chat.isEmpty()) return "{\"ok\":false,\"error\":\"no chat id\"}";
        return call("sendMessage", "chat_id=" + enc(chat) + "&text=" + enc(text == null ? "" : text));
    }

    /** Answer a specific message (keeps the thread tidy). */
    @JavascriptInterface
    public String reply(String messageId, String text) {
        if (!trusted.ok()) return "{\"ok\":false,\"error\":\"untrusted caller\"}";
        String chat = chatId();
        if (chat.isEmpty()) return "{\"ok\":false,\"error\":\"no chat id\"}";
        return call("sendMessage", "chat_id=" + enc(chat) + "&text=" + enc(text == null ? "" : text)
                + "&reply_to_message_id=" + enc(messageId));
    }

    private String botUser() {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("botUser", "");
    }

    private String botError() {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("botError", "");
    }

    /** يسأل تليجرام «أنا مين» ويحفظ @username. الاسم هو اللي بيفتح لفتحي محادثة البوت. */
    private void fetchBot() {
        String t = token();
        if (t.isEmpty()) { return; }
        String raw = "";
        try { raw = call("getMe", ""); } catch (Throwable e) { raw = ""; }
        String user = "", why = "";
        try {
            JSONObject o = new JSONObject(raw == null || raw.isEmpty() ? "{}" : raw);
            if (o.optBoolean("ok")) {
                JSONObject r = o.optJSONObject("result");
                if (r != null) { user = r.optString("username", ""); }
            } else {
                why = o.optString("description", "");
            }
        } catch (Exception e) {
            why = "رد مش مفهوم من تليجرام";
        }
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!user.isEmpty()) {
            p.edit().putString("botUser", user).putString("botError", "").apply();
        } else {
            p.edit().putString("botUser", "")
                    .putString("botError", why.isEmpty() ? "التوكن مش صالح" : why).apply();
        }
    }

    private void fetchBotLater() {
        try {
            Thread t = new Thread(new Runnable() { public void run() { fetchBot(); } }, "nova-tg-getme");
            t.setDaemon(true);
            t.start();
        } catch (Throwable e) { }
    }

    /** من الصفحة: لو الاسم مش متخزن، تسأل تاني. بترجع الحالة الحالية على طول والاسم بيوصل بعد لحظة. */
    @JavascriptInterface
    public String whoAmI() {
        if (!trusted.ok()) return "{\"ok\":false,\"error\":\"untrusted caller\"}";
        if (botUser().isEmpty()) { fetchBotLater(); }
        return status();
    }

    private String token() {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("token", "");
    }

    private String chatId() {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("chat", "");
    }

    /** وقف من الطبقة الأصلية (الخدمة)، من غير بوابة المتصل: البوابة للصفحة بس. */
    public void stopPolling() {
        running = false;
        if (thread != null) { thread.interrupt(); }
        thread = null;
    }

    public synchronized void startPolling() {
        if (running) return;
        if (token().isEmpty()) {
            lastError = "no token saved";
            return;
        }
        running = true;
        thread = new Thread(this, "nova-tg");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void run() {
        while (running) {
            try {
                String r = call("getUpdates", "timeout=25&offset=" + offset + "&allowed_updates=" + enc("[\"message\"]"));
                lastPollAt = System.currentTimeMillis() / 1000L;
                JSONObject o = new JSONObject(r);
                if (!o.optBoolean("ok")) {
                    lastError = o.optString("description", "not ok");
                    sleep(5000);
                    continue;
                }
                JSONArray arr = o.optJSONArray("result");
                if (arr == null) continue;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject u = arr.getJSONObject(i);
                    offset = Math.max(offset, u.optLong("update_id") + 1);
                    JSONObject msg = u.optJSONObject("message");
                    if (msg == null) continue;
                    handleMessage(msg);
                }
            } catch (Exception e) {
                lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
                Log.w(TAG, "poll failed", e);
                sleep(8000);
            }
        }
    }

    private void handleMessage(JSONObject msg) {
        try {
            JSONObject chatObj = msg.optJSONObject("chat");
            String from = chatObj == null ? "" : String.valueOf(chatObj.optLong("id"));
            String allowed = chatId();
            String text = msg.optString("text", "");
            if (allowed.isEmpty() || !allowed.equals(from)) {
                // Not the owner's chat: ignore silently, but remember it so setup is easy.
                lastError = "ignored message from chat " + from;
                return;
            }
            JSONObject out = new JSONObject();
            out.put("text", text);
            out.put("messageId", msg.optLong("id"));
            out.put("chatId", from);
            out.put("date", msg.optLong("date"));
            final String payload = out.toString();
            /* الأمر بيتسجل على القرص قبل التنفيذ: لو العملية اتقتلت في النص، الأمر ما يضيعش
               من غير أثر — الطابور بيلاقيه بعد إعادة التشغيل. */
            final String jobId = "job-" + System.currentTimeMillis() + "-" + Math.abs(text.hashCode());
            final long now = System.currentTimeMillis();
            JobQueue q = jobs();
            String state = JobQueue.DONE;
            String answer;
            try {
                q.append(text, now, jobId);
                if (stopped()) {
                    /* الإيقاف اللي اتطلب قبل ما الأمر يبدأ بيلغيه، والفلاج بيتنزّل عشان الأمر
                       اللي بعده يمشي عادي. */
                    answer = "اتوقفت قبل التنفيذ (طلبك الإيقاف).";
                    state = JobQueue.INTERRUPTED;
                    clearStop();
                } else {
                    q.markRunning(jobId, System.currentTimeMillis(), text);
                    /* التطبيق مقفول (مفيش WebView): الأوامر اللي جسمها أصلي بتتنفّذ من جوه البوابة،
                       والباقي بيرد بصراحة إنه محتاج التطبيق مفتوح. */
                    answer = (web == null)
                        ? NovaCommands.dispatchOffline(ctx, text)
                        : NovaCommands.dispatch(ctx, web, text);
                    /* الرد الفاضي مش رد: لو المسار رجّع فاضي، فتحي لازم يشوف كلام واضح. */
                    if (answer == null || answer.trim().isEmpty()) {
                        answer = "الأمر اتنفّذ بس مفيش رد نصي منه. شوف /log.";
                    }
                }
            } catch (Throwable t) {
                answer = "فشل تنفيذ الأمر: " + t.getClass().getSimpleName();
                state = JobQueue.FAILED;
            }
            try { q.finish(jobId, System.currentTimeMillis(), text, answer, state); } catch (Throwable ignored) { }
            reply(String.valueOf(msg.optLong("id")), answer);
            Handler h = new Handler(Looper.getMainLooper());
            h.post(new Runnable() {
                @Override
                public void run() {
                    WebView w = web;
                    if (w != null) {
                        w.evaluateJavascript(
                                "(function(){try{var d=" + payload + ";if(window.__novaTg&&window.__novaTg.onCommand){window.__novaTg.onCommand(d);return 'ok';}return 'no-handler';}catch(e){return 'err:'+e.message;}})()",
                                null);
                    }
                }
            });
        } catch (Exception e) {
            lastError = "handle: " + e.getMessage();
        }
    }

    private String call(String method, String params) {
        HttpURLConnection c = null;
        try {
            URL u = new URL(API + token() + "/" + method);
            c = (HttpURLConnection) u.openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(20000);
            c.setReadTimeout(35000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            byte[] body = params.getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(body.length);
            OutputStream os = c.getOutputStream();
            os.write(body);
            os.flush();
            os.close();
            InputStream in = c.getInputStream();
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } catch (Exception e) {
            lastError = method + ": " + e.getMessage();
            return "{\"ok\":false,\"error\":\"" + e.getClass().getSimpleName() + "\"}";
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** True when a token and a chat id are saved: the outbox can try to send. */
    public boolean hasChat() {
        return !token().isEmpty() && !chatId().isEmpty();
    }

    /** Send a picture (a screenshot or a live frame) to the owner's chat. */
    public String sendPhoto(java.io.File file, String caption) {
        return upload("sendPhoto", "photo", file, caption, "image/jpeg");
    }

    /** Send a voice note: Ogg/Opus, so Telegram shows a play button instead of a file. */
    public String sendVoice(java.io.File file, String caption) {
        return upload("sendVoice", "voice", file, caption, "audio/ogg");
    }

    private String upload(String method, String field, java.io.File file, String caption, String mime) {
        if (!hasChat()) return "{\"ok\":false,\"error\":\"no chat id\"}";
        if (file == null || !file.isFile()) return "{\"ok\":false,\"error\":\"missing file\"}";
        String boundary = "----nova" + System.currentTimeMillis();
        HttpURLConnection c = null;
        java.io.FileInputStream in = null;
        try {
            URL u = new URL(API + token() + "/" + method);
            c = (HttpURLConnection) u.openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(20000);
            c.setReadTimeout(90000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            OutputStream os = c.getOutputStream();
            writeField(os, boundary, "chat_id", chatId());
            if (caption != null && !caption.isEmpty()) writeField(os, boundary, "caption", caption);
            os.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            os.write(("Content-Disposition: form-data; name=\"" + field + "\"; filename=\"" + file.getName() + "\"\r\n").getBytes(StandardCharsets.UTF_8));
            os.write(("Content-Type: " + mime + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            in = new java.io.FileInputStream(file);
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            os.write("\r\n".getBytes(StandardCharsets.UTF_8));
            os.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.close();
            InputStream stream = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
            if (stream == null) return "{\"ok\":false,\"error\":\"no response\"}";
            BufferedReader br = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } catch (Exception e) {
            lastError = method + ": " + e.getMessage();
            return "{\"ok\":false,\"error\":\"" + e.getClass().getSimpleName() + "\"}";
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) { }
            }
            if (c != null) c.disconnect();
        }
    }

    private static void writeField(OutputStream os, String boundary, String name, String value) throws java.io.IOException {
        os.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        os.write(("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        os.write((value + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
