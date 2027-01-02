package com.builder.htmlapp;
import android.app.Activity;
import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
public class MainActivity extends Activity {
    private WebView w;
    private static WebView sWebView;
    /** المهمة اللي بتشتغل على الشاشة دلوقتي. واحدة بس في المرة، زي /agent في تليجرام. */
    private static volatile com.builder.htmlapp.engine.AgentLoop agentRunning;
    private com.builder.htmlapp.theme.NovaThemeBridge themeBridge;
    /* جسر قاعدة سلمى محفوظ في حقل عشان منتقي الملفات يرجّع له الملف اللي المستخدم اختاره. */
    private com.builder.htmlapp.knowledge.KnowledgeBridge knowledgeBridge;
    private ValueCallback<Uri[]> fileCallback;
    private android.view.View lockOverlay;
    private android.view.View splashView;
    private long splashStart;
    private boolean pageLoaded;
    private boolean sufiPackScheduled;
    /* نسخة التطوير بس: الصورة التجريبية بتتسلّم مرة واحدة في التشغيل. */
    private boolean demoReceiptSent;

    /** True only in a debug build: the flag the package manager sets, not a constant. */
    boolean isDebuggableBuild() {
        return (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    /** Read a whole asset. Only the debug demo above uses it. */
    static byte[] readAll(java.io.InputStream in) throws java.io.IOException {
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); }
            return out.toByteArray();
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
        }
    }
    private static final int FILE_REQUEST = 1001;
    private static final int PERMISSION_REQUEST = 1002;
    private static final int WEB_PERMISSION_REQUEST = 1003;
    private static final int GEO_PERMISSION_REQUEST = 1004;
    private static final int VOICE_PERMISSION_REQUEST = 1005;
    private static final int READ_FILE_REQUEST = 1006;
    private static final int RESTORE_FILE_REQUEST = 1007;
    /* استيراد قاعدة الكتب: المستخدم بينزّل الملف بنفسه برّه التطبيق وبيختاره هنا. */
    private static final int IMPORT_DB_REQUEST = 1008;
    /* الكاميرا والاتصال: الكاميرا بترجع متأخرة (onActivityResult) والصفحة بتستنى window.__onPhoto؛
       الاتصال بيرجع على طول لأنه شاشة، مش فعل. */
    /* ٣٠ ديسمبر: كان ١٠٠٨، نفس رقم IMPORT_DB_REQUEST، وفرع الاستيراد في onActivityResult بياخد
       النتيجة قبله — فالكاميرا كانت ميتة. رقم فاضي مش مستخدم. */
    private static final int CAPTURE_REQUEST = 1012;
    private static final int CAPTURE_PERMISSION_REQUEST = 1009;
    private static final int CONTACTS_PERMISSION_REQUEST = 1010;
    /** ٢٨ ديسمبر: قراءة الملفات على أندرويد ١٠ وأقل بإذن وقت التشغيل، مش بمفتاح «كل الملفات». */
    private static final int READ_STORAGE_REQUEST = 1011;
    /* ٣٠ ديسمبر: POST_NOTIFICATIONS كان بياخد ١٠٠٢ (نفس WRITE_EXTERNAL_STORAGE)، وقراءة
       الملفات الصوتية كانت ٩٤٠١ من غير أي فرع للنتيجة. لكل واحد رقمه وفرعه. */
    private static final int NOTIFICATION_PERMISSION_REQUEST = 1013;
    private static final int AUDIO_PERMISSION_REQUEST = 1014;
    private boolean pendingCapture = false;
    private String capturePath = "";
    /** How much of a file the chat tool may hand to the model: enough for a document, not a book. */
    private static final int READ_FILE_CHARS = 12000;
    private android.webkit.PermissionRequest pendingPermissionRequest;
    private android.webkit.GeolocationPermissions.Callback pendingGeoCallback;
    private String pendingGeoOrigin;
    private volatile boolean allowRemote;
    /** عدد الطلبات اللي اتمنعت، وآخر النطاقات اللي حاولت، عشان الصفحة تقول للمستخدم بدل ما تسكت. */
    private final java.util.concurrent.atomic.AtomicInteger blockedRemoteCount = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.LinkedHashSet<String> blockedHosts = new java.util.LinkedHashSet<String>();
    private static final int BLOCKED_HOSTS_MAX = 20;
    private String[] pendingNotification;
    private volatile String currentUrl;
    private volatile String failedUrl;
    private com.builder.htmlapp.speech.NovaSpeech speech;
    private android.media.MediaPlayer mp;
    private com.builder.htmlapp.speech.ChunkPlayer chunks;
    private Object speechFocusRequest;
    private boolean speechFocusHeld;
    private volatile boolean spCancel;
    private volatile int spGen = 0;
    private final ThreadLocal<Integer> tlGen = new ThreadLocal<Integer>();
    private volatile String elErr = "";
    private volatile long elMs = -1;
    private volatile int elOk = 0;
    /* A newer speak call owns the speaker: the older chain sees a different generation and stops. */
    private boolean cancelled() {
        Integer g = tlGen.get();
        return spCancel || (g != null && g.intValue() != spGen);
    }
    private int takeSpeaker() {
        final int g = ++spGen;
        spCancel = false;
        try { speech().cancelAll(); } catch (Throwable e) {}
        dropSpeechFocus("replaced");
        chunks().cancel("replaced");
        return g;
    }

    /**
     * One speech owner for the whole activity, made on first use. It keeps its own state on the UI
     * thread, so it is safe to reach from the page bridge.
     */
    private synchronized com.builder.htmlapp.speech.NovaSpeech speech() {
        if (speech == null) {
            speech = new com.builder.htmlapp.speech.NovaSpeech(this, new com.builder.htmlapp.speech.NovaSpeech.Sink() {
                public void postJs(final String js) {
                    final android.webkit.WebView v = w;
                    if (v == null) { return; }
                    v.post(new Runnable() { public void run() {
                        try { v.evaluateJavascript(js, null); } catch (Throwable ignored) {}
                    }});
                }
                public void duckMusic(final boolean on) {
                    runOnUiThread(new Runnable() { public void run() {
                        try { if (mp != null) { float vol = on ? 0.15f : 1f; mp.setVolume(vol, vol); } } catch (Throwable ignored) {}
                    }});
                }
                public void toast(final String msg) { showToast(msg); }
            });
        }
        return speech;
    }
    private volatile boolean ttsStyleOk = true;
    private android.speech.SpeechRecognizer sr;
    private volatile boolean glRun = false;
    private android.media.AudioRecord glRec = null;
    /** The thread that owns glRec and is the only one allowed to free it. */
    private volatile Thread glRecThread = null;
    private boolean pendingVoice;
    private int fetchSeq;
    private static final String IMG_SHRINK_JS =
        "(function(){if(window.__imgShrink)return;window.__imgShrink=1;"
        + "var orig=FileReader.prototype.readAsDataURL;"
        + "FileReader.prototype.readAsDataURL=function(b){"
        + "if(!b||!b.type||b.type.indexOf('image/')!==0){orig.call(this,b);return;}"
        + "var self=this;var img=new Image();"
        + "img.onload=function(){try{var w=img.naturalWidth,h=img.naturalHeight,m=900;"
        + "if(w>m||h>m){var s=m/Math.max(w,h);w=Math.round(w*s);h=Math.round(h*s);}"
        + "var c=document.createElement('canvas');c.width=w;c.height=h;"
        + "var x=c.getContext('2d');x.fillStyle='#ffffff';x.fillRect(0,0,w,h);x.drawImage(img,0,0,w,h);"
        + "var d=c.toDataURL('image/jpeg',0.75);"
        + "Object.defineProperty(self,'result',{value:d});"
        + "if(self.onload)self.onload({target:self});}catch(e){orig.call(self,b);}};"
        + "img.onerror=function(){orig.call(self,b);};"
        + "img.src=URL.createObjectURL(b);};})();";
    private static final String PULL_REFRESH_JS =
        "(function(){var y=0,sy=0;document.addEventListener('touchstart',function(e){y=e.touches[0].clientY;sy=window.scrollY;},{passive:true});document.addEventListener('touchend',function(e){if(sy<=0&&e.changedTouches[0].clientY-y>150){location.reload();}},{passive:true});})();";
    private static final String META_JS =
        "(function(){if(!window.Android)return;"
        + "var f=document.querySelector('meta[name=app-fullscreen]');"
        + "if(f&&f.content==='true')Android.setFullscreen(true);"
        + "var k=document.querySelector('meta[name=app-keep-screen-on]');"
        + "if(k&&k.content==='true')Android.keepScreenOn(true);"
        + "var l=document.querySelector('meta[name=app-lock]');"
        + "if(l&&l.content==='true')Android.lockApp();"
        + "var o=document.querySelector('meta[name=app-orientation]');"
        + "if(o)Android.setOrientation(o.content);})();";
    /* كل واحد هنا إما واجهة (API) أو ملف بيانات/موديل. مفيش مكتبة ولا سكربت. */
    private static final String[] REMOTE_OK = new String[] {
        "generativelanguage.googleapis.com",
        "api.github.com",
        "github.com", "raw.githubusercontent.com",
        /* التحميل الفعلي بيروح على مضيف تاني بعد 302: ملفات الإصدارات، وحزم الـartifact */
        "release-assets.githubusercontent.com", "pipelines.actions.githubusercontent.com",
        "huggingface.co", "us.aws.cdn.hf.co",
        "api.groq.com", "openrouter.ai", "text.pollinations.ai",
        "api.aladhan.com", "api.open-meteo.com", "nominatim.openstreetmap.org",
        "html.duckduckgo.com", "lite.duckduckgo.com",
        "www.gstatic.com"
    };
    private static boolean pendingTalk = false;
    /* ما شاركه تطبيق تاني مع نوفا (نص أو صورة)، مستني الصفحة تسأل عنه. JSON، ومحدود الحجم. */
    private static volatile String pendingShare = null;
    @Override protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        setIntent(in);
        applyGateAnswer(in);
        captureShare(in);
        if (pendingShare != null && w != null) {
            final String js = "window.__novaShared && window.__novaShared()";
            w.post(new Runnable() { public void run() { w.evaluateJavascript(js, null); }});
        }
        if (in != null && in.getBooleanExtra("quicktalk", false)) {
            pendingTalk = true;
            if (w != null) { w.post(new Runnable() { public void run() { w.evaluateJavascript("window.__quickTalk && window.__quickTalk()", null); }}); }
        }
    }
    /** صورة المشاركة بتتصغّر لحد ١٢٨٠ زي مسار الكاميرا، مش ١٢ ميجا خام (A9). */
    private static byte[] shrinkSharedImage(byte[] raw) {
        try {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.length, bounds);
            int w = bounds.outWidth, h = bounds.outHeight;
            if (w <= 0 || h <= 0) { return raw; }
            int sample = 1;
            while (Math.max(w / sample, h / sample) > 1280) { sample *= 2; }
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = sample;
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.length, opts);
            if (bmp == null) { return raw; }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out);
            bmp.recycle();
            byte[] small = out.toByteArray();
            return (small.length > 0 && small.length < raw.length) ? small : raw;
        } catch (Throwable t) {
            return raw;
        }
    }

    /** الصفحة بتسأل مرة واحدة عند التحميل؛ لو الصورة خلصت بعديها بنندهها تاخدها. */
    private void notifyShareReady() {
        final WebView wv = w;
        if (wv == null) { return; }
        wv.post(new Runnable() { public void run() {
            try { wv.evaluateJavascript("try{if(window.novaSharedApply){window.novaSharedApply();}}catch(e){}", null); } catch (Throwable ignored) { }
        }});
    }

    /**
     * تطبيق تاني شارك حاجة مع نوفا: نص أو صورة. بنحتفظ بها لحد ما الصفحة تطلبها، عشان الصفحة
     * بتحمّل بعد الـintent. الصورة بتتقري بايتات وبتتحول base64، والصفحة هي اللي تقرر تعمل إيه.
     * مفيش أي حاجة بتطلع على الشبكة هنا.
     */
    private void captureShare(Intent in) {
        if (in == null) { return; }
        String action = in.getAction();
        if (!Intent.ACTION_SEND.equals(action) && !Intent.ACTION_SEND_MULTIPLE.equals(action)) { return; }
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            String text = in.getStringExtra(Intent.EXTRA_TEXT);
            if (text != null && !text.trim().isEmpty()) { o.put("text", text.length() > 20000 ? text.substring(0, 20000) : text); }
            String subject = in.getStringExtra(Intent.EXTRA_SUBJECT);
            if (subject != null && !subject.trim().isEmpty()) { o.put("subject", subject); }
            android.net.Uri uri = null;
            Object stream = in.getParcelableExtra(Intent.EXTRA_STREAM);
            if (stream instanceof android.net.Uri) { uri = (android.net.Uri) stream; }
            if (uri == null) { uri = in.getData(); }
            if (uri != null) {
                String type = in.getType();
                java.io.InputStream is = getContentResolver().openInputStream(uri);
                if (is != null) {
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n, total = 0;
                    while ((n = is.read(buf)) > 0) {
                        total += n;
                        if (total > 12 * 1024 * 1024) { break; }
                        bos.write(buf, 0, n);
                    }
                    is.close();
                    if (total > 0 && total <= 12 * 1024 * 1024) {
                        /* التصغير والتحويل على خيط خلفي: الصورة الخام بتوصل ١٢ ميجا، وفكها وترميزها
                           على خيط الواجهة بيجمّد الشاشة وقت المشاركة (A9). الصفحة بتاخدها زي ما هي
                           عبر consumeShare، وبنقولها إنها جاهزة لو كانت سألت قبل ما نخلص. */
                        final byte[] raw = bos.toByteArray();
                        final String ftype = type;
                        final org.json.JSONObject head = o;
                        new Thread(new Runnable() { public void run() {
                            try {
                                byte[] small = shrinkSharedImage(raw);
                                org.json.JSONObject out = new org.json.JSONObject(head.toString());
                                out.put("image", android.util.Base64.encodeToString(small, android.util.Base64.NO_WRAP));
                                out.put("name", "shared" + (ftype != null && ftype.contains("png") ? ".png" : ".jpg"));
                                out.put("mime", ftype == null ? "" : ftype);
                                out.put("at", System.currentTimeMillis());
                                pendingShare = out.toString();
                                notifyShareReady();
                            } catch (Throwable ignored) { }
                        }}, "nova-share-image").start();
                        return;
                    }
                }
            }
            if (o.has("text") || o.has("image")) {
                o.put("at", System.currentTimeMillis());
                pendingShare = o.toString();
            }
        } catch (Throwable ignored) { }
    }
    public static void postQuickTalk(android.content.Context c) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26) { nm.createNotificationChannel(new NotificationChannel("quick", "Quick talk", NotificationManager.IMPORTANCE_LOW)); }
            Intent li = new Intent(c, MainActivity.class);
            li.putExtra("quicktalk", true);
            li.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(c, 7004, li, android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, "quick") : new Notification.Builder(c);
            b.setContentTitle("Nova").setContentText("\u0627\u0636\u063a\u0637 \u0648\u062a\u0643\u0644\u0645 \u0645\u0639 Nova").setSmallIcon(android.R.drawable.ic_btn_speak_now).setOngoing(true).setContentIntent(pi);
            nm.notify(7004, b.build());
        } catch (Exception ignored) {}
    }
    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        /* Startup clock begins at Activity entry. This is not a full icon-to-ready device benchmark:
           Android process creation happens before onCreate, so report the scope honestly. */
        splashStart = android.os.SystemClock.elapsedRealtime();
        android.util.Log.i("NOVA_STARTUP", "activity_create_start");
        /* Every microphone transition goes to logcat as MIC_* with the path, the state and the reason.
           No audio content, ever. */
        com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.setLog(new kotlin.jvm.functions.Function1<String, kotlin.Unit>() {
            @Override public kotlin.Unit invoke(String line) {
                android.util.Log.i("NOVA_MIC", line);
                return kotlin.Unit.INSTANCE;
            }
        });
        // شخصية واحدة: قِس قراءة ملف الشخصية بدل ما نخفي أي فشل فيها.
        long personaReadStart = android.os.SystemClock.elapsedRealtime();
        try {
            com.builder.htmlapp.engine.Persona.INSTANCE.attach(this);
            android.util.Log.i("NOVA_STARTUP", "persona_file_read_ms=" + (android.os.SystemClock.elapsedRealtime() - personaReadStart));
        } catch (Throwable t) {
            android.util.Log.e("NOVA_STARTUP", "persona_file_read_failed_ms=" + (android.os.SystemClock.elapsedRealtime() - personaReadStart) + " reason=" + t.getClass().getSimpleName());
        }
        if (getIntent() != null && getIntent().getBooleanExtra("quicktalk", false)) { pendingTalk = true; }
        captureShare(getIntent());
        try {
            com.builder.htmlapp.theme.NovaTheme t0 = com.builder.htmlapp.theme.NovaThemeStore.theme(this);
            getWindow().setStatusBarColor(t0.statusBar);
            getWindow().setNavigationBarColor(t0.navBar);
        } catch (Exception ignored) {}
        /* الواجهة الأصلية (كوتلن) هي الافتراضية من ٢ يناير: الشاشات اللي كانت ناقصة بقت كلها
           كوتلن، فالمسار ده هو اللي بيتنفّذ. الصفحة لسه موجودة وبتفتح لو حد قفل المفتاح من
           الإعدادات. force_web بيرجّع للصفحة من غير ما يغيّر المفتاح: زر «الواجهة القديمة» في
           الشاشة الأصلية بيستخدمه، وnative_chat بيفتح الشاشة الأصلية من غير ما حد يلمس التخزين. */
        boolean wantNativeChat = getIntent() != null
            && (getIntent().getBooleanExtra("native_chat", false)
                || com.builder.htmlapp.nativeui.NativeUiFlag.chatEnabled(this));
        if (getIntent() != null && getIntent().getBooleanExtra("force_web", false)) { wantNativeChat = false; }
        if (wantNativeChat) {
            /* الشير وquicktalk بيتنقلوا للشل: قبل كده كانوا بيتحطوا في pendingShare/pendingTalk
               اللي محتاجين WebView، وMainActivity بتقفل نفسها — فكانوا بيضيعوا بصمت. */
            android.content.Intent shell = new android.content.Intent(this, com.builder.htmlapp.nativeui.NativeShellActivity.class);
            if (getIntent() != null) {
                shell.setAction(getIntent().getAction());
                shell.putExtras(getIntent());
            }
            startActivity(shell);
            finish();
            return;
        }
        w = new WebView(this);
        android.util.Log.i("NOVA_STARTUP", "webview_created_ms=" + (android.os.SystemClock.elapsedRealtime() - splashStart));
        sWebView = w;
        w.getSettings().setJavaScriptEnabled(true);
        w.getSettings().setDomStorageEnabled(true);
        w.getSettings().setDatabaseEnabled(true);
        w.getSettings().setAllowFileAccess(true);
        // الصفحة المحلية بتقرا ملفاتها هي بس (الـwasm بتاع الصوت)، ومش بتوصل لحاجة بره الحزمة.
        w.getSettings().setAllowFileAccessFromFileURLs(true);
        w.getSettings().setUseWideViewPort(true);
        w.getSettings().setLoadWithOverviewMode(true);
        w.getSettings().setSupportZoom(true);
        w.getSettings().setBuiltInZoomControls(true);
        w.getSettings().setDisplayZoomControls(false);
        w.getSettings().setMediaPlaybackRequiresUserGesture(false);
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme() == null ? "" : uri.getScheme();
                if (scheme.equals("http") || scheme.equals("https") || scheme.equals("file") || scheme.equals("about") || scheme.equals("data") || scheme.equals("blob")) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception ignored) {}
                return true;
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, android.webkit.WebResourceError error) {
                if (request == null || !request.isForMainFrame()) { return; }
                failedUrl = request.getUrl() == null ? null : request.getUrl().toString();
                String safe = failedUrl == null ? "" : failedUrl.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "");
                String html = "<!DOCTYPE html><html lang='ar' dir='rtl'><head><meta charset='utf-8'>"
                    + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                    + "<style>body{font-family:sans-serif;background:#0f172a;color:#e2e8f0;text-align:center;padding:60px 24px}"
                    + "button{padding:14px 28px;border:0;border-radius:12px;font-size:16px;margin:6px}"
                    + ".go{background:#059669;color:#fff}.home{background:#334155;color:#fff}</style></head>"
                    + "<body><h2>\u0645\u0634\u0643\u0644\u0629 \u0641\u064a \u0627\u0644\u062a\u062d\u0645\u064a\u0644</h2><p style='color:#94a3b8'>\u0627\u062a\u0623\u0643\u062f \u0645\u0646 \u0627\u0644\u0625\u0646\u062a\u0631\u0646\u062a \u0648\u062d\u0627\u0648\u0644 \u062a\u0627\u0646\u064a</p>"
                    + "<p style='color:#475569;font-size:12px;direction:ltr;word-break:break-all'>" + safe + "</p>"
                    + "<button class='go' onclick='Android.retryLoad()'>\u062d\u0627\u0648\u0644 \u062a\u0627\u0646\u064a</button>"
                    + "<button class='home' onclick='Android.goHome()'>\u0627\u0644\u0631\u0626\u064a\u0633\u064a\u0629</button></body></html>";
                view.loadDataWithBaseURL("file:///android_asset/www/index.html", html, "text/html", "utf-8", null);
            }
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                currentUrl = url;
                if (url != null && url.contains("index.html")) android.util.Log.i("NOVA_STARTUP", "page_started_ms=" + (android.os.SystemClock.elapsedRealtime() - splashStart));
                if (url != null && url.startsWith("file:///android_asset/")) {
                    allowRemote = false;
                }
                super.onPageStarted(view, url, favicon);
            }
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String rs = request.getUrl().getScheme() == null ? "" : request.getUrl().getScheme();
                if (!rs.equals("http") && !rs.equals("https")) { return null; }
                /* الوضع بدون نت (٢٦ ديسمبر): الحجب الحقيقي. زرار «بدون نت» في الصفحة كان بيحفظ
                   بوليان في SharedPreferences وخلاص، والنداءات السحابية عدّت من جنبه — فتحي داس
                   عليه والرد رجع من Gemini. الحارس في الصفحة موجود كمان، وده الحزام اللي بيمنع
                   أي مسار نُسي: وهو مقفول، مفيش طلب http(s) بيخرج خالص. */
                try {
                    if (com.builder.htmlapp.net.NovaNet.isOffline(MainActivity.this)) {
                        return new android.webkit.WebResourceResponse("text/plain", "utf-8", 403,
                            "Offline", java.util.Collections.singletonMap("Access-Control-Allow-Origin", "*"),
                            new java.io.ByteArrayInputStream("offline mode: network blocked".getBytes()));
                    }
                } catch (Throwable ignored) {}
                /* الصفحة بتشتغل بكل جسور الموبايل، فمش كل مضيف يستاهل. القايمة دي بيانات وواجهات
                   بس: أي مضيف بيوصل كود جافاسكريبت بيتنفذ في الصفحة ما يتسمحش — الكود ده لازم
                   يبقى جوه الـAPK. أي حاجة بره القايمة بتترفض وتتسجل. */
                String host = request.getUrl().getHost() == null ? "" : request.getUrl().getHost().toLowerCase(java.util.Locale.US);
                if (remoteAllowed(host)) { return null; }
                noteBlockedRemote(host);
                /* 403 مش 200 فاضي: الـ200 الفاضي كان بيخلي كود التنزيل يقبل الفشل كإنه ملف وصل،
                   فيطلع «الملف مش مطابق للبصمة» بدل «المضيف ممنوع». */
                return new android.webkit.WebResourceResponse("text/plain", "utf-8", 403,
                    "Forbidden", java.util.Collections.singletonMap("Access-Control-Allow-Origin", "*"),
                    new java.io.ByteArrayInputStream("blocked host: ".getBytes()));
            }
            @Override public void onPageFinished(WebView view, String url) {
                recoverOutboxOnce();
                /* The bundled 121 MB book pack can unpack/hash on first run. Let the chat render first;
                   it is background work and is not a prerequisite for opening the assistant. */
                if (!sufiPackScheduled && url != null && url.contains("index.html")) {
                    sufiPackScheduled = true;
                    view.postDelayed(new Runnable() { public void run() {
                        android.util.Log.i("NOVA_STARTUP", "sufi_pack_background_start_ms=" + (android.os.SystemClock.elapsedRealtime() - splashStart));
                        com.builder.htmlapp.sufi.SufiPackInstaller.ensureInBackground(MainActivity.this);
                    }}, 1500L);
                }
                /* نسخة التطوير بس: تشغيل الإيميوليتر بيطلب صورة إيصال تجريبية، فالصفحة بتستقبلها
                   كأنها مشاركة من تطبيق تاني — يعني نفس المسار اللي فتحي هيستخدمه، مش مسار مخترع.
                   في نسخة الإصدار الجزء ده مش موجود (BuildConfig.DEBUG). */
                /* onPageFinished بينده أكتر من مرة (صفحة فاضية، صفحة خطأ، بعدين index.html)، والمرة
                   الأولى بتضيع لأن مستندها بيتغيّر. فبنجرّب على كل مرة الصفحة الحقيقية تتحمّل،
                   والصفحة نفسها اللي بتمنع التكرار. */
                if (isDebuggableBuild() && url != null && (url.contains("app.html") || url.contains("index.html"))
                        && getIntent() != null && getIntent().getBooleanExtra("demoReceipt", false)) {
                    final long delay = getIntent().getLongExtra("demoReceiptSendAfterMs", 4000L);
                    view.postDelayed(new Runnable() { public void run() {
                        try {
                            byte[] b = readAll(MainActivity.this.getAssets().open("ocr/demo-receipt.jpg"));
                            String b64 = android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP);
                            /* الصفحة ممكن تكون لسه بتتحمّل لما السطر ده يشتغل، فبنستنى الاسم يظهر
                               بدل ما نبعت مرة واحدة على صفحة فاضية. */
                            String js = "(function t(n){if(window.__novaShared){window.__novaShared({name:'\u0627\u064a\u0635\u0627\u0644.jpg',"
                                + "image:'" + b64 + "',sendAfterMs:" + delay + ",demoOnce:true});"
                                + "}else if(n<60){setTimeout(function(){t(n+1);},500);}})(0)";
                            view.evaluateJavascript(js, new android.webkit.ValueCallback<String>() {
                                public void onReceiveValue(String v) {
                                    android.util.Log.i("NOVA_DEMO", "demo receipt handed to the page: " + v);
                                }
                            });
                        } catch (Throwable t) {
                            android.util.Log.e("NOVA_DEMO", "demo receipt failed: " + t);
                        }
                    }}, 2500);
                }
                /* نسخة التطوير بس: التطبيق ينزّل الموديل بنفسه (زي ما فتحي بيعمل)، عشان نختبر
                   مسار التنزيل الحقيقي بدل ما ندفع الملف من بره. */
                if (isDebuggableBuild() && url != null && (url.contains("app.html") || url.contains("index.html"))
                        && getIntent() != null && getIntent().getBooleanExtra("downloadModel", false)) {
                    view.postDelayed(new Runnable() { public void run() {
                        view.evaluateJavascript(
                            "(function t(n){if(typeof brainDl==='function'){brainDl();}"
                            + "else if(n<120){setTimeout(function(){t(n+1);},500);}"
                            + "else{console.log('nova-dl: no brainDl');}})(0)", null);
                    }}, 5000);
                }
                /* نسخة التطوير بس: عشر أسئلة عن نفسها للموديل المحلي، ردودها في لوج NOVA_SELF. */
                if (isDebuggableBuild() && url != null && (url.contains("app.html") || url.contains("index.html"))
                        && getIntent() != null && getIntent().getBooleanExtra("selfQuestions", false)) {
                    view.postDelayed(new Runnable() { public void run() {
                        view.evaluateJavascript(
                            "(function t(n){if(window.__novaSelfQuestions){window.__novaSelfQuestions();}"
                            + "else if(n<120){setTimeout(function(){t(n+1);},500);}})(0)", null);
                    }}, 4000);
                }
                view.evaluateJavascript(IMG_SHRINK_JS, null);
                view.evaluateJavascript(PULL_REFRESH_JS, null);
                view.evaluateJavascript(META_JS, null);
                if (splashView != null && !pageLoaded) {
                    pageLoaded = true;
                    long elapsed = android.os.SystemClock.elapsedRealtime() - splashStart;
                    android.util.Log.i("NOVA_STARTUP", "web_page_finished_ms=" + elapsed);
                    /* No artificial minimum splash duration: once the chat page has finished loading,
                       uncover it immediately. The old 1500 ms floor added delay even on fast phones. */
                    view.post(new Runnable() { public void run() { hideSplash(); } });
                }
            }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(android.webkit.PermissionRequest request) {
                if (!isTrustedCaller()) { request.deny(); return; }
                boolean wantCam = false, wantMic = false;
                for (String r : request.getResources()) {
                    if (r.equals(android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE)) { wantCam = true; }
                    if (r.equals(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE)) { wantMic = true; }
                }
                java.util.ArrayList<String> needed = new java.util.ArrayList<String>();
                if (Build.VERSION.SDK_INT >= 23) {
                    if (wantCam && checkSelfPermission("android.permission.CAMERA") != android.content.pm.PackageManager.PERMISSION_GRANTED) { needed.add("android.permission.CAMERA"); }
                    if (wantMic && checkSelfPermission("android.permission.RECORD_AUDIO") != android.content.pm.PackageManager.PERMISSION_GRANTED) { needed.add("android.permission.RECORD_AUDIO"); }
                }
                if (!needed.isEmpty()) {
                    /* طلب قديم لسه مستني: بنرفضه بدل ما نستبدله، وإلا الصفحة القديمة تفضل معلقة للأبد. */
                    if (pendingPermissionRequest != null) {
                        try { pendingPermissionRequest.deny(); } catch (Throwable ignored) { }
                        pendingPermissionRequest = null;
                    }
                    pendingPermissionRequest = request;
                    showToast("Allow camera/mic to run the test");
                    requestPermissions(needed.toArray(new String[0]), WEB_PERMISSION_REQUEST);
                    return;
                }
                /* The page is about to open the microphone. Anything this app still holds is let go
                   first: two recorders on one input is what NotReadableError means, and the page has
                   no way to free ours. */
                if (wantMic) { releaseMicForWebView(); }
                request.grant(request.getResources());
            }
            @Override public void onGeolocationPermissionsShowPrompt(String origin, android.webkit.GeolocationPermissions.Callback callback) {
                boolean local = origin != null && origin.startsWith("file://") && isTrustedCaller();
                boolean granted = Build.VERSION.SDK_INT < 23
                    || checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") == android.content.pm.PackageManager.PERMISSION_GRANTED;
                if (local && !granted && Build.VERSION.SDK_INT >= 23) {
                    pendingGeoCallback = callback;
                    pendingGeoOrigin = origin;
                    showToast("Allow location, then it will load");
                    requestPermissions(new String[]{"android.permission.ACCESS_FINE_LOCATION"}, GEO_PERMISSION_REQUEST);
                    return;
                }
                callback.invoke(origin, local && granted, false);
            }
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) { fileCallback.onReceiveValue(null); }
                fileCallback = callback;
                Intent intent = params.createIntent();
                try {
                    startActivityForResult(intent, FILE_REQUEST);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });
        w.setDownloadListener(new DownloadListener() {
            @Override public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimeType, long contentLength) {
                if (url.startsWith("blob:")) {
                    String js = "(function(){var x=new XMLHttpRequest();x.open('GET','" + url + "',true);x.responseType='blob';x.onload=function(){var r=new FileReader();r.onloadend=function(){Android.saveBlob(r.result.split(',')[1],'" + mimeType + "');};r.readAsDataURL(x.response);};x.send();})()";
                    w.evaluateJavascript(js, null);
                    return;
                }
                try {
                    String name = URLUtil.guessFileName(url, contentDisposition, mimeType);
                    DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                    req.setMimeType(mimeType);
                    String cookies = CookieManager.getInstance().getCookie(url);
                    if (cookies != null) { req.addRequestHeader("Cookie", cookies); }
                    req.addRequestHeader("User-Agent", userAgent);
                    req.setTitle(name);
                    req.setDescription("Downloading file");
                    req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                    DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                    if (dm != null) { dm.enqueue(req); }
                    Toast.makeText(MainActivity.this, "Downloading " + name, Toast.LENGTH_LONG).show();
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Download failed", Toast.LENGTH_LONG).show();
                }
            }
        });
        // Nova Telegram bridge: text in, text out. Commands reach the web layer only.
        NovaTelegram tg = NovaTelegram.get(MainActivity.this);
        tg.attach(w, this::isTrustedCaller);
        final com.builder.htmlapp.engine.asr.AsrBridge abr = com.builder.htmlapp.engine.asr.AsrBridge.INSTANCE;
        // The bridge owns the engine and brings it up on first use; here it only gets the app context.
        try { abr.attach(MainActivity.this); } catch (Throwable ignored) {}
        abr.setSink(new com.builder.htmlapp.engine.asr.AsrBridge.Sink() {
            public void post(final String json) {
                if (w == null) { return; }
                final String js = "window.__onAsrText && window.__onAsrText(" + jsQuoteBig(json == null ? "" : json) + ")";
                w.post(new Runnable() { public void run() { w.evaluateJavascript(js, null); }});
            }
        });
        // Named local on purpose: the native-TTS inject step asserts exactly one
        // "w.addJavascriptInterface(new Object() {" in this file, so every new bridge goes through a name.
        final Object novaVoice = new Object() {
            /* الصفحة والبوت: «الرد من البوت» كان إعداد في الشل بس، فالصفحة كانت بترد من
               Gemini وهو مختار البوت. الاتنين هنا بيقروا نفس المفتاح ونفس عقد /chat. */
            @JavascriptInterface public String answerSource() {
                if (!isTrustedCaller()) { return "model"; }
                return com.builder.htmlapp.nativeui.BotBridge.INSTANCE.source(MainActivity.this);
            }

            @JavascriptInterface public String chat(String payload) {
                if (!isTrustedCaller()) { return com.builder.htmlapp.nativeui.BotBridge.INSTANCE.denied(); }
                return com.builder.htmlapp.nativeui.BotBridge.INSTANCE.chat(MainActivity.this, payload);
            }

            @JavascriptInterface public String asrStatus() {
                if (!isTrustedCaller()) { return "{}"; }
                return abr.statusJson();
            }
            @JavascriptInterface public boolean asrMetered() {
                if (!isTrustedCaller()) { return false; }
                return abr.metered(MainActivity.this);
            }
            @JavascriptInterface public void asrDownload() {
                if (!isTrustedCaller()) { return; }
                if (com.builder.htmlapp.net.NovaNet.isOffline(MainActivity.this)) {
                    final String offJs = "window.__onAsrDone && window.__onAsrDone(false," +
                        jsQuote(com.builder.htmlapp.net.NovaNet.refuse("تنزيل التفريغ")) + ")";
                    if (w != null) { w.post(new Runnable() { public void run() { w.evaluateJavascript(offJs, null); }}); }
                    return;
                }
                gatePush(com.builder.htmlapp.engine.NovaGate.invoke("download_model",
                    com.builder.htmlapp.engine.NovaGate.args("model", "asr"),
                    new com.builder.htmlapp.engine.Commit() { public boolean run() { return startAsrDownload(); } }));
            }
            @JavascriptInterface public boolean asrStart() {
                if (!isTrustedCaller()) { return false; }
                try { return abr.startRecord(); } catch (Throwable e) { return false; }
            }
            /** Why the last asrStart() refused, so the page says it instead of a generic line. */
            @JavascriptInterface public String asrWhy() {
                if (!isTrustedCaller()) { return ""; }
                return abr.getLastError();
            }
            @JavascriptInterface public void asrStop() {
                if (!isTrustedCaller()) { return; }
                try { abr.stopAsync(); } catch (Throwable e) {
                    if (w == null) { return; }
                    final String js = "window.__onAsrText && window.__onAsrText(" + jsQuoteBig("{\"ok\":false,\"note\":\"التفريغ فشل.\"}") + ")";
                    w.post(new Runnable() { public void run() { w.evaluateJavascript(js, null); }});
                }
            }
            @JavascriptInterface public void asrCancel() {
                if (!isTrustedCaller()) { return; }
                try { abr.cancel(); } catch (Throwable e) { }
            }
            /* ---- محرك الصوت وسرعته وفحصه ----
               الصفحة بتنادي الخمسة دول على NovaVoice من زمان، والجسر ماكانش فيهم، فاختيار المحرك
               والسرعة كان بيتبلّع في try/catch الصفحة وماكانش بيوصل للتطبيق خالص. */
            @JavascriptInterface public String ttsEnginesJson() {
                if (!isTrustedCaller()) { return "[]"; }
                try { return speech().enginesJson(); } catch (Throwable e) { return "[]"; }
            }
            @JavascriptInterface public void setTtsEngine(String name) {
                if (!isTrustedCaller()) { return; }
                try { speech().setEngine(name == null ? "" : name); } catch (Throwable e) { }
            }
            @JavascriptInterface public float ttsRate() {
                if (!isTrustedCaller()) { return 1f; }
                try { return speech().speechRate(); } catch (Throwable e) { return 1f; }
            }
            @JavascriptInterface public void setTtsRate(float rate) {
                if (!isTrustedCaller()) { return; }
                try { speech().setRate(rate); } catch (Throwable e) { }
            }
            /* بيقيس بدل ما بيسأل: بيتكلم جملة معروفة، وبعد ٣ ثواني بيبعت اللي اتقاس لـ__onAudioProbe. */
            @JavascriptInterface public void audioSelfTest() {
                if (!isTrustedCaller()) { return; }
                final com.builder.htmlapp.speech.NovaSpeech sp;
                try { sp = speech(); } catch (Throwable e) { return; }
                try { sp.probe(); } catch (Throwable e) { }
                try { sp.speakSystem("فحص الصوت شغال، واحد اتنين تلاتة."); } catch (Throwable e) { }
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                    public void run() {
                        String line, audioLine;
                        try {
                            line = "المحرك: " + sp.engineName() + " · الحالة: " + sp.state()
                                 + " · اتكلم " + sp.spokenCount() + " مرة"
                                 + (sp.error() == null || sp.error().isEmpty() ? "" : " · خطأ: " + sp.error());
                        } catch (Throwable e) { line = "الفحص ماقدرش يقرا النتيجة."; }
                        try { audioLine = sp.lastReportJson(); } catch (Throwable e) { audioLine = ""; }
                        if (w == null) { return; }
                        final String payload = "{\"line\":\"" + line.replace("\"", "") + "\",\"audioLine\":\""
                                + audioLine.replace("\"", "") + "\"}";
                        w.post(new Runnable() { public void run() {
                            w.evaluateJavascript("window.__onAudioProbe && window.__onAudioProbe(" + jsQuoteBig(payload) + ")", null);
                        }});
                    }
                }, 3000);
            }
        };
        w.addJavascriptInterface(novaVoice, "NovaVoice");
        // Avatar model: the pinned VRM on disk, handed to the page in chunks. No CDN at render time.
        final com.builder.htmlapp.engine.avatar.AvatarBridge avb = com.builder.htmlapp.engine.avatar.AvatarBridge.INSTANCE;
        final Object novaAvatar = new Object() {
            @JavascriptInterface public String avStatus() {
                if (!isTrustedCaller()) { return "{}"; }
                try { return avb.statusJson(MainActivity.this); } catch (Throwable e) { return "{}"; }
            }
            @JavascriptInterface public String avChunk(long off, int len) {
                if (!isTrustedCaller()) { return ""; }
                try { return avb.chunkB64(MainActivity.this, off, len); } catch (Throwable e) { return ""; }
            }
            @JavascriptInterface public void avDownload() {
                if (!isTrustedCaller()) { return; }
                gatePush(com.builder.htmlapp.engine.NovaGate.invoke("download_model",
                    com.builder.htmlapp.engine.NovaGate.args("model", "avatar"),
                    new com.builder.htmlapp.engine.Commit() { public boolean run() { return startAvatarDownload(); } }));
            }
        };
        w.addJavascriptInterface(novaAvatar, "NovaAvatar");
        w.addJavascriptInterface(tg, "NovaTg");
        // Theme layer. The page paints; this remembers the choice and owns the system bars.
        themeBridge = new com.builder.htmlapp.theme.NovaThemeBridge(MainActivity.this, this::isTrustedCaller);
        w.addJavascriptInterface(themeBridge, "NovaTheme");
        // On-device brain. Everything behind this name is local: the pinned GGUF file, its download,
        // and the answers that never leave the phone.
        final com.builder.htmlapp.localbrain.NovaBrain novaBrain =
                new com.builder.htmlapp.localbrain.NovaBrain(MainActivity.this, w, this::isTrustedCaller);
        w.addJavascriptInterface(novaBrain, "NovaBrain");
        // خدمة التنزيل بتشتغل خارج الـActivity، فلازم تلاقي الـWebView عشان تبلّغ الصفحة.
        com.builder.htmlapp.localbrain.NovaBrain.attachWeb(w);
        // «الكمبيوتر»: برنامج على نفس شبكة الواي فاي، إقران بكود، وكل طلب موقّع بـHMAC.
        // أي عملية ليها أثر بترجع pending، والموافقة قرار المستخدم على الموبايل مش قرار الجسر.
        w.addJavascriptInterface(new com.builder.htmlapp.desktop.NovaDesktopBridge(MainActivity.this, this::isTrustedCaller), "NovaDesktop");
        // ذاكرة محلية للبحث: نسخة من الرسايل في SQLite جانب IndexedDB. القراءة والكتابة من الصفحة،
        // والفشل هنا معناه النسخة ناقصة بس — المحادثة نفسها في مكانها.
        w.addJavascriptInterface(new com.builder.htmlapp.localbrain.NovaRecall(MainActivity.this, this::isTrustedCaller), "NovaRecall");
        // طبقة الذاكرة المستقلة: index/search/status. الترتيب محلي ← سحابة ← نص، والـstatus بيقول
        // مين اللي رد. موديل التضمين مش في الـAPK: بينزّل مرة على الجهاز ومتحقّق بالبصمة.
        w.addJavascriptInterface(new com.builder.htmlapp.localbrain.MemoryBridge(MainActivity.this, this::isTrustedCaller), "NovaMemory");
        // بوابة الـAPK: قراءة نسخة/توقيع/صفحة الملف اللي الصفحة عايزة تسطّبه، من التطبيق نفسه.
        // قراءة بس — التسطيب لسه قرار الصفحة ودوسة فتحي.
        w.addJavascriptInterface(new com.builder.htmlapp.apk.NovaApk(MainActivity.this, this::isTrustedCaller), "NovaApk");
        // «نوفا يشوف»: قراءة صورة على الموبايل من غير نت ومن غير مفتاح. الموديل في الـassets،
        // والصفحة بتسأل، والمهمة بتشتغل على خيط لوحده عشان الصفحة تفضل بترسم وهي مستنية.
        w.addJavascriptInterface(new com.builder.htmlapp.ocr.NovaVision(MainActivity.this, this::isTrustedCaller), "NovaVision");
        // «مكتبة سلمى»: بحث عربي في الكتب اللي على الجهاز. القاعدة نفسها مش في الـAPK —
        // بتتنزّل مرة على الجهاز، وكل علم له جدول بحث لوحده. القراءة بس: مفيش كتابة هنا.
        knowledgeBridge = new com.builder.htmlapp.knowledge.KnowledgeBridge(
                MainActivity.this, this::isTrustedCaller);
        w.addJavascriptInterface(knowledgeBridge, "NovaKnowledge");
        // «الشريط الحي»: إشعار دائم في الستاتس بار بيتحرك مع المهمة وبيختفي لما تخلص. لو الموبايل
        // مش هيوريه (أندرويد 13 من غير إذن، أو القناة مقفولة) الصفحة بترسمه بنفسها — مش بتسكت.
        // نسخة التطوير بس: الصفحة بتكتب سطور لوج عشان الإيميوليتر يقرا ردود الموديل المحلي.
        if (isDebuggableBuild()) { w.addJavascriptInterface(new com.builder.htmlapp.SelfLog(), "NovaSelfLog"); }
        w.addJavascriptInterface(new com.builder.htmlapp.band.NovaBandBridge(
                new com.builder.htmlapp.band.LiveBand(MainActivity.this), this::isTrustedCaller), "NovaBand");
        // عقد نتيجة الأداة: الصفحة بتقول الأداة رجّعت إيه، والمتحقّق هو اللي يقول يعني إيه.
        w.addJavascriptInterface(new com.builder.htmlapp.engine.contract.NovaContractBridge(
                MainActivity.this, this::isTrustedCaller), "NovaContract");
        // بوابة الموافقة: كل فعل من الصفحة بيعدي عليها. القواعد الدايمة في SharedPreferences،
        // وكل قرار بيتسجل في nova-gate.jsonl. لو ما اتركّبتش، كل فعل بيترفض.
        com.builder.htmlapp.engine.NovaGate.install(
            new com.builder.htmlapp.engine.GateLoad() {
                public String read() { return getSharedPreferences("nova_gate", 0).getString("rules", ""); }
            },
            new com.builder.htmlapp.engine.GateSave() {
                public void write(String text) {
                    getSharedPreferences("nova_gate", 0).edit().putString("rules", text).apply();
                }
            },
            new com.builder.htmlapp.engine.ActionLog(new java.io.File(getFilesDir(), "nova-gate.jsonl"), 200)
        );
        // Privilege bridge: wireless-debugging pairing, the permission manager and the Labs tools.
        // The first thing every method does is ask TrustedCaller whether the page is ours - the same
        // gate the other bridges take at attach time, not a policy of its own. What gets through then
        // lands on Access, which refuses anything outside AccessPolicy before it reaches the shell,
        // and writes what it did to the audit log.
        w.addJavascriptInterface(new com.builder.htmlapp.access.AccessApi(MainActivity.this, this::isTrustedCaller), "NovaBridge");
        w.addJavascriptInterface(new LifecycleBridge(), "NovaLifecycleNative");
        /* نوفا سامعاك من الصفحة: مفتاح تشغيل وحالة. الشغل كله في الخدمة، والجسر مجرد باب. */
        w.addJavascriptInterface(new com.builder.htmlapp.voice.VoiceBridge(MainActivity.this), "VoiceMode");
        // Resume the bot after a restart, لكن بالاختيار نفسه اللي بيحكم الخدمة: توكن محفوظ لوحده مش إذن.
        if (NovaAliveService.tgWanted(MainActivity.this)) { tg.startPolling(); }
        /* NativeTts is an optional build-time class: native-tts/ is copied into the tree by the
           build, not committed. Registering it by name keeps this file compiling with or without
           it, and stops the workflow from patching this source with a text replacement. */
        try {
            Class<?> nt = Class.forName("com.builder.htmlapp.NativeTts");
            Object inst = nt.getConstructor(android.app.Activity.class, android.webkit.WebView.class)
                            .newInstance(MainActivity.this, w);
            w.addJavascriptInterface(inst, "NativeTts");
        } catch (Throwable ignored) {}
        w.addJavascriptInterface(new Object() {
            /**
             * What is actually installed, read from the package manager instead of from the page.
             *
             * The page's own version string is the WEB bundle's version, which an OTA can carry ahead
             * of the APK underneath it. When a bridge or a native library looks missing on the phone,
             * this is the line that says whether the running native code is the build being blamed:
             * the installed versionCode, the real native library directory, whether the pairing
             * library is a file in it, and whether the native voice class exists in this APK.
             */
            @JavascriptInterface public String buildInfo() {
                if (!isTrustedCaller()) { return "{}"; }
                try {
                    org.json.JSONObject o = new org.json.JSONObject();
                    try {
                        android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                        o.put("versionCode", (Build.VERSION.SDK_INT >= 28) ? pi.getLongVersionCode() : (long) pi.versionCode);
                        o.put("versionName", pi.versionName == null ? "" : pi.versionName);
                    } catch (Throwable t) {
                        o.put("versionCode", -1L);
                    }
                    try {
                        String dir = getApplicationInfo().nativeLibraryDir;
                        o.put("nativeLibDir", dir == null ? "" : dir);
                        o.put("spake2", dir != null && new java.io.File(dir, "libspake2.so").isFile());
                        o.put("llama", dir != null && new java.io.File(dir, "libnova_llama.so").isFile());
                    } catch (Throwable t) {
                        o.put("spake2", false);
                    }
                    boolean ttsClass = false;
                    try { Class.forName("com.builder.htmlapp.NativeTts"); ttsClass = true; } catch (Throwable ignored) {}
                    o.put("nativeTtsClass", ttsClass);
                    return o.toString();
                } catch (Throwable t) {
                    return "{}";
                }
            }
            /**
             * نوفا تقرا ملفاتها هي من جوه التطبيق: الصفحة، السكربتات، المانيفست، قايمة الأدوات.
             * قراءة بس — الكود المثبت ما بيتكتبش عليه أبدًا. الاقتراح بيتكتب في الشات، والتنفيذ
             * بيعدي على مراجعة وبناء جديد.
             */
            @JavascriptInterface public String readAsset(String path) {
                if (!isTrustedCaller()) { return ""; }
                if (path == null) { return ""; }
                String p = path.trim();
                if (p.length() == 0 || p.length() > 200) { return ""; }
                if (p.startsWith("/") || p.contains("..")) { return ""; }
                java.io.InputStream in = null;
                try {
                    in = getAssets().open(p);
                    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[64 * 1024];
                    int r, n = 0;
                    while ((r = in.read(buf)) > 0) {
                        out.write(buf, 0, r);
                        n += r;
                        if (n > 4 * 1024 * 1024) { break; }
                    }
                    return out.toString("UTF-8");
                } catch (Throwable t) {
                    return "";
                } finally {
                    try { if (in != null) { in.close(); } } catch (Throwable ignored) {}
                }
            }

            /**
             * السجل: كل عنصر في التطبيق بمعرّف ثابت (شاشة، زرار، أداة، جسر، إعداد، صلاحية).
             *
             * ليه دالة لوحدها وreadAsset مش كفاية: readAsset بيرجّع بايتات زي ما هي، فسجل بايظ
             * أو ناقص كان هيوصل للصفحة كأنه سليم. هنا السجل بيتقرا ويتحقق منه في الكوتلن الأول
             * (معرّف مكرر، عنصر بلا وظيفة، نسخة مش صالحة)، والصفحة بتاخد ملخّص + عدّاد + أسباب.
             */
            @JavascriptInterface public String registry() {
                if (!isTrustedCaller()) { return "{}"; }
                com.builder.htmlapp.registry.NovaRegistry.Loaded l = registryLoaded();
                try {
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("ok", !l.getEntries().isEmpty() && l.problems().isEmpty());
                    o.put("entries", l.getEntries().size());
                    o.put("broken", l.getBroken());
                    o.put("dropped", new org.json.JSONArray(l.getDropped()));
                    o.put("problems", new org.json.JSONArray(l.problems()));
                    return o.toString();
                } catch (Throwable t) {
                    return "{}";
                }
            }

            /** عنصر واحد بمعرّفه، أو {} لو المعرّف مش في السجل. */
            @JavascriptInterface public String registryEntry(String id) {
                if (!isTrustedCaller()) { return "{}"; }
                String want = id == null ? "" : id.trim();
                if (want.length() == 0 || want.length() > 120) { return "{}"; }
                com.builder.htmlapp.registry.NovaRegistry.Entry e = registryLoaded().byId(want);
                if (e == null) { return "{}"; }
                try {
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("id", e.getId());
                    o.put("kind", e.getKind());
                    o.put("surface", e.getSurface());
                    o.put("title_ar", e.getTitleAr());
                    o.put("owner", e.getOwner());
                    o.put("function", e.getFunction());
                    o.put("state", e.getState());
                    o.put("version", e.getVersion());
                    o.put("test_refs", new org.json.JSONArray(e.getTestRefs()));
                    return o.toString();
                } catch (Throwable t) {
                    return "{}";
                }
            }

            @JavascriptInterface public void share(String text) {
                if (!isTrustedCaller()) { return; }
                final String body = text == null ? "" : text;
                gatePush(com.builder.htmlapp.engine.NovaGate.invoke("share",
                    com.builder.htmlapp.engine.NovaGate.args("text", body),
                    new com.builder.htmlapp.engine.Commit() { public boolean run() { return false; } },
                    new com.builder.htmlapp.engine.DraftSink() {
                        public void hand(com.builder.htmlapp.engine.SendDraft d) { openSendComposer(d); }
                    }));
            }
            /** Returns "shown" or "permission": on 33+ with the permission refused the notification is
             *  held back and the dialog is opened, so the tool must not say it was posted. */
            @JavascriptInterface public String notify(String title, String body) {
                if (!isTrustedCaller()) { return "untrusted"; }
                if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    pendingNotification = new String[]{title, body};
                    ensureNotificationPermission();
                    showToast("Allow notifications, it will appear right after");
                    return "permission";
                }
                postNotification(title, body);
                showToast("Notification posted");
                return "shown";
            }
            @JavascriptInterface public void saveBlob(final String base64, final String mimeType) {
                if (!isTrustedCaller()) { return; }
                gatePush(com.builder.htmlapp.engine.NovaGate.invoke("save_file",
                    com.builder.htmlapp.engine.NovaGate.args("mime", mimeType == null ? "" : mimeType),
                    new com.builder.htmlapp.engine.Commit() {
                        public boolean run() { return saveBlobNow(base64, mimeType, null) != null; }
                    }));
            }
            /**
             * The same save, with the name he asked for, answering with the full path. create_file
             * used to get nothing back: the file landed as «download-1699999999.txt» while the tool
             * told him the name it asked for, and it could not read back what it just wrote.
             */
            @JavascriptInterface public String saveBlobNamed(final String base64, final String mimeType, final String fileName) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                final String[] out = new String[] { "" };
                com.builder.htmlapp.engine.NovaOutcome r = com.builder.htmlapp.engine.NovaGate.invoke("save_file",
                    com.builder.htmlapp.engine.NovaGate.args("mime", mimeType == null ? "" : mimeType),
                    new com.builder.htmlapp.engine.Commit() {
                        public boolean run() { out[0] = saveBlobNow(base64, mimeType, fileName); return out[0] != null; }
                    });
                if (!(r instanceof com.builder.htmlapp.engine.NovaOutcome.Ran)) {
                    return "{\"ok\":false,\"why\":\"البوابة منعت حفظ الملف\"}";
                }
                return out[0] == null ? "{\"ok\":false,\"why\":\"مفيش نتيجة من الحفظ\"}" : out[0];
            }
            /**
             * A backup of everything the chat holds, written to Downloads with a dated name and the
             * name returned, so the tool can tell him what it made instead of guessing. Writing is a
             * save_file in the catalog, so it passes the same gate as any other write.
             */
            @JavascriptInterface public String saveBackup(final String b64) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                final String[] out = new String[] { "" };
                com.builder.htmlapp.engine.NovaOutcome r = com.builder.htmlapp.engine.NovaGate.invoke("save_file",
                    com.builder.htmlapp.engine.NovaGate.args("mime", "application/json"),
                    new com.builder.htmlapp.engine.Commit() {
                        public boolean run() { out[0] = writeBackup(b64); return true; }
                    });
                if (!(r instanceof com.builder.htmlapp.engine.NovaOutcome.Ran)) {
                    return "{\"ok\":false,\"why\":\"البوابة منعت حفظ النسخة\"}";
                }
                return out[0] == null ? "{\"ok\":false,\"why\":\"مفيش نتيجة من الحفظ\"}" : out[0];
            }

            /**
             * حقول الشاشة القابلة للكتابة (اسم وتلميح وهل خانة سر). قراءة بس: مفيش قيم ومفيش كتابة.
             * الكتابة نفسها فعل منفصل بيعدي على بوابة الموافقة، وخانة السر بتترفض في الخدمة نفسها.
             */
            @JavascriptInterface public String formFields() {
                if (!isTrustedCaller()) { return "[]"; }
                try {
                    NovaAccessibilityService svc = NovaAccessibilityService.instance;
                    return svc == null ? "[]" : svc.formFieldsJson(40);
                } catch (Exception e) {
                    return "[]";
                }
            }

            /**
             * كتابة في خانة جوه تطبيق تاني. كل نداء فعل لوحده: بوابة الموافقة بتسأل كل مرة
             * (تصنيف أوامر)، والكتابة بتحصل بعد الموافقة بس. الخدمة بترفض خانة مش في الشجرة
             * الحالية أو خانة سر، والنتيجة بترجع بالسوري للصفحة.
             */
            @JavascriptInterface public String formType(final String fieldId, final String value) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"code\":\"untrusted\",\"why\":\"المتصل مش موثوق\"}"; }
                final String[] out = new String[] { "" };
                /* المستخدم لازم يشوف اللي هيتكتب قبل ما يوافق: أول ٤٠ حرف، وبعدها «…» لو فيه باقي.
                   القيم السرية مش بتوصل هنا أصلاً لأن الخطة بتشيلها قبل الجسر. */
                String preview = value == null ? "" : value.trim();
                if (preview.length() > 40) { preview = preview.substring(0, 40) + "…"; }
                com.builder.htmlapp.engine.NovaOutcome r = com.builder.htmlapp.engine.NovaGate.invoke(
                    com.builder.htmlapp.engine.NovaCatalog.TYPE_INTO_FIELD,
                    com.builder.htmlapp.engine.NovaGate.args("field", fieldId == null ? "" : fieldId, "يكتب", preview),
                    new com.builder.htmlapp.engine.Commit() {
                        public boolean run() {
                            NovaAccessibilityService svc = NovaAccessibilityService.instance;
                            out[0] = svc == null ? "notfound" : svc.typeIntoField(fieldId, value);
                            return true;
                        }
                    });
                if (!(r instanceof com.builder.htmlapp.engine.NovaOutcome.Ran)) {
                    return "{\"ok\":false,\"code\":\"ask\",\"why\":\"محتاج موافقتك على الكتابة\"}";
                }
                String code = out[0] == null || out[0].isEmpty() ? "failed" : out[0];
                String why = "ok".equals(code) ? ""
                        : "secret".equals(code) ? "الخانة دي اكتبها إنت"
                        : "notfound".equals(code) ? "مش لاقي الخانة في الشاشة الحالية"
                        : "policy".equals(code) ? "الشاشة دي محمية"
                        : "blocked".equals(code) ? "التطبيق ده مش في القائمة المسموحة في «تحكم نوفا»"
                        : "الكتابة فشلت";
                return "{\"ok\":" + "ok".equals(code) + ",\"code\":\"" + code + "\",\"why\":\"" + why + "\"}";
            }

            /** Can this app read a path directly, or does it need the picker? Answered, not guessed. */
            @JavascriptInterface public String filesAccess() {
                if (!isTrustedCaller()) { return "{\"can\":false,\"why\":\"المتصل مش موثوق\"}"; }
                return "{\"can\":" + canReadAllFiles() + "}";
            }

            /**
             * Read a text file the app can actually reach. The path is resolved before anything is
             * opened (a bare name, /sdcard, a folder), and the answer names which of the four things
             * went wrong instead of calling all of them «مفيش ملف».
             */
            @JavascriptInterface public String readFile(final String path) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"code\":\"untrusted\",\"why\":\"المتصل مش موثوق\"}"; }
                final String p = path == null ? "" : path.trim();
                if (p.isEmpty()) {
                    return "{\"ok\":false,\"code\":\"bad_path\",\"why\":\"محتاج مسار الملف\","
                        + "\"hint\":\"نادِ read_file من غير مسار وأنا أفتح لك منتقي الملفات\"}";
                }
                /* The app's own folders and the files it ships inside itself need no permission;
                   anything else does, and saying which permission is the difference between
                   «مفيش ملف» and the truth. The asset check runs first: a page file the app carries
                   must never be refused for a storage permission it does not need. */
                final boolean assetPath = !com.builder.htmlapp.NovaFilePaths.isContentUri(p)
                    && !p.startsWith("/") && readAssetText(p) != null;
                if (com.builder.htmlapp.NovaFilePaths.needsStoragePermission(p,
                        com.builder.htmlapp.NovaFilePaths.isContentUri(p), isInsideAppStorage(p),
                        assetPath, canReadAllFiles())) {
                    return readFileNoPermission();
                }
                final String[] out = new String[] { "" };
                com.builder.htmlapp.engine.NovaOutcome r = com.builder.htmlapp.engine.NovaGate.invoke("read_file",
                    com.builder.htmlapp.engine.NovaGate.args("path", p),
                    new com.builder.htmlapp.engine.Commit() {
                        public boolean run() { out[0] = readFileNow(p, null, null); return true; }
                    });
                if (!(r instanceof com.builder.htmlapp.engine.NovaOutcome.Ran)) {
                    return "{\"ok\":false,\"code\":\"denied\",\"why\":\"البوابة منعت قراءة الملف\"}";
                }
                return out[0] == null ? "{\"ok\":false,\"code\":\"tool_error\",\"why\":\"مفيش نتيجة من القراءة\"}" : out[0];
            }

            /**
             * Open the picker for a backup file. Same picker, same callback, but the read keeps the
             * whole file instead of the 12k preview read_file uses, because a backup of a few
             * thousand messages does not fit in a preview and a half-read backup is not a backup.
             */
            @JavascriptInterface public String restoreFile() {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivityForResult(i, RESTORE_FILE_REQUEST);
                    return "{\"ok\":true}";
                } catch (Throwable t) {
                    return "{\"ok\":false,\"why\":\"مقدرتش أفتح منتقي الملفات: " + t.getClass().getSimpleName() + "\"}";
                }
            }

            /**
             * استيراد قاعدة الكتب: بيفتح منتقي الملفات، والملف المختار بيتنسخ بالبلوكات جوه
             * مساحة التطبيق (مش بيدخل الرام ومش بيطلع لأي سيرفر). الرد في window.__onKnowledgeImport.
             */
            @JavascriptInterface public String importKnowledgeDb() {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                if (knowledgeBridge == null) { return "{\"ok\":false,\"why\":\"جسر قاعدة الكتب مش متحمّل\"}"; }
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/octet-stream", "application/x-sqlite3", "application/vnd.sqlite3"});
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivityForResult(i, IMPORT_DB_REQUEST);
                    return "{\"ok\":true}";
                } catch (Throwable t) {
                    return "{\"ok\":false,\"why\":\"مقدرتش أفتح منتقي الملفات: " + t.getClass().getSimpleName() + "\"}";
                }
            }

            /**
             * صفحة التطبيق الأصلية كنص (assets/www/app.html). محتاجة في الرجوع: أول تحديث صغير
             * بيتم على صفحة الـAPK نفسها، ومن غير النص ده مفيش حاجة تتخزّن كنسخة سابقة —
             * والزرار كان بيقول «رجعت لصفحة الأصل» بدل «رجعت للنسخة اللي قبله».
             * قراءة من الأصول مرة واحدة، ومفيش أي كتابة ولا شبكة.
             */
            @JavascriptInterface public String otaAppPage() {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                try {
                    java.io.InputStream in = getAssets().open("www/app.html");
                    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(1 << 20);
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); }
                    in.close();
                    String html = out.toString("UTF-8");
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("ok", html.length() > 50000);
                    o.put("bytes", html.length());
                    o.put("html", html);
                    return o.toString();
                } catch (Throwable t) {
                    return "{\"ok\":false,\"why\":\"" + t.getClass().getSimpleName() + "\"}";
                }
            }

            /** Open the system file picker; the answer arrives at window.__onPickedFile. */
            @JavascriptInterface public String pickFile() {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivityForResult(i, READ_FILE_REQUEST);
                    return "{\"ok\":true}";
                } catch (Throwable t) {
                    return "{\"ok\":false,\"why\":\"مقدرتش أفتح منتقي الملفات: " + t.getClass().getSimpleName() + "\"}";
                }
            }

            /**
             * Resolve an app the way a person says it: the label in Arabic or English, not the
             * package. Uses the same matcher the Arabic command router already uses, and answers
             * with the package when it is sure, or with the closest installed names when it is not.
             */
            /**
             * كل التطبيقات المتسطة: الاسم الظاهر + معرّف الحزمة، JSON واحد.
             * فتحي (٢٤ ديسمبر): «عايزها تعرف التطبيقات اللي على الهاتف» — القايمة كلها مش
             * تطبيق واحد. نفس مصدر findApp (ArabicRouter.appsFor) عشان الاتنين ما يختلفوش،
             * واللي بيقراها الصفحة بتعرضها وبتفتح منها. مفيش فلترة ولا عيّنة هنا.
             */
            @JavascriptInterface public String listApps() {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                try {
                    java.util.List<com.builder.htmlapp.engine.AppEntry> apps =
                        com.builder.htmlapp.ArabicRouter.INSTANCE.appsFor(MainActivity.this);
                    org.json.JSONArray arr = new org.json.JSONArray();
                    for (com.builder.htmlapp.engine.AppEntry a : apps) {
                        org.json.JSONObject o = new org.json.JSONObject();
                        o.put("label", a.getLabel());
                        o.put("pkg", a.getPkg());
                        arr.put(o);
                    }
                    org.json.JSONObject out = new org.json.JSONObject();
                    out.put("ok", true);
                    out.put("count", apps.size());
                    out.put("apps", arr);
                    return out.toString();
                } catch (Throwable t) {
                    return "{\"ok\":false,\"why\":\"قراءة التطبيقات فشلت: " + t.getClass().getSimpleName() + "\"}";
                }
            }

            @JavascriptInterface public String findApp(final String name) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                final String q = name == null ? "" : name.trim();
                if (q.isEmpty()) { return "{\"ok\":false,\"why\":\"مفيش اسم أدوّر عليه\"}"; }
                try {
                    java.util.List<com.builder.htmlapp.engine.AppEntry> apps =
                        com.builder.htmlapp.ArabicRouter.INSTANCE.appsFor(MainActivity.this);
                    com.builder.htmlapp.engine.AppEntry best =
                        com.builder.htmlapp.engine.ArabicParser.INSTANCE.matchApp(q, apps);
                    org.json.JSONObject o = new org.json.JSONObject();
                    if (best != null) {
                        o.put("ok", true);
                        o.put("pkg", best.getPkg());
                        o.put("label", best.getLabel());
                        return o.toString();
                    }
                    org.json.JSONArray arr = new org.json.JSONArray();
                    for (com.builder.htmlapp.engine.AppEntry a :
                        com.builder.htmlapp.engine.ArabicParser.INSTANCE.appCandidates(q, apps, 5)) {
                        arr.put(a.getLabel() + "|" + a.getPkg());
                    }
                    o.put("ok", false);
                    o.put("why", "مفيش تطبيق متسطب اسمه قريب من «" + q + "»");
                    o.put("suggestions", arr);
                    o.put("installed", apps.size());
                    return o.toString();
                } catch (Throwable t) {
                    return "{\"ok\":false,\"why\":\"قراءة التطبيقات فشلت: " + t.getClass().getSimpleName() + "\"}";
                }
            }

            /**
             * A voice note: PCM 16-bit mono 48 kHz in, an Ogg/Opus file out, and the same bytes back
             * so the page can drop a playable audio message into the chat. It touches neither the
             * microphone nor the speaking path — this is Nova's own voice, synthesised by the page.
             * Writing a file is a save_file in the catalog, so it passes the same gate as any other
             * write, and every failure names itself instead of returning a note that does not exist.
             */
            @JavascriptInterface public String voiceNote(final String pcmB64, final int sampleRate, final int samples) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                final String[] out = new String[] { "" };
                com.builder.htmlapp.engine.NovaOutcome r = com.builder.htmlapp.engine.NovaGate.invoke("save_file",
                    com.builder.htmlapp.engine.NovaGate.args("mime", "audio/ogg"),
                    new com.builder.htmlapp.engine.Commit() {
                        public boolean run() { out[0] = writeVoiceNote(pcmB64, sampleRate, samples); return true; }
                    });
                if (!(r instanceof com.builder.htmlapp.engine.NovaOutcome.Ran)) {
                    return "{\"ok\":false,\"why\":\"البوابة منعت حفظ النوت\"}";
                }
                return out[0] == null ? "{\"ok\":false,\"why\":\"مفيش نتيجة من الترميز\"}" : out[0];
            }

            @JavascriptInterface public void openControl() {
                if (!isTrustedCaller()) { return; }
                MainActivity.this.runOnUiThread(new Runnable() { public void run() { startActivity(new Intent(MainActivity.this, NovaControlActivity.class)); } });
            }
            @JavascriptInterface public void lockApp() {
                if (!isTrustedCaller()) { return; }
                runOnUiThread(new Runnable() { public void run() { showLock(); }});
            }
            @JavascriptInterface public String sufiSearch(String query, int limit, boolean phrase) {
                if (!isTrustedCaller()) { return "{\"ready\":false,\"hits\":[]}"; }
                return com.builder.htmlapp.sufi.SufiStore.searchJson(MainActivity.this, query, limit, phrase);
            }
            @JavascriptInterface public String sufiRecall(String query, int limit) {
                if (!isTrustedCaller()) { return "{\"ready\":false,\"kind\":\"none\",\"hits\":[]}"; }
                return com.builder.htmlapp.sufi.SufiStore.recallJson(MainActivity.this, query, limit);
            }
            /**
             * نسخ مفاتيح المهارات من الصفحة للكوتلن. قراية بس: الصفحة بتبعت اللي عندها، والكوتلن
             * بيكتبه في مخزنه وبعدين يعلّم إنه استلم. مفيش حاجة في الصفحة بتتغيّر من هنا.
             */
            @JavascriptInterface public String skillsImport(String packsJson, String customJson) {
                if (!isTrustedCaller()) { return "nothing"; }
                return com.builder.htmlapp.nativeui.SkillsImport.INSTANCE.importFrom(MainActivity.this, packsJson, customJson);
            }

            @JavascriptInterface public String sufiBooks() {
                if (!isTrustedCaller()) { return "{\"ready\":false,\"books\":[]}"; }
                return com.builder.htmlapp.sufi.SufiReader.INSTANCE.booksJson(MainActivity.this);
            }
            @JavascriptInterface public String sufiBook(int id, int fromOrd, int limit) {
                if (!isTrustedCaller()) { return "{\"ready\":false}"; }
                return com.builder.htmlapp.sufi.SufiReader.INSTANCE.bookJson(MainActivity.this, (long) id, fromOrd, limit);
            }
            @JavascriptInterface public String sufiFind(int id, String query, int limit) {
                if (!isTrustedCaller()) { return "{\"ready\":false,\"hits\":[]}"; }
                return com.builder.htmlapp.sufi.SufiReader.INSTANCE.findJson(MainActivity.this, (long) id, query, limit);
            }
            @JavascriptInterface public boolean sufiReady() {
                if (!isTrustedCaller()) { return false; }
                return com.builder.htmlapp.sufi.SufiStore.ready(MainActivity.this);
            }
            @JavascriptInterface public String sufiPackStatus() {
                if (!isTrustedCaller()) { return "{\"state\":\"absent\",\"pct\":0,\"msg\":\"\"}"; }
                return com.builder.htmlapp.sufi.SufiPackInstaller.statusJson(MainActivity.this);
            }
            @JavascriptInterface public void sufiPackRetry() {
                if (!isTrustedCaller()) { return; }
                com.builder.htmlapp.sufi.SufiPackInstaller.retryNow(MainActivity.this);
            }
            /**
             * Closes the shared books connection so the next query opens a fresh one.
             *
             * The one repair the self-test can make for the books: a handle that was closed under a
             * query used to be handed out again for the rest of the session. Nothing is deleted and
             * nothing is rewritten; the next search reopens the same read-only file.
             */
            @JavascriptInterface public void sufiReopen() {
                if (!isTrustedCaller()) { return; }
                try { com.builder.htmlapp.sufi.SufiStore.INSTANCE.dropConnection(); } catch (Throwable ignored) {}
            }
            @JavascriptInterface public void sufiPackNoteSeen() {
                if (!isTrustedCaller()) { return; }
                com.builder.htmlapp.sufi.SufiPackInstaller.clearNote(MainActivity.this);
            }
            @JavascriptInterface public int appVersion() {
                if (!isTrustedCaller()) { return 0; }
                try {
                    android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                    long vc = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                    return (int) vc;
                } catch (Exception e) { return 0; }
            }
            /** "copied" only when the clipboard really took it; a null service is not a copy. */
            @JavascriptInterface public String copyText(String text) {
                if (!isTrustedCaller()) { return "untrusted"; }
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm == null) { return "no"; }
                cm.setPrimaryClip(android.content.ClipData.newPlainText("text", text));
                showToast("Copied");
                return "copied";
            }
            @JavascriptInterface public void setStatusBarColor(String color) {
                if (!isTrustedCaller()) { return; }
                try {
                    final int c = android.graphics.Color.parseColor(color);
                    runOnUiThread(new Runnable() { public void run() {
                        getWindow().setStatusBarColor(c);
                    }});
                } catch (Exception ignored) {}
            }
            @JavascriptInterface public void exitApp() {
                if (!isTrustedCaller()) { return; }
                runOnUiThread(new Runnable() { public void run() { finish(); }});
            }
            /* الحقائق اللي الموبايل يعرفها بنفسه، لأسئلة زي البطارية والمساحة والمنبه. قراءة بس،
               ومن غير أي صلاحية خطرة: البطارية من إشعار النظام، المساحة من StatFs على مجلد التطبيق،
               الشبكة من ConnectivityManager، المنبه من AlarmManager. */
            @JavascriptInterface public String quickFacts() {
                if (!isTrustedCaller()) { return "{}"; }
                org.json.JSONObject o = new org.json.JSONObject();
                try {
                    android.content.Intent b = registerReceiver(null, new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
                    if (b != null) {
                        int lvl = b.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
                        int sc = b.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1);
                        if (lvl >= 0 && sc > 0) { o.put("battery", Math.round(lvl * 100.0 / sc)); }
                        int st = b.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1);
                        o.put("charging", st == android.os.BatteryManager.BATTERY_STATUS_CHARGING || st == android.os.BatteryManager.BATTERY_STATUS_FULL);
                    }
                } catch (Throwable ignored) {}
                try {
                    java.io.File f = getFilesDir();
                    long free = f.getFreeSpace(), total = f.getTotalSpace();
                    o.put("freeGB", Math.round(free / 1073741824.0 * 10) / 10.0);
                    o.put("totalGB", Math.round(total / 1073741824.0 * 10) / 10.0);
                } catch (Throwable ignored) {}
                try {
                    android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                    android.net.NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
                    if (ni == null || !ni.isConnected()) { o.put("network", "none"); }
                    else if (ni.getType() == android.net.ConnectivityManager.TYPE_WIFI) {
                        o.put("network", "wifi");
                        try {
                            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                            String ssid = wm == null ? null : wm.getConnectionInfo().getSSID();
                            if (ssid != null && !ssid.equals("0x") && ssid.indexOf("<unknown") < 0) { o.put("wifiName", ssid.replace("\"", "")); }
                        } catch (Throwable ignored) {}
                    } else { o.put("network", "mobile"); }
                } catch (Throwable ignored) {}
                try { o.put("device", Build.MODEL + " / Android " + Build.VERSION.RELEASE); } catch (Throwable ignored) {}
                try {
                    android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
                    android.app.AlarmManager.AlarmClockInfo ac = am == null ? null : am.getNextAlarmClock();
                    if (ac != null) {
                        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US);
                        o.put("alarm", fmt.format(new java.util.Date(ac.getTriggerTime())));
                    } else { o.put("alarm", ""); }
                } catch (Throwable ignored) {}
                return o.toString();
            }
            @JavascriptInterface public String deviceInfo() {
                if (!isTrustedCaller()) { return ""; }
                return Build.MODEL + " / Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")";
            }
            @JavascriptInterface public void openInBrowser(String url) {
                if (!isTrustedCaller()) { return; }
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception ignored) {}
            }
            @JavascriptInterface public void setNavBarColor(String color) {
                if (!isTrustedCaller()) { return; }
                try {
                    final int c = android.graphics.Color.parseColor(color);
                    runOnUiThread(new Runnable() { public void run() {
                        getWindow().setNavigationBarColor(c);
                    }});
                } catch (Exception ignored) {}
            }
            @JavascriptInterface public void setOrientation(String mode) {
                if (!isTrustedCaller()) { return; }
                final String m = mode == null ? "" : mode;
                runOnUiThread(new Runnable() { public void run() {
                    if (m.equals("portrait")) {
                        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
                    } else if (m.equals("landscape")) {
                        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
                    } else {
                        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                    }
                }});
            }
            @JavascriptInterface public void retryLoad() {
                if (!isTrustedCaller()) { return; }
                final String u = failedUrl != null ? failedUrl : "file:///android_asset/www/index.html";
                failedUrl = null;
                runOnUiThread(new Runnable() { public void run() { if (w != null) { w.loadUrl(u); } }});
            }
            @JavascriptInterface public void goHome() {
                if (!isTrustedCaller()) { return; }
                failedUrl = null;
                runOnUiThread(new Runnable() { public void run() { if (w != null) { w.loadUrl("file:///android_asset/www/index.html"); } }});
            }
            @JavascriptInterface public void openAppSettings() {
                if (!isTrustedCaller()) { return; }
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
                } catch (Exception e) { showToast("Could not open settings"); }
            }
            /** The offline switch. Mirrored to prefs for the native paths, and enforced by the WebView itself. */
            @JavascriptInterface public void setOffline(final boolean on) {
                if (!isTrustedCaller()) { return; }
                com.builder.htmlapp.net.NovaNet.setOffline(MainActivity.this, on);
                runOnUiThread(new Runnable() { public void run() {
                    try { if (w != null) { w.getSettings().setBlockNetworkLoads(on); } } catch (Exception ignored) {}
                }});
            }
            @JavascriptInterface public boolean offlineNow() {
                if (!isTrustedCaller()) { return false; }
                return com.builder.htmlapp.net.NovaNet.isOffline(MainActivity.this);
            }
            /** The diagnostics log as one plain text file, written where the diag provider can share it. */
            @JavascriptInterface public String bridgeProbe() {
                if (!isTrustedCaller()) { return "{\"err\":\"not trusted\"}"; }
                try { return com.builder.htmlapp.access.BridgeProbe.INSTANCE.json(MainActivity.this); }
                catch (Throwable t) { return "{\"err\":\"" + t.getClass().getSimpleName() + "\"}"; }
            }

            /** A file the panel produced (a silent speech sample) next to the report, so it can ride along. */
            @JavascriptInterface public String saveDiagFile(String name, String base64) {
                if (!isTrustedCaller()) { return "ERR:not trusted"; }
                try {
                    java.io.File dir = new java.io.File(getExternalFilesDir(null), "diag");
                    if (!dir.isDirectory() && !dir.mkdirs()) { return "ERR:no dir"; }
                    String safe = name == null ? "file" : name.replaceAll("[^A-Za-z0-9._-]", "_");
                    java.io.File f = new java.io.File(dir, safe);
                    byte[] bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
                    java.io.OutputStream os = new java.io.FileOutputStream(f);
                    try { os.write(bytes); } finally { try { os.close(); } catch (Exception ignored) {} }
                    return f.getAbsolutePath();
                } catch (Exception e) {
                    return "ERR:" + e.getClass().getSimpleName() + ":" + (e.getMessage() == null ? "" : e.getMessage());
                }
            }

            /** One tap: the report, plus any sample the run saved, straight into the share sheet. */
            @JavascriptInterface public String shareDiag(String text) {
                if (!isTrustedCaller()) { return "ERR:not trusted"; }
                try {
                    java.io.File dir = new java.io.File(getExternalFilesDir(null), "diag");
                    if (!dir.isDirectory() && !dir.mkdirs()) { return "ERR:no dir"; }
                    String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date());
                    java.io.File rep = new java.io.File(dir, "nova-diag-" + stamp + ".txt");
                    java.io.OutputStream os = new java.io.FileOutputStream(rep);
                    try { os.write(text.getBytes("UTF-8")); } finally { try { os.close(); } catch (Exception ignored) {} }
                    java.util.ArrayList<Uri> uris = new java.util.ArrayList<Uri>();
                    uris.add(androidx.core.content.FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".diag", rep));
                    java.io.File[] extra = dir.listFiles();
                    if (extra != null) {
                        for (java.io.File f : extra) {
                            if (f.getName().startsWith("nova-tts-sample") && f.isFile()) {
                                try { uris.add(androidx.core.content.FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".diag", f)); } catch (Exception ignored) {}
                            }
                        }
                    }
                    final Intent send = new Intent(uris.size() > 1 ? Intent.ACTION_SEND_MULTIPLE : Intent.ACTION_SEND);
                    send.setType(uris.size() > 1 ? "*/*" : "text/plain");
                    if (uris.size() > 1) { send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris); }
                    else { send.putExtra(Intent.EXTRA_STREAM, uris.get(0)); }
                    send.putExtra(Intent.EXTRA_SUBJECT, "Nova diag " + stamp);
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    final Intent chooser = Intent.createChooser(send, "ابعت التقرير");
                    runOnUiThread(new Runnable() { public void run() { try { startActivity(chooser); } catch (Exception e) { showToast("Share failed"); } }});
                    return rep.getAbsolutePath();
                } catch (Exception e) {
                    return "ERR:" + e.getClass().getSimpleName() + ":" + (e.getMessage() == null ? "" : e.getMessage());
                }
            }

            @JavascriptInterface public String saveDiag(String text) {
                if (!isTrustedCaller()) { return "ERR:not trusted"; }
                try {
                    java.io.File dir = new java.io.File(getExternalFilesDir(null), "diag");
                    if (!dir.isDirectory() && !dir.mkdirs()) { return "ERR:no dir"; }
                    String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date());
                    java.io.File f = new java.io.File(dir, "nova-diag-" + stamp + ".txt");
                    java.io.OutputStream os = new java.io.FileOutputStream(f);
                    try { os.write(text.getBytes("UTF-8")); } finally { try { os.close(); } catch (Exception ignored) {} }
                    Uri uri = androidx.core.content.FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".diag", f);
                    final Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.putExtra(Intent.EXTRA_SUBJECT, "Nova diag " + stamp);
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    final Intent chooser = Intent.createChooser(send, "ابعت السجل");
                    runOnUiThread(new Runnable() { public void run() { try { startActivity(chooser); } catch (Exception e) { showToast("Share failed"); } }});
                    return f.getAbsolutePath();
                } catch (Exception e) {
                    return "ERR:" + e.getClass().getSimpleName() + ":" + (e.getMessage() == null ? "" : e.getMessage());
                }
            }
            @JavascriptInterface public void shareImage(String b64, String name) {
                if (!isTrustedCaller()) { return; }
                try {
                    byte[] data = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                    String safe = (name == null || name.length() == 0) ? "image.png" : name.replaceAll("[^A-Za-z0-9._-]", "_");
                    android.content.ContentValues v = new android.content.ContentValues();
                    v.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, safe);
                    v.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png");
                    if (Build.VERSION.SDK_INT >= 29) { v.put(android.provider.MediaStore.Images.Media.IS_PENDING, 1); }
                    Uri uri = getContentResolver().insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) { showToast("Share failed"); return; }
                    java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                    os.write(data); os.close();
                    if (Build.VERSION.SDK_INT >= 29) { v.clear(); v.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0); getContentResolver().update(uri, v, null, null); }
                    final Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("image/png");
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    final Intent chooser = Intent.createChooser(send, "Share image");
                    runOnUiThread(new Runnable() { public void run() { try { startActivity(chooser); } catch (Exception e) { showToast("Share failed"); } }});
                } catch (Exception e) { showToast("Share failed"); }
            }
            @JavascriptInterface public void speak(final String text) {
                if (!isTrustedCaller()) { return; }
                takeSpeaker();
                speech().speakSystem(text);
            }
            @JavascriptInterface public String ttsInfo() {
                if (!isTrustedCaller()) { return "{}"; }
                com.builder.htmlapp.speech.NovaSpeech sp2 = speech();
                return "{\"state\":\"" + sp2.state() + "\",\"err\":\"" + jsJson(sp2.error()) + "\",\"spoken\":" + sp2.spokenCount()
                    + ",\"engine\":\"" + jsJson(sp2.engineName()) + "\",\"engines\":" + sp2.engineCount() + ",\"elErr\":\"" + jsJson(elErr) + "\",\"elMs\":" + elMs + ",\"elOk\":" + elOk + "}";
            }
            /** The last request's own numbers from the speech owner, for the voice-paths probe. */
            @JavascriptInterface public String lastSpeechReport() {
                if (!isTrustedCaller()) { return "{}"; }
                return speech().lastReportJson();
            }
            @JavascriptInterface public void speakEleven(final String text, final String key, final String voice) {
                if (!isTrustedCaller()) { return; }
                if (com.builder.htmlapp.net.NovaNet.isOffline(MainActivity.this)) {
                    showToast(com.builder.htmlapp.net.NovaNet.refuse("صوت ElevenLabs"));
                    return;
                }
                final int myGen = takeSpeaker();
                final String vid = (voice != null && voice.matches("[A-Za-z0-9]{10,40}")) ? voice : "21m00Tcm4TlvDq8ikWAM";
                final long t0 = System.currentTimeMillis();
                new Thread(new Runnable() { public void run() {
                    tlGen.set(myGen);
                    android.media.AudioTrack at = null;
                    boolean played = false;
                    try {
                        String body = "{\"text\":\"" + jsJson(text) + "\",\"model_id\":\"eleven_flash_v2_5\",\"language_code\":\"ar\"}";
                        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("https://api.elevenlabs.io/v1/text-to-speech/" + vid + "/stream?output_format=pcm_24000&optimize_streaming_latency=3").openConnection();
                        c.setRequestMethod("POST");
                        c.setRequestProperty("xi-api-key", key == null ? "" : key);
                        c.setRequestProperty("Content-Type", "application/json");
                        c.setConnectTimeout(8000);
                        c.setReadTimeout(15000);
                        c.setDoOutput(true);
                        java.io.OutputStream os = c.getOutputStream();
                        os.write(body.getBytes("UTF-8"));
                        os.close();
                        int code = c.getResponseCode();
                        if (code != 200) {
                            String em = "";
                            try { java.io.InputStream es = c.getErrorStream(); byte[] b0 = new byte[512]; int n0 = es == null ? -1 : es.read(b0); if (n0 > 0) { em = new String(b0, 0, n0, "UTF-8"); } } catch (Throwable e) {}
                            throw new Exception("http " + code + " " + (em.length() > 120 ? em.substring(0, 120) : em));
                        }
                        int minBuf = android.media.AudioTrack.getMinBufferSize(24000, android.media.AudioFormat.CHANNEL_OUT_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT);
                        at = new android.media.AudioTrack(android.media.AudioManager.STREAM_MUSIC, 24000, android.media.AudioFormat.CHANNEL_OUT_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf, 24000 * 2), android.media.AudioTrack.MODE_STREAM);
                        java.io.InputStream in = c.getInputStream();
                        byte[] buf = new byte[4096];
                        byte[] carry = new byte[0];
                        long frames = 0;
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            if (cancelled()) { break; }
                            byte[] all = new byte[carry.length + n];
                            System.arraycopy(carry, 0, all, 0, carry.length);
                            System.arraycopy(buf, 0, all, carry.length, n);
                            int use = all.length & ~1;
                            carry = new byte[all.length - use];
                            System.arraycopy(all, use, carry, 0, carry.length);
                            if (use == 0) { continue; }
                            short[] pcm = new short[use / 2];
                            for (int k = 0; k < pcm.length; k++) { pcm[k] = (short) ((all[2 * k] & 0xff) | (all[2 * k + 1] << 8)); }
                            if (!played) {
                                for (int k = 0; k < Math.min(pcm.length, 120); k++) { pcm[k] = (short) (pcm[k] * (k / 120.0f)); }
                                at.play();
                                played = true;
                                elMs = System.currentTimeMillis() - t0;
                                if (w != null) { w.post(new Runnable() { public void run() { w.evaluateJavascript("window.__onSpeakStart && window.__onSpeakStart()", null); }}); }
                            }
                            at.write(pcm, 0, pcm.length);
                            frames += pcm.length;
                        }
                        in.close();
                        c.disconnect();
                        if (!played) { throw new Exception("empty audio"); }
                        if (!cancelled()) {
                            long until = System.currentTimeMillis() + 60000;
                            while (!cancelled() && at.getPlaybackHeadPosition() < frames && System.currentTimeMillis() < until) { Thread.sleep(40); }
                            elErr = "";
                            elOk++;
                            speakDone();
                        }
                    } catch (Throwable e) {
                        elErr = String.valueOf(e);
                        if (!cancelled()) { speakInternal(text); }
                    } finally {
                        try { if (at != null) { at.pause(); at.flush(); at.release(); } } catch (Throwable e) {}
                    }
                }}).start();
            }
            @JavascriptInterface public void ttsProbe() {
                if (!isTrustedCaller()) { return; }
                speech().probe();
            }
            @JavascriptInterface public void ttsOpenSettings() {
                if (!isTrustedCaller()) { return; }
                runOnUiThread(new Runnable() { public void run() {
                    try {
                        Intent ti = new Intent("com.android.settings.TTS_SETTINGS");
                        ti.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(ti);
                    } catch (Throwable e) {
                        try { Intent t2 = new Intent(android.provider.Settings.ACTION_SETTINGS); t2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(t2); } catch (Throwable e2) {}
                    }
                }});
            }
            @JavascriptInterface public void speakNatural(final String text) {
                if (!isTrustedCaller()) { return; }
                takeSpeaker();
                speech().speakGoogle(text);
            }
            @JavascriptInterface public void speakGemini(final String text, final String key, final String voice) {
                if (!isTrustedCaller()) { return; }
                final int myGen = takeSpeaker();
                final String vz = (voice == null || voice.length() == 0) ? "Achernar" : voice;
                takeSpeechFocus();
                new Thread(new Runnable() { public void run() {
                    tlGen.set(myGen);
                    try {
                        final java.util.List<String> parts = splitSentences(text);
                        if (parts.isEmpty()) { speakDone(); return; }
                        final java.util.concurrent.LinkedBlockingQueue<byte[]> q = new java.util.concurrent.LinkedBlockingQueue<byte[]>();
                        final byte[] failMark = new byte[0];
                        new Thread(new Runnable() { public void run() {
                            for (int pi = 0; pi < parts.size(); pi++) {
                                if (spCancel || myGen != spGen) { return; }
                                byte[] wv = null;
                                try { wv = geminiTts(parts.get(pi), key, vz); } catch (Exception e) {}
                                if (wv == null || wv.length < 100) { q.offer(failMark); return; }
                                q.offer(wv);
                            }
                        }}).start();
                        for (int pi = 0; pi < parts.size(); pi++) {
                            byte[] wv = null;
                            while (wv == null) {
                                if (spCancel || myGen != spGen) { return; }
                                wv = q.poll(500, java.util.concurrent.TimeUnit.MILLISECONDS);
                            }
                            if (wv.length == 0) {
                                if (pi == 0) { throw new Exception("no audio"); }
                                StringBuilder rest = new StringBuilder();
                                for (int ri = pi; ri < parts.size(); ri++) { rest.append(parts.get(ri)).append(" "); }
                                if (!(spCancel || myGen != spGen)) { speakInternal(rest.toString().trim()); }
                                return;
                            }
                            playBytesSync(wv);
                        }
                        if (!(spCancel || myGen != spGen)) { speakDone(); }
                    } catch (Exception e) {
                        dropSpeechFocus("gemini_failed");
                        if (!(spCancel || myGen != spGen)) { speech().speakGoogle(text); }
                    } finally {
                        dropSpeechFocus("gemini_done");
                    }
                }}).start();
            }
            @JavascriptInterface public void setTtsModel(final String name) {
                if (!isTrustedCaller()) { return; }
                try { getSharedPreferences("nova", 0).edit().putString("ttsModel", name == null ? "" : name).apply(); } catch (Exception e) {}
            }
            @JavascriptInterface public void setTtsVoice(final String name) {
                if (!isTrustedCaller()) { return; }
                try { getSharedPreferences("nova", 0).edit().putString("ttsVoice", name == null ? "" : name).apply(); } catch (Exception e) {}
                /* The voice is applied before every utterance by the speech owner, so nothing to do here. */
            }
            @JavascriptInterface public String listArabicVoices() {
                if (!isTrustedCaller()) { return "[]"; }
                return speech().arabicVoicesJson();
            }
            /** Every speech engine installed on this phone, so settings can offer the choice. */
            @JavascriptInterface public String ttsEnginesJson() {
                if (!isTrustedCaller()) { return "[]"; }
                return speech().enginesJson();
            }
            /** Pick an engine by name, or "" for the phone's default. */
            @JavascriptInterface public void setTtsEngine(final String name) {
                if (!isTrustedCaller()) { return; }
                speech().setEngine(name);
            }
            /** The speaking speed, 1.0 when untouched. */
            @JavascriptInterface public float ttsRate() {
                if (!isTrustedCaller()) { return 1f; }
                return speech().speechRate();
            }
            @JavascriptInterface public void setTtsRate(final float rate) {
                if (!isTrustedCaller()) { return; }
                speech().setRate(rate);
            }
            @JavascriptInterface public void stopSpeaking() {
                if (!isTrustedCaller()) { return; }
                spCancel = true;
                spGen++;
                try { speech().cancelAll(); } catch (Throwable ignored) {}
                dropSpeechFocus("stop");
                chunks().cancel("stop");
            }
            @JavascriptInterface public String playMusic(String q) {
                if (!isTrustedCaller()) { return null; }
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.READ_MEDIA_AUDIO") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    final String[] perms = new String[]{"android.permission.READ_MEDIA_AUDIO"};
                    runOnUiThread(new Runnable() { public void run() { requestPermissions(perms, AUDIO_PERMISSION_REQUEST); }});
                    return "NEED_PERMISSION";
                }
                android.database.Cursor c = null;
                try {
                    c = getContentResolver().query(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        new String[]{android.provider.MediaStore.Audio.Media._ID, android.provider.MediaStore.Audio.Media.TITLE, android.provider.MediaStore.Audio.Media.ARTIST},
                        "(" + android.provider.MediaStore.Audio.Media.TITLE + " LIKE ? OR " + android.provider.MediaStore.Audio.Media.ARTIST + " LIKE ?)",
                        new String[]{"%" + q + "%", "%" + q + "%"}, null);
                    long bestId = -1; String bestTitle = null; int bestScore = -1;
                    if (c != null) {
                        String ql = q.toLowerCase(java.util.Locale.ROOT);
                        int n = 0;
                        while (c.moveToNext() && n < 200) {
                            n++;
                            String title = c.getString(1);
                            String artist = c.getString(2);
                            if (title == null) { continue; }
                            String tl = title.toLowerCase(java.util.Locale.ROOT);
                            String al = artist == null ? "" : artist.toLowerCase(java.util.Locale.ROOT);
                            int score = tl.equals(ql) ? 3 : (tl.startsWith(ql) ? 2 : 1);
                            if (score > bestScore) { bestScore = score; bestId = c.getLong(0); bestTitle = title; }
                        }
                    }
                    if (bestId < 0) { return null; }
                    android.net.Uri uri = android.content.ContentUris.withAppendedId(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, bestId);
                    if (mp != null) { try { mp.stop(); } catch (Exception e) {} mp.release(); mp = null; }
                    mp = android.media.MediaPlayer.create(MainActivity.this, uri);
                    if (mp == null) { return null; }
                    mp.start();
                    return bestTitle;
                } catch (Exception e) { return null; }
                finally { if (c != null) { c.close(); } }
            }
            @JavascriptInterface public void stopMusic() {
                if (!isTrustedCaller()) { return; }
                if (mp != null) { try { mp.stop(); } catch (Exception e) {} mp.release(); mp = null; }
            }
            @JavascriptInterface public String getNetworkInfo() {
                if (!isTrustedCaller()) { return "{}"; }
                try {
                    android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                    android.net.NetworkInfo ni = cm.getActiveNetworkInfo();
                    if (ni == null || !ni.isConnected()) { return "{\"connected\":false,\"type\":\"none\"}"; }
                    String t = ni.getType() == android.net.ConnectivityManager.TYPE_WIFI ? "wifi" : (ni.getType() == android.net.ConnectivityManager.TYPE_MOBILE ? "cellular" : "other");
                    return "{\"connected\":true,\"type\":\"" + t + "\"}";
                } catch (Exception e) { return "{}"; }
            }
            @JavascriptInterface public void installApk(final String b64, final String name) {
                if (!isTrustedCaller()) { return; }
                if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                    showToast("Allow install from this app, then try again");
                    try { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) {}
                    return;
                }
                if (b64 == null || b64.length() == 0) { showToast("مفيش ملف"); return; }
                /* فك ١٠٠+ ميجا base64 على خيط الجسور بيقفل كل جسر تاني وبيعرّض العملية لـOOM. الفك
                   والفحص والحفظ بقوا على خيط خلفي، وشاشة التثبيت بتتفتح على خيط الواجهة زي ما هي. */
                if (b64.length() > 400L * 1024 * 1024) { showToast("الملف أكبر من الحد — مش هثبته"); return; }
                new Thread(new Runnable() { public void run() {
                try {
                    byte[] data = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                    String safe = (name == null || name.length() == 0) ? "app.apk" : name.replaceAll("[^A-Za-z0-9._-]", "_");
                    if (Build.VERSION.SDK_INT < 29) { showToast("Install needs Android 10+"); return; }
                    /* بوابة جافا: الملف بيتفحص هنا، جوه الميثود، مش في الصفحة. نفس الحزمة، نفس
                       شهادة التوقيع، نسخة أحدث، صفحة كاملة، ومفيش دالة اختفت. أي بند مش متأكد = رفض. */
                    java.io.File probe = new java.io.File(getCacheDir(), "install-probe-" + System.currentTimeMillis() + ".apk");
                    try {
                        java.io.FileOutputStream fo = new java.io.FileOutputStream(probe);
                        fo.write(data); fo.flush(); fo.close();
                        com.builder.htmlapp.apk.ApkGate.Verdict v = com.builder.htmlapp.apk.ApkInstallGate.verify(MainActivity.this, probe);
                        if (!v.ok) {
                            showToast(v.reason());
                            try { probe.delete(); } catch (Throwable ignored) { }
                            return;
                        }
                        try { probe.delete(); } catch (Throwable ignored) { }
                    } catch (Throwable t) {
                        try { probe.delete(); } catch (Throwable ignored) { }
                        showToast("مقدرتش أفحص الملف — مش هثبته");
                        return;
                    }
                    android.content.ContentValues v = new android.content.ContentValues();
                    v.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, safe);
                    v.put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive");
                    v.put(android.provider.MediaStore.Downloads.IS_PENDING, 1);
                    Uri uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) { showToast("Save failed"); return; }
                    java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                    os.write(data); os.close();
                    v.clear(); v.put(android.provider.MediaStore.Downloads.IS_PENDING, 0);
                    getContentResolver().update(uri, v, null, null);
                    Intent i = new Intent(Intent.ACTION_VIEW);
                    i.setDataAndType(uri, "application/vnd.android.package-archive");
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    final Intent fi = i;
                    runOnUiThread(new Runnable() { public void run() { try { startActivity(fi); } catch (Exception e) { showToast("Install failed"); } }});
                } catch (Throwable e) { showToast("Install failed"); }
                }}, "nova-apk-install").start();
            }
            /* sha256 is the checksum published with the release. The service refuses a file that
               does not match it, so a stalled or replaced download cannot reach the installer. */
            @JavascriptInterface public boolean updateApkNative(String url, String token, String name, String sha256) {
                if (!isTrustedCaller()) { return false; }
                try {
                    if (Build.VERSION.SDK_INT < 29) { showToast("Install needs Android 10+"); return false; }
                    if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                        showToast("Allow install from this app, then try again");
                        try { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) {}
                        return false;
                    }
                    Intent ui = new Intent(MainActivity.this, ApkUpdateService.class);
                    ui.putExtra("url", url);
                    ui.putExtra("token", token);
                    ui.putExtra("name", name);
                    ui.putExtra("sha256", sha256 == null ? "" : sha256.trim());
                    if (Build.VERSION.SDK_INT >= 26) { startForegroundService(ui); } else { startService(ui); }
                    return true;
                } catch (Throwable t) { showToast("Update start failed"); return false; }
            }
            /* An older page may still call the three-argument form; it downloads without a checksum
               and the service says so instead of pretending it verified anything. */
            @JavascriptInterface public boolean updateApkNative(String url, String token, String name) {
                if (!isTrustedCaller()) { return false; }
                return updateApkNative(url, token, name, "");
            }
            @JavascriptInterface public String nova2(String text) {
                if (!isTrustedCaller()) { return "{\"matched\":false}"; }
                return ArabicRouter.INSTANCE.handle(MainActivity.this, text == null ? "" : text);
            }
            /* The confirmation the router is waiting for belongs to one ask. The page passes the id
               it got back, so an "اه" meant for something else cannot send a message. */
            @JavascriptInterface public String nova2Confirm(String text, String confirmId) {
                if (!isTrustedCaller()) { return "{\"matched\":false}"; }
                return ArabicRouter.INSTANCE.handle(MainActivity.this, text == null ? "" : text, confirmId == null ? "" : confirmId);
            }
            @JavascriptInterface public void nova2Warm() {
                if (!isTrustedCaller()) { return; }
                ArabicRouter.INSTANCE.warm(MainActivity.this);
            }
            /* ===== مهمة على الموبايل من الشات =====
               نفس الحلقة اللي /agent في تليجرام بيستخدمها: بتقرا الشاشة، الموديل يختار فعل واحد،
               وبوابة المخاطر بترفض الفلوس والتطبيقات الحساسة قبل التنفيذ. الجديد إن الصفحة بقت
               تقدر تبدأها، والخطوات بترجع لها سطر سطر وهي شغالة. */
            @JavascriptInterface public void agentRun(String goal) {
                if (!isTrustedCaller()) { return; }
                /* الدليل: الجسر اتنداء فعلًا. النجاح بيتسجل في agentDone من نص النتيجة. */
                agentBridgeCalls++;
                lastAgentBridgeAt = System.currentTimeMillis();
                lastAgentBridgeOk = false;
                final String task = goal == null ? "" : goal.trim();
                if (task.length() == 0) {
                    agentDone("", false, "اكتب المهمة الأول.", false);
                    return;
                }
                if (com.builder.htmlapp.NovaAccessibilityService.instance == null) {
                    agentDone(task, false, "خدمة إمكانية الوصول مقفولة، فمش قادر أقرا الشاشة أو أدوس. فعّلها من «تحكم نوفا» وبعدين جرّب تاني.", true);
                    return;
                }
                if (agentRunning != null) {
                    agentDone(task, false, "فيه مهمة شغالة دلوقتي. استنى تخلص، أو أوقفها الأول.", false);
                    return;
                }
                final android.content.SharedPreferences mp = getSharedPreferences("nova_model", 0);
                final com.builder.htmlapp.engine.ModelSettings ms = com.builder.htmlapp.engine.ModelSettings.fromValues(
                        mp.getString("provider", null), mp.getString("baseUrl", null),
                        mp.getString("profileModel", null) != null ? mp.getString("profileModel", null) : mp.getString("model", null),
                        mp.getString("apiKey", null));
                /* The agent shares the same process-wide GGUF manager as local chat; never open a second JNI context. */
                final com.builder.htmlapp.engine.ModelClient llamaClient =
                        com.builder.htmlapp.engine.GgufBrainModelClient.forContext(MainActivity.this);
                final com.builder.htmlapp.engine.AgentLoop loop = new com.builder.htmlapp.engine.AgentLoop(
                        com.builder.htmlapp.engine.ModelRouter.clientFor(task, ms,
                                mp.getBoolean("allowGemini", true) ? mp.getString("geminiKey", null) : null,
                                mp.getString("geminiModel", null),
                                new kotlin.jvm.functions.Function0<String>() {
                                    public String invoke() {
                                        com.builder.htmlapp.NovaAccessibilityService svc = com.builder.htmlapp.NovaAccessibilityService.instance;
                                        return svc == null ? null : svc.foregroundPackage();
                                    }
                                }, llamaClient, com.builder.htmlapp.net.NovaNet.isOffline(MainActivity.this)),
                        new NovaUiController(MainActivity.this), 24);
                /* نفس سجل الأفعال اللي الأدوات بتكتب فيه، مش ملف تاني: كاتبين على نفس الملف
                   بيلغوا قص بعض. */
                loop.setAudit(NovaCommands.actionLog(MainActivity.this));
                agentRunning = loop;
                new Thread(new Runnable() { public void run() {
                    String out;
                    try {
                        out = loop.run(task, new kotlin.jvm.functions.Function1<String, kotlin.Unit>() {
                            public kotlin.Unit invoke(String line) { agentStep(line); return kotlin.Unit.INSTANCE; }
                        });
                    } catch (Throwable t) {
                        out = "وقفت: " + t.getClass().getSimpleName()
                                + (t.getMessage() == null ? "" : (": " + t.getMessage()));
                    }
                    agentRunning = null;
                    agentDone(task, true, out, false);
                }}, "nova-agent").start();
            }
            /** Read-only snapshot for the existing diagnostics panel. No new permission is requested. */
            @JavascriptInterface public String phoneDiagJson() {
                if (!isTrustedCaller()) return "{}";
                org.json.JSONObject o = new org.json.JSONObject();
                try {
                    com.builder.htmlapp.NovaAccessibilityService svc = com.builder.htmlapp.NovaAccessibilityService.instance;
                    String enabled = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
                    String component = new android.content.ComponentName(MainActivity.this, com.builder.htmlapp.NovaAccessibilityService.class).flattenToString();
                    boolean serviceEnabled = enabled != null && enabled.toLowerCase(java.util.Locale.ROOT).contains(component.toLowerCase(java.util.Locale.ROOT));
                    o.put("serviceInstance", svc != null); o.put("serviceEnabled", serviceEnabled);
                    o.put("serviceStep", "الإعدادات ← إمكانية الوصول ← التطبيقات المثبتة ← نوفا");
                    /* ٣) التطبيقات المسموحة: القايمة الافتراضية المقترحة مش سياسة المستخدم، فبتتسمّى باسمها. */
                    String savedAllowed = getSharedPreferences("nova_policy", MODE_PRIVATE).getString("allowed", null);
                    boolean policySaved = savedAllowed != null;
                    java.util.Set<String> allow = com.builder.htmlapp.engine.AppPolicy.INSTANCE.parse(savedAllowed);
                    o.put("allowConfigured", policySaved);
                    o.put("allowCount", allow.size()); o.put("allowEmpty", allow.isEmpty());
                    o.put("allowListSource", policySaved ? "اختيار المستخدم (محفوظ)" : "مش محفوظة — مفيش سياسة مطبقة");
                    o.put("allowCountMeaning", policySaved ? "عدد التطبيقات اللي المستخدم سمح بها" : "عدد التطبيقات في القايمة الافتراضية المقترحة اللي التطبيق بينفذها فعلاً لما مفيش سياسة محفوظة؛ دي مش اختيار المستخدم");
                    int suggestedCount = 0;
                    try { suggestedCount = com.builder.htmlapp.engine.AppPolicy.INSTANCE.getSuggested().size(); } catch (Throwable ignored) { }
                    o.put("allowSuggestedCount", suggestedCount);
                    android.content.SharedPreferences m = getSharedPreferences("nova_model", MODE_PRIVATE);
                    String key = m.getBoolean("allowGemini", true) ? m.getString("geminiKey", "") : "";
                    boolean allowGemini = m.getBoolean("allowGemini", true);
                    boolean hasKey = allowGemini && key != null && !key.trim().isEmpty();
                    boolean offline = com.builder.htmlapp.net.NovaNet.isOffline(MainActivity.this);
                    String beforeRoute = "OLLAMA (القاعدة القديمة: الأمر القصير محلي)";
                    String foreground = svc == null ? null : svc.foregroundPackage();
                    boolean sensitiveForeground = foreground != null && com.builder.htmlapp.engine.PrivacyGuard.INSTANCE.isSensitivePackage(foreground);
                    boolean sensitiveTask = com.builder.htmlapp.engine.PrivacyGuard.INSTANCE.mustStayLocal("افتح واتساب");
                    String selectedRoute = com.builder.htmlapp.engine.ModelRouter.choose("افتح واتساب", hasKey, foreground).name();
                    String effectiveRoute = offline ? "OLLAMA (وضع بدون إنترنت)" : selectedRoute;
                    String routeReason = offline ? "وضع بدون إنترنت يجبر المسار المحلي" :
                            (!hasKey ? "مفتاح Gemini غير متاح؛ المحلي هو المتوقع" :
                            (sensitiveForeground ? "التطبيق الحالي حساس؛ الحجب المحلي مقصود" :
                            (sensitiveTask ? "الطلب حساس؛ الحجب المحلي مقصود" :
                            ("GEMINI".equals(selectedRoute) ? "أمر تحكم قصير يحتاج فهم الشاشة؛ تم توجيهه إلى Gemini" : "ModelRouter اختار المحلي"))));
                    o.put("geminiAllowed", allowGemini); o.put("geminiKeyPresent", hasKey); o.put("offline", offline);
                    o.put("sensitiveForeground",sensitiveForeground); o.put("sensitiveTask",sensitiveTask);
                    o.put("routerBefore", beforeRoute); o.put("routerAfter", effectiveRoute);
                    o.put("routerPolicyAfter", selectedRoute); o.put("routerReason",routeReason);
                    /* ٢) العنوان الفعلي: المضبوط لو موجود، والافتراضي بتاع التطبيق لو مفيش. الاتنين بيتقاسوا،
                       والصف بيقول أنهي واحد — «مفيش عنوان مضبوط» مش معناها «مفيش حاجة تتقاس». */
                    String configuredRaw = m.getString("baseUrl", null);
                    boolean hasConfiguredUrl = configuredRaw != null && configuredRaw.trim().length() > 0;
                    String configuredUrl = hasConfiguredUrl ? configuredRaw.trim() : "";
                    String effectiveUrl = hasConfiguredUrl ? configuredUrl : com.builder.htmlapp.engine.ModelSettings.DEFAULT_URL;
                    o.put("configuredLocalUrl", hasConfiguredUrl ? configuredUrl : "مفيش عنوان مضبوط");
                    o.put("configuredUrlSource", hasConfiguredUrl ? "nova_model.baseUrl" : "مفيش عنوان مضبوط في الإعدادات");
                    o.put("effectiveLocalUrl", effectiveUrl);
                    o.put("effectiveUrlSource", hasConfiguredUrl ? "مضبوط في الإعدادات" : "الافتراضي بتاع التطبيق");
                    /* الفحص نفسه في الخلفية (refreshDiagProbe) وده بيقرا آخر نتيجة: فحص متزامن على خيط
                       الجسور كان بيقفل كل جسر تاني. وبيبقى طلب HTTP حقيقي، مش سوكيت بس. */
                    boolean probeOffline = offline && !isLoopbackUrl(effectiveUrl);
                    boolean alive = false;
                    String probeError = "";
                    long probeAge = -1L;
                    int probeCode = -1;
                    if (!probeOffline) {
                        if (!effectiveUrl.equals(diagProbeUrl)) {
                            refreshDiagProbe(effectiveUrl);
                        } else {
                            probeAge = diagProbeAt > 0L ? System.currentTimeMillis() - diagProbeAt : -1L;
                            if (probeAge > DIAG_PROBE_FRESH_MS) { refreshDiagProbe(effectiveUrl); }
                            if (probeAge >= 0L) {
                                alive = diagProbeAlive;
                                probeCode = diagProbeCode;
                                probeError = diagProbeError == null ? "" : diagProbeError;
                            }
                        }
                    }
                    boolean probeMeasured = !probeOffline && probeAge >= 0L;
                    o.put("localUrl", effectiveUrl);
                    o.put("localAlive", alive);
                    o.put("localHttpStatus", probeCode);
                    o.put("localAliveMeasured", probeMeasured);
                    o.put("localProbeAgeMs", probeAge);
                    o.put("localProbePending", !probeOffline && !probeMeasured);
                    o.put("localProbeError", probeOffline ? "وضع بدون إنترنت: مفيش فحص شبكة على " + effectiveUrl
                            : (!probeMeasured ? "الفحص اتبعت في الخلفية ولسه مارجعش" : probeError));
                    o.put("configuredLocalAlive", alive);
                    o.put("configuredLocalAliveMeasured", probeMeasured);
                    /* ١) السيرفر مش بيرد = المسار المحلي مش شغال. الحكم من القياس على العنوان الفعلي. */
                    boolean routeIsLocal = !"GEMINI".equals(selectedRoute);
                    String routerVerdict;
                    String routerVerdictWhy;
                    String where = hasConfiguredUrl ? "العنوان المضبوط" : "العنوان الافتراضي بتاع التطبيق (مفيش عنوان في الإعدادات)";
                    if (!routeIsLocal) {
                        routerVerdict = "not_measured";
                        routerVerdictWhy = "المسار المختار سحابي (GEMINI)، ومفيش طلب اتبعت في الفحص، فمفيش دليل إنه شغال.";
                    } else if (probeOffline) {
                        routerVerdict = "not_measured";
                        routerVerdictWhy = "المسار المختار محلي ووضع بدون إنترنت شغال، فمفيش فحص شبكة اتعمل على " + effectiveUrl + ".";
                    } else if (!probeMeasured) {
                        routerVerdict = "not_measured";
                        routerVerdictWhy = "الفحص اتبعت في الخلفية على " + effectiveUrl + " (" + where + ") ولسه مارجعش؛ افتح الفحص تاني بعد لحظة.";
                    } else if (alive) {
                        routerVerdict = "pass";
                        routerVerdictWhy = "المسار المختار محلي، و" + where + " " + effectiveUrl + " رد على طلب HTTP بكود " + probeCode + ".";
                    } else {
                        routerVerdict = "fail";
                        routerVerdictWhy = "المسار المختار محلي، و" + where + " " + effectiveUrl + " مش بيرد" + (probeError.isEmpty() ? "" : " — " + probeError);
                    }
                    o.put("routerVerdict", routerVerdict);
                    o.put("routerVerdictWhy", routerVerdictWhy);
                    o.put("routerServerReachable", alive);
                    boolean bridgeAvailable = false;
                    try { bridgeAvailable = getClass().getMethod("agentRun", String.class)
                            .isAnnotationPresent(android.webkit.JavascriptInterface.class); }
                    catch (Throwable ignored) { }
                    o.put("agentRunBridge",bridgeAvailable);
                    /* وجود الجسر مش دليل على تشغيل: النداءات والنجاح بيتسجلوا من agentRun/agentDone. */
                    o.put("agentBridgeCalls",agentBridgeCalls);
                    o.put("lastAgentBridgeAt",lastAgentBridgeAt);
                    o.put("lastAgentBridgeOk",lastAgentBridgeOk);
                    boolean imageApi = android.os.Build.VERSION.SDK_INT >= 34;
                    o.put("geminiVisionReady",hasKey && imageApi && svc != null);
                    o.put("geminiVisionApiAvailable",imageApi);
                    o.put("visionModel",m.getString("geminiModel", com.builder.htmlapp.engine.ModelRouter.GEMINI_MODEL));
                    o.put("visionStep",!imageApi?"رؤية الشاشة بالصورة تحتاج Android 14 أو أحدث":(!hasKey?"مفتاح Gemini غير متاح":(svc==null?"خدمة الوصول غير متاحة":"مسار لقطة الشاشة إلى Gemini متاح؛ يظل خاضعًا لقائمة التطبيقات وسياسة الخصوصية")));
                    boolean ocrFilesReady = new com.builder.htmlapp.engine.OcrEngine(getFilesDir(), "ara+eng").isReady();
                    boolean ocrMethodPresent = false;
                    try { ocrMethodPresent = com.builder.htmlapp.NovaAccessibilityService.class
                            .getMethod("screenOcr", java.io.File.class) != null; } catch (Throwable ignored) { }
                    /* ٤) الوجود مش التوصيل: بنشوف عقد مسار الوكيل نفسه، مش بس اسم الدالة. */
                    boolean ocrFallbackInUi = false;
                    try { com.builder.htmlapp.NovaUiController.class.getMethod("screenTextWithOcrFallback"); ocrFallbackInUi = true; }
                    catch (Throwable ignored) { }
                    boolean ocrInAgentContract = false;
                    try {
                        Class<?> ocrContract = Class.forName("com.builder.htmlapp.engine.AgentLoop$UiController");
                        for (java.lang.reflect.Method method : ocrContract.getMethods()) {
                            if (method.getName().toLowerCase(java.util.Locale.ROOT).contains("ocr")) { ocrInAgentContract = true; break; }
                        }
                    } catch (Throwable ignored) { }
                    boolean ocrWired = ocrFallbackInUi || ocrInAgentContract;
                    boolean screenOcrCapable = ocrMethodPresent && ocrFilesReady && svc != null && android.os.Build.VERSION.SDK_INT >= 30;
                    o.put("ocrMethodPresent",ocrMethodPresent);
                    o.put("ocrFilesReady",ocrFilesReady); o.put("screenOcrReady",screenOcrCapable);
                    o.put("screenOcrWiredIntoAgent",ocrWired);
                    o.put("screenOcrState", !ocrMethodPresent ? "مش موجودة" : (ocrWired ? "موجودة وموصولة" : "موجودة ومش موصولة بمسار الوكيل"));
                    o.put("ocrModel",(ocrMethodPresent && ocrFilesReady) ? "Tesseract4Android ara+eng — الموديلات على الجهاز، والقراءة نفسها مش مقاسة" : "مش مقيس: موديلات ara+eng مش موجودة على الجهاز");
                    /* قراءة OCR وآخر طلب صورة: من الملفات، بس المتخزن من الخيط الخلفي.
                       phoneDiagJson مابيقراش ملفات ولا بيفتح شبكة على خيط الجسور. */
                    long filesAge = diagFilesAt ? (System.currentTimeMillis() - diagFilesReadAt) : -1L;
                    if (!diagFilesAt || filesAge > DIAG_FILES_FRESH_MS) { refreshDiagFiles(); }
                    o.put("ocrReadsRecorded", diagOcrSeen);
                    o.put("lastOcrAt", diagOcrAt);
                    o.put("lastOcrChars", diagOcrChars);
                    o.put("visionLastRequestAt", diagVisionAt);
                    o.put("visionLastRequestOk", diagVisionOk);
                    o.put("visionLastRequestProvider", diagVisionProvider);
                    o.put("diagFilesAgeMs", filesAge);
                    o.put("diagFilesPending", !diagFilesAt);
                    o.put("ocrIntegratedInAgentLoop",ocrWired);
                    o.put("ocrIntegrationNote",ocrWired ? "مسار OCR موجود في واجهة تحكم الشاشة" : "screenOcr موجودة في خدمة الوصول (اتأكدنا بالـReflection من وجود الدالة)، لكنها مش موصولة بمسار الوكيل: AgentLoop.UiController مفيهاش أي دالة OCR وNovaUiController مفيهوش screenTextWithOcrFallback. النداء الوحيد ليها من أمر /ocr في NovaCommands. الوجود مش دليل على الشغل.");
                    Class<?> uiContract = Class.forName("com.builder.htmlapp.engine.AgentLoop$UiController");
                    org.json.JSONObject actionChecks = new org.json.JSONObject();
                    String[] actionMethods = {"tap","type","scroll","back","longPress","drag"};
                    for (String action : actionMethods) {
                        boolean supported = false;
                        for (java.lang.reflect.Method method : uiContract.getMethods()) {
                            if (method.getName().equals(action)) { supported = true; break; }
                        }
                        o.put(action, supported);
                        org.json.JSONObject one = new org.json.JSONObject();
                        one.put("shape", supported);
                        one.put("measured", false);
                        one.put("verified", false);
                        one.put("state", "مش متحقق");
                        one.put("why", supported
                                ? "التوقيع موجود في AgentLoop.UiController، ومفيش سجل تنفيذ حقيقي للفعل ده؛ الشكل مش دليل على النتيجة"
                                : "الفعل مش في AgentLoop.UiController أصلًا");
                        actionChecks.put(action, one);
                    }
                    o.put("actionChecks", actionChecks);
                    o.put("actionShapeNote","tap/type/scroll/back/longPress/drag = true معناها إن التوقيع موجود في واجهة الوكيل، مش إن الفعل اشتغل على الجهاز.");
                    /* ٥) التحقق بعد الفعل: الدليل الحقيقي في سجل الأفعال (حكم task_check)، مش في وجود الكلاسات. */
                    boolean shapePresent = false;
                    try {
                        Class.forName("com.builder.htmlapp.engine.ScreenSignature");
                        Class.forName("com.builder.htmlapp.engine.ReflectionStep");
                        com.builder.htmlapp.engine.AgentLoop.class.getDeclaredMethod("run", String.class, kotlin.jvm.functions.Function1.class);
                        shapePresent = true;
                    } catch (Throwable ignored) { }
                    int logEntries = 0;
                    String lastCheckOutcome = "";
                    String lastCheckWhy = "";
                    long lastCheckAt = 0L;
                    try {
                        com.builder.htmlapp.engine.ActionLog checks = com.builder.htmlapp.NovaCommands.actionLog(MainActivity.this);
                        logEntries = checks.size();
                        java.util.List<com.builder.htmlapp.engine.ActionLog.Entry> recent = checks.last(200);
                        for (int i = recent.size() - 1; i >= 0; i--) {
                            com.builder.htmlapp.engine.ActionLog.Entry entry = recent.get(i);
                            if ("task_check".equals(entry.getTool())) {
                                lastCheckOutcome = entry.getOutcome().name();
                                lastCheckWhy = entry.getDetail();
                                lastCheckAt = entry.getTs();
                                break;
                            }
                        }
                    } catch (Throwable ignored) { }
                    boolean verified = "OK".equals(lastCheckOutcome);
                    o.put("verifyShapePresent",shapePresent);
                    o.put("actionLogEntries",logEntries);
                    o.put("lastTaskCheckOutcome",lastCheckOutcome.isEmpty() ? "مفيش" : lastCheckOutcome);
                    o.put("lastTaskCheckWhy",lastCheckWhy);
                    o.put("lastTaskCheckAt",lastCheckAt);
                    o.put("verifyAfterAction",verified);
                    o.put("verifyAfterActionState",verified ? "متحقق" : (lastCheckOutcome.isEmpty() ? "مش مقيس" : "مش متحقق"));
                    o.put("verifyDetail", verified
                            ? "الشكل موجود (AgentLoop.run + ScreenSignature + ReflectionStep)، والدليل الحقيقي من سجل الأفعال: آخر مهمة انتهت OK — " + lastCheckWhy
                            : (lastCheckOutcome.isEmpty()
                                ? "الشكل موجود بس ده يثبت الشكل مش النتيجة: مفيش حكم task_check في سجل الأفعال، يعني مفيش مهمة حقيقية اتسجل إنها اتحققت."
                                : "الشكل موجود، وآخر مهمة في سجل الأفعال انتهت " + lastCheckOutcome + " — " + lastCheckWhy));
                } catch(Throwable t) { try{o.put("error",t.getClass().getSimpleName()+": "+String.valueOf(t.getMessage()));}catch(Throwable ignored){} }
                return o.toString();
            }
            @JavascriptInterface public void agentStop() {
                if (!isTrustedCaller()) { return; }
                com.builder.htmlapp.engine.AgentLoop l = agentRunning;
                if (l != null) { try { l.cancel(); } catch (Throwable ignored) {} }
            }
            /* إعدادات النموذج اللي فتحي كتبها في صفحة نوفا بقت توصل للطبقة الأصلية، عشان /agent
               في تليجرام و«مهمة على الموبايل» يستخدموا نفس السيرفر اللي هو ظبطه، بدل ما يكتبه مرتين. */
            @JavascriptInterface public void agentConfig(String baseUrl, String model, String apiKey, String geminiKey, String geminiModel) {
                if (!isTrustedCaller()) { return; }
                try {
                    android.content.SharedPreferences.Editor ed = getSharedPreferences("nova_model", 0).edit();
                    /* فاضي مش معناه «امسح»: الصفحة بتبعت فاضي لما تختار مزود تاني، ومسح عنوان
                       سيرفر كان فتحي ظبطه في «تحكم نوفا» بيضيّع إعداده. الفاضي بيتساب زي ما هو. */
                    if (baseUrl != null && baseUrl.trim().length() > 0) { ed.putString("baseUrl", baseUrl.trim()); }
                    if (model != null && model.trim().length() > 0) { ed.putString("model", model.trim()); }
                    if (apiKey != null && apiKey.trim().length() > 0) { ed.putString("apiKey", apiKey.trim()); }
                    if (geminiKey != null && geminiKey.trim().length() > 0) { ed.putString("geminiKey", geminiKey.trim()); }
                    if (geminiModel != null && geminiModel.trim().length() > 0) { ed.putString("geminiModel", geminiModel.trim()); }
                    ed.apply();
                } catch (Throwable ignored) {}
            }
            /* مسح مفتاح من التطبيق فعلًا. agentConfig بيسيب الفاضي زي ما هو (عشان الصفحة بتبعت
               فاضي لما تختار مزود تاني)، فمن غير الجسر ده المفتاح كان بيفضل في nova_model بعد ما
               فتحي يمسحه من الإعدادات. البريدج ده بيمسح بس، ومش بيكتب حاجة. */
            @JavascriptInterface public void clearModelKeys(String which) {
                if (!isTrustedCaller()) { return; }
                try {
                    android.content.SharedPreferences.Editor ed = getSharedPreferences("nova_model", 0).edit();
                    if (which == null || which.trim().length() == 0 || "geminiKey".equals(which)) { ed.remove("geminiKey"); }
                    if (which == null || which.trim().length() == 0 || "apiKey".equals(which)) { ed.remove("apiKey"); }
                    ed.apply();
                } catch (Throwable ignored) {}
            }

            /** اختيار الاسم من الإعدادات. فاضي = يرجع للي في persona.json. */
            @JavascriptInterface public void setPersonaName(String name) {
                if (!isTrustedCaller()) { return; }
                try { com.builder.htmlapp.engine.Persona.INSTANCE.setName(MainActivity.this, name == null ? "" : name); } catch (Throwable ignored) {}
            }
            /** شخصية نوفا كما هي في assets/persona.json: الصفحة بتبني منها نفس سطر المحرك. */
            @JavascriptInterface public String persona() {
                if (!isTrustedCaller()) { return "{}"; }
                try { return com.builder.htmlapp.engine.Persona.INSTANCE.json(MainActivity.this); } catch (Throwable t) { return "{}"; }
            }
            /** Profile with the locally selected name for the text-only chat engine. */
            @JavascriptInterface public String personalityProfile() {
                if (!isTrustedCaller()) { return "{}"; }
                try { return com.builder.htmlapp.engine.Persona.INSTANCE.profileJson(MainActivity.this); } catch (Throwable t) { return "{}"; }
            }
            @JavascriptInterface public void startVoiceInput() {
                if (!isTrustedCaller()) { return; }
                if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission("android.permission.RECORD_AUDIO") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    pendingVoice = true;
                    showToast("Allow the microphone, then it will listen");
                    requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, VOICE_PERMISSION_REQUEST);
                    return;
                }
                runOnUiThread(new Runnable() { public void run() { startListening(); }});
            }
            @JavascriptInterface public boolean glMicStart() {
                if (!isTrustedCaller()) { return false; }
                if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission("android.permission.RECORD_AUDIO") != android.content.pm.PackageManager.PERMISSION_GRANTED) { return false; }
                if (glRun) { return true; }
                /* Nothing is recorded before the attempt: the chain is moved by its result, once, after
                   it is known. Recording first could cut a dictation that was running and then have the
                   open succeed anyway. */
                try {
                    final int rate = 16000;
                    int min = android.media.AudioRecord.getMinBufferSize(rate, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT);
                    if (min <= 0) { micAttemptFailed("no buffer size"); return false; }
                    final int bs = Math.max(min, 8192);
                    /* One owner: no capture opens while another one is still reading. */
                    if (!com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.acquire("live",
                            com.builder.htmlapp.engine.asr.MicOwner.State.LIVE_SESSION, null, 1500)) {
                        micAttemptFailed("الميك مشغول: " + com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.getLastError());
                        return false;
                    }
                    final android.media.AudioRecord rec = new android.media.AudioRecord(android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, bs);
                    if (rec.getState() != android.media.AudioRecord.STATE_INITIALIZED) { rec.release(); micAttemptFailed("recorder did not initialise"); return false; }
                    rec.startRecording();
                    if (rec.getRecordingState() != android.media.AudioRecord.RECORDSTATE_RECORDING) { try { rec.release(); } catch (Exception ignored) {} micAttemptFailed("recorder did not start"); return false; }
                    glRec = rec;
                    glRun = true;
                    com.builder.htmlapp.engine.asr.MicFallback.INSTANCE.openedOk();
                    Thread reader = new Thread(new Runnable() { public void run() {
                        byte[] buf = new byte[3200];
                        /* try/finally: a throw anywhere in the loop used to end this thread without the
                           release below, and the microphone stayed held by "live" for good - every later
                           capture then spent the whole timeout and failed the same way (30 December). */
                        try {
                            while (glRun) {
                                int n = 0;
                                try { n = rec.read(buf, 0, buf.length); } catch (Exception e) { n = -1; }
                                if (n <= 0) { if (n < 0) { break; } continue; }
                                if (w == null) { break; }
                                final String js = "window.__glPcm && window.__glPcm('" + android.util.Base64.encodeToString(buf, 0, n, android.util.Base64.NO_WRAP) + "')";
                                w.post(new Runnable() { public void run() { w.evaluateJavascript(js, null); }});
                            }
                        } catch (Throwable t) {
                            com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.readError("live", -2);
                        } finally {
                            glRun = false;
                            try { rec.stop(); } catch (Exception ignored) {}
                            try { rec.release(); } catch (Exception ignored) {}
                            /* The thread that opened the recorder is the only one that frees it. */
                            com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.clearStopRequested("live");
                            com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.release("live", "reader-end");
                        }
                    }});
                    glRecThread = reader;
                    reader.start();
                    com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.attachThread("live", reader);
                    /* A timeout in MicOwner now stops this recorder instead of only logging that it did
                       not finish: read() on a stopped recorder returns, so the loop above ends. */
                    com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.onStopRequested("live", new kotlin.jvm.functions.Function0<kotlin.Unit>() {
                        public kotlin.Unit invoke() {
                            glRun = false;
                            try { rec.stop(); } catch (Exception ignored) {}
                            return kotlin.Unit.INSTANCE;
                        }
                    });
                    return true;
                } catch (Exception e) { glRun = false; micAttemptFailed(e.getClass().getSimpleName()); return false; }
            }
            /**
             * The page's own capture opened. That is a success too, so the chain goes back to its first
             * answer and no failure line stays on screen; before this only the app's own recorder could
             * reset it.
             */
            @JavascriptInterface public void micOpened() {
                if (!isTrustedCaller()) { return; }
                com.builder.htmlapp.engine.asr.MicFallback.INSTANCE.openedOk();
            }
            @JavascriptInterface public void glMicStop() {
                if (!isTrustedCaller()) { return; }
                /* Ask, do not free: the reading thread owns the recorder and releases it when it ends.
                   Freeing it here as well was the double release. */
                com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.moveTo("live",
                        com.builder.htmlapp.engine.asr.MicOwner.State.STOPPING);
                glRun = false;
                /* والجسر مابيرجعش غير لما المسجل يتقفل فعلًا: الصفحة بتفتح getUserMedia بعد النداء
                   ده على طول، و«اتطلب منه يقف» كانت كفاية إنها تفشل بـNotReadableError. */
                try { com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.waitForRelease("live", 1500); } catch (Throwable ignored) {}
            }
            /** هل فيه مانع حقيقي للميك؟ بوليان، مش نص.
             *  micWhy() بترجّع وصف حالة في التلات مسارات (حتى «مفيش مانع»)، فأي حارس بيقرا النص
             *  كإنه سبب بيمنع المايك دايمًا — ده اللي قفل اللايف (٣٠ ديسمبر). الحارس يسأل السؤال
             *  اللي بيسأله: فيه مانع ولا لأ. */
            @JavascriptInterface public boolean micBlocked() {
                if (!isTrustedCaller()) { return true; }
                boolean perm = Build.VERSION.SDK_INT < 23
                    || checkSelfPermission("android.permission.RECORD_AUDIO") == android.content.pm.PackageManager.PERMISSION_GRANTED;
                if (!perm) { return true; }
                return !micHolders().isEmpty();
            }
            /** Why the app's own recorder could not open, in words the panel can show. */
            @JavascriptInterface public String micWhy() {
                if (!isTrustedCaller()) { return ""; }
                boolean perm = Build.VERSION.SDK_INT < 23
                    || checkSelfPermission("android.permission.RECORD_AUDIO") == android.content.pm.PackageManager.PERMISSION_GRANTED;
                if (!perm) { return "\u0635\u0644\u0627\u062d\u064a\u0629 \u0627\u0644\u0645\u064a\u0643 \u0645\u0634 \u0645\u0645\u0646\u0648\u062d\u0629"; }
                /* A read, and only a read: the panel asks this while a recording may be running, so
                   it must not move the chain or touch the microphone. The chain moves on a failed
                   open, in glMicStart. */
                String held = micHolders();
                com.builder.htmlapp.engine.asr.MicFallback.Step step =
                    com.builder.htmlapp.engine.asr.MicFallback.INSTANCE.current();
                if (!held.isEmpty()) {
                    /* Named, not guessed: the app can hold the microphone itself, and saying "another
                       device took it" while our own recorder holds it sent this the wrong way once. */
                    String chain = com.builder.htmlapp.engine.asr.MicFallback.INSTANCE.message(step);
                    return "\u0627\u0644\u0645\u064a\u0643 \u0645\u0627\u0633\u0643\u0647 \u0627\u0644\u062a\u0637\u0628\u064a\u0642 \u0646\u0641\u0633\u0647: " + held
                        + (chain.isEmpty() ? "" : " \u2014 " + chain);
                }
                /* Nothing of ours is holding the input, so the chain's last complaint is history, not
                   the current reason. Answering with it is what put "the mic is busy" on the Live pill
                   while this app held nothing at all: in Live the page opens its own capture, and the
                   app recorder's last failure has nothing to do with it. What is known, and nothing
                   else: the permission is granted and this app holds no recorder. Who else has the input cannot be seen from inside this app, so the message
                   does not name a suspect. */
                return "\u0627\u0644\u0635\u0644\u0627\u062d\u064a\u0629 \u0645\u0648\u062c\u0648\u062f\u0629 \u0648\u0627\u0644\u062a\u0637\u0628\u064a\u0642 \u0645\u0634 \u0645\u0627\u0633\u0643 \u0627\u0644\u0645\u0627\u064a\u0643\u061b \u0645\u064a\u0646 \u0645\u0627\u0633\u0643\u0647 \u0645\u0634 \u0645\u0639\u0631\u0648\u0641 \u0645\u0646 \u062c\u0648\u0647 \u0627\u0644\u062a\u0637\u0628\u064a\u0642";
            }
            /**
             * Who holds the microphone right now, as far as the system will tell this app: our own
             * recorders by name, and how many captures are running and from which audio source. The
             * framework does not expose the holder's package name, but this is still enough to tell
             * "the app itself" from "something else", which is the question a failed open has to answer.
             */
            @JavascriptInterface public String micOwners() {
                if (!isTrustedCaller()) { return ""; }
                StringBuilder src = new StringBuilder();
                int active = 0;
                String err = "";
                try {
                    android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
                    if (am != null && Build.VERSION.SDK_INT >= 24) {
                        java.util.List<android.media.AudioRecordingConfiguration> list = am.getActiveRecordingConfigurations();
                        if (list != null) {
                            boolean first = true;
                            for (android.media.AudioRecordingConfiguration c : list) {
                                active++;
                                String nm;
                                try { nm = audioSourceName(c.getClientAudioSource()); } catch (Throwable t) { nm = "?"; }
                                if (!first) { src.append(','); }
                                first = false;
                                src.append('"').append(nm.replace("\"", "")).append('"');
                            }
                        }
                    }
                } catch (Throwable t) { err = t.getClass().getSimpleName(); }
                return "{\"own\":\"" + micHolders() + "\",\"active\":" + active + ",\"sources\":[" + src + "],\"err\":\"" + err + "\"}";
            }

            /** The audio-source constants, named, so a log line can be read without a lookup table. */
            private String audioSourceName(int s) {
                switch (s) {
                    case 1: return "MIC";
                    case 2: return "VOICE_UPLINK";
                    case 3: return "VOICE_DOWNLINK";
                    case 4: return "VOICE_CALL";
                    case 5: return "CAMCORDER";
                    case 6: return "VOICE_RECOGNITION";
                    case 7: return "VOICE_COMMUNICATION";
                    case 9: return "UNPROCESSED";
                    default: return "src" + s;
                }
            }

            @JavascriptInterface public void stopVoiceInput() {
                if (!isTrustedCaller()) { return; }
                runOnUiThread(new Runnable() { public void run() { if (sr != null) { try { sr.cancel(); } catch (Exception ignored) {} } }});
            }
            @JavascriptInterface public int fetchUrl(final String url) {
                if (!isTrustedCaller()) { return -1; }
                if (com.builder.htmlapp.net.NovaNet.isOffline(MainActivity.this)) {
                    final int offId;
                    synchronized (this) { offId = ++fetchSeq; }
                    fetchCallback(offId, false, com.builder.htmlapp.net.NovaNet.refuse("النت"));
                    return offId;
                }
                final int id;
                synchronized (this) { id = ++fetchSeq; }
                if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
                    fetchCallback(id, false, "Only http/https URLs are allowed");
                    return id;
                }
                /* نفس قايمة الصفحة: الجسر ده كان بيفتح أي مضيف، فالواجهة تقدر تبعت بيانات لأي سيرفر. */
                if (!remoteAllowed(hostOf(url))) {
                    noteBlockedRemote(hostOf(url));
                    fetchCallback(id, false, "مضيف ممنوع: " + hostOf(url));
                    return id;
                }
                com.builder.htmlapp.engine.NovaOutcome fetched = com.builder.htmlapp.engine.NovaGate.invoke("web_fetch",
                    com.builder.htmlapp.engine.NovaGate.args("host", hostOf(url)),
                    new com.builder.htmlapp.engine.Commit() { public boolean run() { return startFetch(id, url); } });
                gatePush(fetched);
                if (!(fetched instanceof com.builder.htmlapp.engine.NovaOutcome.Ran)) {
                    fetchCallback(id, false, "مرفوض: البوابة منعت قراءة الصفحة");
                }
                return id;
            }
            /**
             * قراءة صفحة من أي مضيف — قراءة بس، بلا كتابة ولا إدخال.
             *
             * [fetchUrl] فوق ليه قايمة مضيفين مقفولة (واجهات وموديلات)، ودي كانت السبب إن
             * «افتح الصفحة دي» ترد «مضيف ممنوع» على أي موقع عادي. البوابة هنا مختلفة:
             *  · https بس، GET بس، من غير أي هيدر أو جسم من الصفحة، والتحويلات بتتمشي لوحدها.
             *  · أول مرة لكل مضيف بتسأل فتحي (read_page)، وجواب «دايماً» بيبقى قاعدة على المضيف ده
             *    وحده. مضيف في القايمة الأصلية بيمشي من غير سؤال زي الأول.
             *  · بترجع نفس قناة __onFetch، ومعاها كود الحالة وعدد البايتات.
             */
            @JavascriptInterface public int readPage(final String url) {
                if (!isTrustedCaller()) { return -1; }
                final int id;
                synchronized (this) { id = ++fetchSeq; }
                if (com.builder.htmlapp.net.NovaNet.isOffline(MainActivity.this)) {
                    fetchCallback(id, false, com.builder.htmlapp.net.NovaNet.refuse("النت"), 0, 0);
                    return id;
                }
                if (url == null || !url.startsWith("https://")) {
                    fetchCallback(id, false, "القراءة بتبدأ بـ https:// بس", 0, 0);
                    return id;
                }
                final String host = hostOf(url);
                if (remoteAllowed(host)) { startFetch(id, url); return id; }
                com.builder.htmlapp.engine.NovaOutcome out = com.builder.htmlapp.engine.NovaGate.invoke("read_page",
                    com.builder.htmlapp.engine.NovaGate.args("host", host),
                    new com.builder.htmlapp.engine.Commit() { public boolean run() { return startFetch(id, url); } });
                gatePush(out);
                if (!(out instanceof com.builder.htmlapp.engine.NovaOutcome.Ran)) {
                    /* «محتاج موافقة» مش فشل: الصفحة بتفضل مستنية، ولما فتحي يوافق الـcommit بيمشي
                       ويرجع على نفس الـid. أي حاجة تانية (رفض/منع) فشل حقيقي. */
                    String why = (out instanceof com.builder.htmlapp.engine.NovaOutcome.NeedsApproval)
                        ? "محتاج موافقة على المضيف: " + host
                        : (out instanceof com.builder.htmlapp.engine.NovaOutcome.Blocked
                            ? "ممنوع: " + ((com.builder.htmlapp.engine.NovaOutcome.Blocked) out).getWhy()
                            : "مرفوض: " + host);
                    fetchCallback(id, false, why, 0, 0);
                }
                return id;
            }
            @JavascriptInterface public void sendSms(final String number, final String text) {
                if (!isTrustedCaller()) { return; }
                gateSend("send_sms", number, text, "");
            }
            @JavascriptInterface public void sendWhatsApp(final String phone, final String text) {
                if (!isTrustedCaller()) { return; }
                gateSend("send_whatsapp", phone, text, "");
            }
            @JavascriptInterface public void sendEmail(final String to, final String subject, final String body) {
                if (!isTrustedCaller()) { return; }
                gateSend("send_email", to, body, subject);
            }
            @JavascriptInterface public String outboxJson() {
                if (!isTrustedCaller()) { return "{\"rows\":[],\"open\":0}"; }
                try { return outbox().json(); } catch (Throwable t) { return "{\"rows\":[],\"open\":0}"; }
            }
            @JavascriptInterface public boolean outboxRetry(long id) {
                if (!isTrustedCaller()) { return false; }
                boolean ok = outbox().retryNow(id);
                if (ok) { flushOutbox(); }
                return ok;
            }
            @JavascriptInterface public boolean outboxCancel(long id) {
                if (!isTrustedCaller()) { return false; }
                return outbox().cancel(id);
            }
            @JavascriptInterface public void openApp(final String pkg) {
                if (!isTrustedCaller()) { return; }
                gatePush(com.builder.htmlapp.engine.NovaGate.invoke("open_app",
                    com.builder.htmlapp.engine.NovaGate.args("pkg", pkg == null ? "" : pkg),
                    new com.builder.htmlapp.engine.Commit() { public boolean run() { return openAppNow(pkg); } }));
            }
            /**
             * جهات الاتصال بالاسم: الصفوف مرتبة في ContactPick (تطبيع عربي، مرادفات قرابة، أرقام)،
             * والصفحة بتسأل لو أكتر من واحد. قراءة بس، وبإذن قراءة جهات الاتصال؛ لو الإذن مقفول
             * بترجع need_permission بدل «مفيش» — الفرق بين «مش موجود» و«مش مسموح».
             */
            @JavascriptInterface public String contactsFind(final String query) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                final String q = query == null ? "" : query.trim();
                if (q.isEmpty()) { return "{\"ok\":false,\"why\":\"مفيش اسم أدوّر عليه\"}"; }
                if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    runOnUiThread(new Runnable() { public void run() {
                        requestPermissions(new String[] { android.Manifest.permission.READ_CONTACTS }, CONTACTS_PERMISSION_REQUEST);
                    }});
                    return "{\"ok\":false,\"code\":\"need_permission\",\"why\":\"صلاحية قراءة جهات الاتصال مقفولة\"}";
                }
                java.util.List<com.builder.htmlapp.engine.ContactPick.Row> all = new java.util.ArrayList<>();
                android.database.Cursor c = null;
                try {
                    c = getContentResolver().query(
                        android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        new String[] {
                            android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
                            android.provider.ContactsContract.CommonDataKinds.Phone.TYPE
                        }, null, null, null);
                    if (c != null) {
                        int n = 0;
                        while (c.moveToNext() && n < 5000) {
                            n++;
                            all.add(new com.builder.htmlapp.engine.ContactPick.Row(
                                "", c.getString(0), c.getString(1), phoneTypeLabel(c.getInt(2))));
                        }
                    }
                } catch (Throwable t) {
                    return "{\"ok\":false,\"why\":\"قراءة جهات الاتصال فشلت: " + t.getClass().getSimpleName() + "\"}";
                } finally {
                    if (c != null) { try { c.close(); } catch (Throwable ignored) { } }
                }
                try {
                    com.builder.htmlapp.engine.ContactPick.Pick pick =
                        com.builder.htmlapp.engine.ContactPick.pick(q, all);
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("ok", true);
                    o.put("status", pick.kind().name().toLowerCase(java.util.Locale.US));
                    o.put("total", all.size());
                    org.json.JSONArray arr = new org.json.JSONArray();
                    for (com.builder.htmlapp.engine.ContactPick.Row r : pick.rows()) {
                        org.json.JSONObject x = new org.json.JSONObject();
                        x.put("name", r.name);
                        x.put("number", r.number);
                        x.put("label", r.label);
                        arr.put(x);
                    }
                    o.put("rows", arr);
                    return o.toString();
                } catch (Throwable t) {
                    return "{\"ok\":false,\"why\":\"ترتيب جهات الاتصال فشل\"}";
                }
            }

            /**
             * الاتصال: ACTION_DIAL هو الافتراضي — الرقم بيوصل جاهز وهو اللي يدوس «اتصال».
             * ACTION_CALL بس لو call_now من فتحي، وصلاحية الاتصال ممنوحة، والبوابة سألته ووافق
             * (القرار في CallPlan). الرد JSON: mode = dial أو call، ومفيش وضع تالت.
             */
            @JavascriptInterface public String dial(final String number, final String name, final boolean callNow) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                final String digits = com.builder.htmlapp.engine.ContactPick.digits(number);
                if (digits.isEmpty()) { return "{\"ok\":false,\"why\":\"مفيش رقم أتصل بيه\"}"; }
                final String who = name == null ? "" : name.trim();
                final boolean hasCall = checkSelfPermission(android.Manifest.permission.CALL_PHONE)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
                if (com.builder.htmlapp.engine.CallPlan.wantsCall(callNow, hasCall)) {
                    com.builder.htmlapp.engine.NovaOutcome r = com.builder.htmlapp.engine.NovaGate.invoke("place_call",
                        com.builder.htmlapp.engine.NovaGate.args("number", digits, "name", who),
                        new com.builder.htmlapp.engine.Commit() {
                            public boolean run() { return startTel(Intent.ACTION_CALL, digits); }
                        });
                    if (r instanceof com.builder.htmlapp.engine.NovaOutcome.Ran
                        && ((com.builder.htmlapp.engine.NovaOutcome.Ran) r).getOk()) {
                        return telJson(true, com.builder.htmlapp.engine.CallPlan.CALL, digits, who);
                    }
                    if (r instanceof com.builder.htmlapp.engine.NovaOutcome.NeedsApproval) {
                        gatePush(r);
                        return approvalJson(((com.builder.htmlapp.engine.NovaOutcome.NeedsApproval) r).getQuestion().text());
                    }
                    /* ممنوع أو مش متاح: الطريق الآمن هو شاشة الاتصال، مش مكالمة. */
                }
                com.builder.htmlapp.engine.NovaOutcome d = com.builder.htmlapp.engine.NovaGate.invoke("dial",
                    com.builder.htmlapp.engine.NovaGate.args("number", digits, "name", who),
                    new com.builder.htmlapp.engine.Commit() {
                        public boolean run() { return startTel(Intent.ACTION_DIAL, digits); }
                    });
                if (d instanceof com.builder.htmlapp.engine.NovaOutcome.Ran
                    && ((com.builder.htmlapp.engine.NovaOutcome.Ran) d).getOk()) {
                    return telJson(true, com.builder.htmlapp.engine.CallPlan.DIAL, digits, who);
                }
                if (d instanceof com.builder.htmlapp.engine.NovaOutcome.NeedsApproval) {
                    gatePush(d);
                    return approvalJson(((com.builder.htmlapp.engine.NovaOutcome.NeedsApproval) d).getQuestion().text());
                }
                return "{\"ok\":false,\"why\":\"مفيش تطبيق تليفون بيفتح الرقم ده على الجهاز\"}";
            }

            /**
             * الكاميرا: تطبيق الكاميرا بيكتب الصورة في مسار بنجهزه (FileProvider، مش file://)،
             * والرد بيرجع في onActivityResult على window.__onPhoto. البوابة بتسأل قبل الفتح
             * (capture_photo)، ومفيش صورة بتتحفظ برة مجلد الكاش بتاع التطبيق.
             */
            @JavascriptInterface public String capturePhoto() {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                if (checkSelfPermission(android.Manifest.permission.CAMERA)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    pendingCapture = true;
                    runOnUiThread(new Runnable() { public void run() {
                        requestPermissions(new String[] { android.Manifest.permission.CAMERA }, CAPTURE_PERMISSION_REQUEST);
                    }});
                    return "{\"ok\":true,\"pending\":true,\"permission\":true}";
                }
                return startCaptureNow();
            }

            @JavascriptInterface public void guardStart() {
                if (!isTrustedCaller()) { return; }
                ensureNotificationPermission();
                try {
                    Intent i = new Intent(MainActivity.this, GuardService.class);
                    if (Build.VERSION.SDK_INT >= 26) { startForegroundService(i); } else { startService(i); }
                    showToast("Guard started");
                } catch (Exception e) { showToast("Guard failed to start"); }
            }
            @JavascriptInterface public void guardStop() {
                if (!isTrustedCaller()) { return; }
                try { stopService(new Intent(MainActivity.this, GuardService.class)); } catch (Exception ignored) {}
                getSharedPreferences("guard", 0).edit().putBoolean("on", false).apply();
                showToast("Guard stopped");
            }
            @JavascriptInterface public String guardStatus() {
                if (!isTrustedCaller()) { return "off"; }
                return getSharedPreferences("guard", 0).getBoolean("on", false) ? "on" : "off";
            }
            @JavascriptInterface public void allowRemoteContent() {
                if (!isTrustedCaller()) { return; }
                allowRemote = true;
                clearBlockedRemote();
            }
            @JavascriptInterface public int blockedRemoteCount() {
                if (!isTrustedCaller()) { return 0; }
                return blockedRemoteCount.get();
            }
            @JavascriptInterface public void clearBlockedRemote() {
                if (!isTrustedCaller()) { return; }
                blockedRemoteCount.set(0);
                synchronized (blockedHosts) { blockedHosts.clear(); }
            }
            @JavascriptInterface public void unlockApp() {
                if (!isTrustedCaller()) { return; }
                runOnUiThread(new Runnable() { public void run() { hideLock(); }});
            }
            @JavascriptInterface public void scheduleNotification(int id, String title, String body, long delayMs) {
                if (!isTrustedCaller()) { return; }
                ensureNotificationPermission();
                long at = System.currentTimeMillis() + delayMs;
                if (!armReminder(MainActivity.this, id, title, body, false, at)) {
                    android.util.Log.w("Nova", "scheduleNotification " + id + " could not arm an alarm");
                } else {
                    /* من غير السطر ده المؤقت بيضيع بعد إعادة تشغيل التطبيق: armReminder لوحدها مش بتسجل. */
                    rememberReminder(MainActivity.this, id, title, body, false, at);
                }
            }
            /* Returns whether the alarm was actually armed. A caller that gets false must not
               pretend a reminder exists: a promise for something that never armed is a lie. */
            @JavascriptInterface public boolean scheduleReminder(int id, String title, String body, long delayMs, boolean speak) {
                if (!isTrustedCaller()) { return false; }
                ensureNotificationPermission();
                long at = System.currentTimeMillis() + delayMs;
                if (armReminder(MainActivity.this, id, title, body, speak, at)) {
                    rememberReminder(MainActivity.this, id, title, body, speak, at);
                    return true;
                }
                android.util.Log.w("Nova", "scheduleReminder " + id + " could not arm an alarm");
                return false;
            }
            @JavascriptInterface public void scheduleAdhkar(int morningMin, int eveningMin) {
                if (!isTrustedCaller()) { return; }
                try {
                    getSharedPreferences("nova", 0).edit().putBoolean("adhkar", true).putInt("adhkar_m", morningMin).putInt("adhkar_e", eveningMin).apply();
                    scheduleAdhkarAlarms(MainActivity.this, morningMin, eveningMin);
                } catch (Exception e) { android.util.Log.w("Nova", "scheduleAdhkar failed: " + e); }
            }
            /** نوفا حية: خدمة أمامية بتخلي الجزء الأصلي شغال بين الفتحات. */
            @JavascriptInterface public void aliveStart() {
                if (!isTrustedCaller()) { return; }
                try { NovaAliveService.start(MainActivity.this); } catch (Throwable ignored) {}
            }
            @JavascriptInterface public void aliveStop() {
                if (!isTrustedCaller()) { return; }
                try { NovaAliveService.stop(MainActivity.this); } catch (Throwable ignored) {}
            }
            @JavascriptInterface public String aliveStatus() {
                if (!isTrustedCaller()) { return "off"; }
                try { return NovaAliveService.isOn(MainActivity.this) ? "on" : "off"; } catch (Throwable t) { return "off"; }
            }
            /* تليجرام اختيار منفصل عن «نوفا حية»: مقفول افتراضيًا، ونوفا شغالة محلي من غيره. */
            @JavascriptInterface public String aliveTgGet() {
                if (!isTrustedCaller()) { return "off"; }
                try { return NovaAliveService.tgWanted(MainActivity.this) ? "on" : "off"; } catch (Throwable t) { return "off"; }
            }
            @JavascriptInterface public void aliveTgSet(boolean on) {
                if (!isTrustedCaller()) { return; }
                try { NovaAliveService.setTgWanted(MainActivity.this, on); } catch (Throwable ignored) {}
            }
            /** إذن المنبه الدقيق: granted / denied / na. الحالة بتتقال في الإعدادات بدل وعد مش مضمون. */
            @JavascriptInterface public String exactAlarmState() {
                if (!isTrustedCaller()) { return "na"; }
                return exactAlarmStateFor(MainActivity.this);
            }
            @JavascriptInterface public void exactAlarmAsk() {
                if (!isTrustedCaller()) { return; }
                try {
                    if (Build.VERSION.SDK_INT >= 31) {
                        startActivity(new android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                android.net.Uri.parse("package:" + getPackageName())));
                    }
                } catch (Throwable ignored) {}
            }
            /** تشغيل الأذان على إحداثيات، من غير حفظها: الحفظ قرار لوحده (schedulePrayerAt). */
            @JavascriptInterface public void schedulePrayer(String lat, String lon) {
                if (!isTrustedCaller()) { return; }
                double la = 30.79, lo = 31.0;
                try { la = Double.parseDouble(lat); } catch (Throwable ignored) {}
                try { lo = Double.parseDouble(lon); } catch (Throwable ignored) {}
                try { armPrayer(MainActivity.this, la, lo, false); } catch (Throwable ignored) {}
            }
            /** نفس التشغيل، مع قرار صريح إن الموقع يتحفظ للأذان بغرضه المعلن. */
            @JavascriptInterface public void schedulePrayerAt(String lat, String lon, boolean remember) {
                if (!isTrustedCaller()) { return; }
                double la = 30.79, lo = 31.0;
                boolean have = true;
                try { la = Double.parseDouble(lat); lo = Double.parseDouble(lon); } catch (Throwable ignored) { have = false; }
                try { armPrayer(MainActivity.this, la, lo, remember && have); } catch (Throwable ignored) {}
            }
            /** إعادة تجديل من الحالة المحفوظة بموافقتها، من غير قراءة موقع جديدة. */
            @JavascriptInterface public void rearmPrayer() {
                if (!isTrustedCaller()) { return; }
                try { rearmPrayerFromState(MainActivity.this); } catch (Throwable ignored) {}
            }
            @JavascriptInterface public void cancelPrayer() {
                if (!isTrustedCaller()) { return; }
                try { cancelPrayerAlarms(MainActivity.this); } catch (Throwable ignored) {}
            }
            /**
             * Today's timings from the same source the alarms are armed from (aladhan, method 5 —
             * the Egyptian General Authority), so a question and an alarm can never disagree.
             *
             * Coordinates come from the page when it has them. Otherwise from the saved prayer
             * location, and only when the owner separately agreed to keep one. Without that
             * agreement there is no falling back to coordinates saved earlier: the declared default
             * is used, and the answer says so instead of implying the phone's location.
             */
            @JavascriptInterface public String prayerTimes(final String lat, final String lon) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"المتصل مش موثوق\"}"; }
                try {
                    android.content.SharedPreferences p = getSharedPreferences("nova", 0);
                    double la = 30.79, lo = 31.0;
                    String where = "default";
                    boolean haveLa = false, haveLo = false;
                    try { la = Double.parseDouble(lat); haveLa = true; } catch (Throwable ignored) { }
                    try { lo = Double.parseDouble(lon); haveLo = true; } catch (Throwable ignored) { }
                    if (haveLa && haveLo) {
                        where = "page";
                    } else {
                        double[] saved = savedPrayerLocation(MainActivity.this);
                        if (saved != null) { la = saved[0]; lo = saved[1]; where = "saved"; }
                    }
                    java.util.Calendar day = java.util.Calendar.getInstance();
                    String ds = String.format(java.util.Locale.US, "%02d-%02d-%04d",
                            day.get(java.util.Calendar.DAY_OF_MONTH), day.get(java.util.Calendar.MONTH) + 1,
                            day.get(java.util.Calendar.YEAR));
                    org.json.JSONObject t = timingsFor(ds, la, lo);
                    if (t == null) {
                        return "{\"ok\":false,\"why\":\"مقدرتش أجيب مواقيت اليوم (محتاج نت)\"}";
                    }
                    String[] en = {"Fajr", "Dhuhr", "Asr", "Maghrib", "Isha"};
                    String[] ar = {"الفجر", "الظهر", "العصر", "المغرب", "العشاء"};
                    org.json.JSONObject times = new org.json.JSONObject();
                    for (int i = 0; i < en.length; i++) {
                        String hm = t.optString(en[i], "");
                        int sp = hm.indexOf(' ');
                        if (sp > 0) { hm = hm.substring(0, sp); }
                        if (!hm.isEmpty()) { times.put(ar[i], hm); }
                    }
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("ok", true);
                    o.put("date", ds);
                    o.put("on", p.getBoolean("pray", false));
                    o.put("lat", la);
                    o.put("lon", lo);
                    o.put("location", where);
                    o.put("saved", "saved".equals(where));
                    o.put("method", 5);
                    o.put("times", times);
                    return o.toString();
                } catch (Throwable e) {
                    return "{\"ok\":false,\"why\":\"قراءة المواقيت فشلت: " + e.getClass().getSimpleName() + "\"}";
                }
            }
            @JavascriptInterface public void scheduleMorning(int minutes) {
                if (!isTrustedCaller()) { return; }
                try {
                    getSharedPreferences("nova", 0).edit().putBoolean("morning", true).putInt("morning_min", minutes).apply();
                    scheduleMorningAlarm(MainActivity.this, minutes);
                } catch (Exception e) { android.util.Log.w("Nova", "scheduleMorning failed: " + e); }
            }
            @JavascriptInterface public void cancelMorning() {
                if (!isTrustedCaller()) { return; }
                try {
                    getSharedPreferences("nova", 0).edit().putBoolean("morning", false).apply();
                    android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
                    Intent mi = new Intent(MainActivity.this, NotificationReceiver.class);
                    am.cancel(android.app.PendingIntent.getBroadcast(MainActivity.this, 7003, mi, android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE));
                } catch (Exception e) { android.util.Log.w("Nova", "cancelMorning failed: " + e); }
            }
            @JavascriptInterface public String waAccessState() {
                if (!isTrustedCaller()) { return "no"; }
                return WaListener.connected() ? "on" : "off";
            }
            /* Which native libraries actually shipped in this APK, and what the linker said if one refused.
               "not in the APK" and "in the APK but refused" must never read the same in the panel. */
            @JavascriptInterface public String nativeLibInfo() {
                if (!isTrustedCaller()) { return "{}"; }
                try {
                    org.json.JSONObject o = new org.json.JSONObject();
                    org.json.JSONArray abis = new org.json.JSONArray();
                    String[] sa = android.os.Build.SUPPORTED_ABIS;
                    if (sa != null) { for (int i = 0; i < sa.length; i++) { abis.put(sa[i]); } }
                    o.put("abis", abis);
                    String dir = null;
                    try { dir = getApplicationInfo().nativeLibraryDir; } catch (Throwable t) { dir = null; }
                    o.put("dir", dir == null ? "" : dir);
                    org.json.JSONArray libs = new org.json.JSONArray();
                    boolean hasLlama = false;
                    java.io.File d = dir == null ? null : new java.io.File(dir);
                    if (d != null && d.isDirectory()) {
                        String[] names = d.list();
                        if (names != null) {
                            for (int i = 0; i < names.length; i++) {
                                libs.put(names[i]);
                                if ("libnova_llama.so".equals(names[i])) { hasLlama = true; }
                            }
                        }
                    }
                    o.put("libs", libs);
                    o.put("hasLlama", hasLlama);
                    o.put("loadError", com.builder.htmlapp.engine.NativeLoad.lastError);
                    return o.toString();
                } catch (Throwable t) { return "{\"error\":\"" + t + "\"}"; }
            }

            @JavascriptInterface public void openNotificationAccess() {
                if (!isTrustedCaller()) { return; }
                runOnUiThread(new Runnable() { public void run() {
                    try { startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); } catch (Exception ignored) {}
                }});
            }
            @JavascriptInterface public String readWhatsApp() {
                if (!isTrustedCaller()) { return "ERROR"; }
                return WaListener.readWhatsApp();
            }
            @JavascriptInterface public void setBatteryAlert(boolean on) {
                if (!isTrustedCaller()) { return; }
                try { getSharedPreferences("nova", 0).edit().putBoolean("battery", on).apply(); } catch (Exception ignored) {}
            }
            @JavascriptInterface public boolean consumeQuickTalk() {
                if (!isTrustedCaller()) { return false; }
                boolean r = pendingTalk; pendingTalk = false; return r;
            }
            /** اللي اتشارك من تطبيق تاني، مرة واحدة: "" لو مفيش حاجة. */
            @JavascriptInterface public String consumeShare() {
                if (!isTrustedCaller()) { return ""; }
                String r = pendingShare; pendingShare = null; return r == null ? "" : r;
            }
            @JavascriptInterface public void quickTalk(boolean on) {
                if (!isTrustedCaller()) { return; }
                try {
                    getSharedPreferences("nova", 0).edit().putBoolean("quicktalk", on).apply();
                    if (on) { ensureNotificationPermission(); postQuickTalk(MainActivity.this); }
                    else { ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(7004); }
                } catch (Exception ignored) {}
            }
            @JavascriptInterface public String flashlight(boolean on) {
                if (!isTrustedCaller()) { return "no"; }
                try {
                    android.hardware.camera2.CameraManager cm = (android.hardware.camera2.CameraManager) getSystemService(CAMERA_SERVICE);
                    String[] ids = cm.getCameraIdList();
                    if (ids.length == 0) { return "none"; }
                    cm.setTorchMode(ids[0], on);
                    return "ok";
                } catch (Exception e) { return "error"; }
            }
            @JavascriptInterface public String setVolume(int percent) {
                if (!isTrustedCaller()) { return "no"; }
                try {
                    android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
                    int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
                    int v = Math.max(0, Math.min(max, Math.round(max * percent / 100f)));
                    am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, v, 0);
                    return "ok";
                } catch (Exception e) { return "error"; }
            }
            @JavascriptInterface public void cancelAdhkar() {
                if (!isTrustedCaller()) { return; }
                try {
                    getSharedPreferences("nova", 0).edit().putBoolean("adhkar", false).apply();
                    cancelAdhkarAlarms(MainActivity.this);
                } catch (Exception ignored) {}
            }
            @JavascriptInterface public void cancelNotification(int id) {
                if (!isTrustedCaller()) { return; }
                cancelAlarm(id);
            }
            @JavascriptInterface public void cancelReminder(int id) {
                if (!isTrustedCaller()) { return; }
                cancelAlarm(id);
            }
            /** The page's own /memory, as a short prompt block. Empty when memory is unavailable. */
            @JavascriptInterface public String memoryContext() {
                if (!isTrustedCaller()) { return ""; }
                try { return NovaMemory.promptContext(MainActivity.this); } catch (Exception e) { return ""; }
            }
            /** الفهرس المضغوط للمهارات (معرّف، اسم، «امتى»، تصنيف، قديمة؟) — نص المهارة مش هنا. */
            @JavascriptInterface public String skillIndex() {
                if (!isTrustedCaller()) { return "{\"count\":0,\"rows\":[]}"; }
                try { return skills().indexJson(); } catch (Throwable t) { return "{\"count\":0,\"rows\":[]}"; }
            }
            /**
             * مهارة واحدة للطلب ده، أو لا حاجة. الموديل مابيشوفش الفهرس أبداً: الترشيح بيحصل هنا
             * على الجهاز، واللي بيرجع للصفحة إما بلوك مهارة واحدة (≤1200 حرف) أو {"none":true}.
             * [allowed] معرّفات المهارات اللي فتحي سايبها شغالة، مفصولة بفاصلة؛ فاضي = كلهم مسموحين.
             */
            @JavascriptInterface public String skillPick(String text, String allowed) {
                if (!isTrustedCaller()) { return "{\"none\":true}"; }
                try {
                    java.util.Set<String> ok = null;
                    if (allowed != null && allowed.trim().length() > 0) {
                        ok = new java.util.HashSet<String>();
                        for (String s : allowed.split(",")) { if (s.trim().length() > 0) { ok.add(s.trim()); } }
                    }
                    com.builder.htmlapp.engine.skills.SkillCatalog.Pick p = skills().pick(text == null ? "" : text, ok);
                    if (p instanceof com.builder.htmlapp.engine.skills.SkillCatalog.Pick.One) {
                        com.builder.htmlapp.engine.skills.SkillCatalog.Pick.One one =
                            (com.builder.htmlapp.engine.skills.SkillCatalog.Pick.One) p;
                        return "{\"id\":" + jsQuote(one.getId()) + ",\"block\":" + jsQuote(one.getBlock()) + "}";
                    }
                    if (p instanceof com.builder.htmlapp.engine.skills.SkillCatalog.Pick.Shortlist) {
                        StringBuilder b = new StringBuilder();
                        for (String id : ((com.builder.htmlapp.engine.skills.SkillCatalog.Pick.Shortlist) p).getIds()) {
                            if (b.length() > 0) { b.append(','); }
                            b.append(jsQuote(id));
                        }
                        return "{\"shortlist\":[" + b + "]}";
                    }
                    return "{\"none\":true}";
                } catch (Throwable t) { return "{\"none\":true}"; }
            }
            /**
             * نوفا بتكتب مهارة فتحي في ملف، وتقراها تاني قبل ما تقول إنها اتعلمتها.
             *
             * الرد JSON فيه الدليل: `id` و`path` و`bytes` و`text` (اللي اتقرا من الملف بعد
             * الكتابة). لو `ok` مش true، `why` بيقول السبب الحقيقي، والصفحة بتقوله لفتحي زي ما هو.
             * بعد الكتابة الفهرس اللي في الذاكرة بيتصفّر، وإلا المهارة تتكتب وتفضل بره الاختيار.
             */
            @JavascriptInterface public String skillSave(String name, String whenLine, String text) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"\u0627\u0644\u0646\u062f\u0627\u0621 \u0645\u0646 \u0628\u0631\u0627 \u0627\u0644\u0635\u0641\u062d\u0629\"}"; }
                try {
                    com.builder.htmlapp.engine.skills.SkillWriter.Saved s = new com.builder.htmlapp.engine.skills.SkillWriter(
                        new java.io.File(getFilesDir(), "skills")).save(name, whenLine, text);
                    if (s.getOk()) { skills().invalidate(); }
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("ok", s.getOk());
                    o.put("id", s.getId());
                    o.put("path", s.getPath());
                    o.put("bytes", s.getBytes());
                    o.put("why", s.getWhy());
                    o.put("text", s.getText());
                    org.json.JSONArray tools = new org.json.JSONArray();
                    for (String t : s.getTools()) { tools.put(t); }
                    o.put("tools", tools);
                    return o.toString();
                } catch (Throwable t) { return "{\"ok\":false,\"why\":\"\u0641\u0634\u0644 \u0627\u0644\u062d\u0641\u0638\"}"; }
            }
            /** نص مهارة من ملفها، أو فاضي لو مفيش مهارة بالمعرّف ده. */
            @JavascriptInterface public String skillRead(String id) {
                if (!isTrustedCaller()) { return ""; }
                try {
                    String t = new com.builder.htmlapp.engine.skills.SkillWriter(
                        new java.io.File(getFilesDir(), "skills")).read(id == null ? "" : id.trim());
                    return t == null ? "" : t;
                } catch (Throwable t) { return ""; }
            }
            /** جواب صاحب الجهاز على سؤال البوابة: once | always | reject. «دايماً» بتتحول لقاعدة دايمة. */
            /**
             * جواب صاحب الجهاز. لازم يجيب معاه الـtoken اللي السؤال اتبعت بيه: رقم لوحده كان كفاية
             * لأي حاجة شغالة في الصفحة توافق على فعل ما شافتهوش، وللسؤال اللي عدّى وقته.
             */
            @JavascriptInterface public String gateAnswer(String id, String answer, String token) {
                if (!isTrustedCaller()) { return "{\"ok\":false}"; }
                com.builder.htmlapp.engine.GateAnswer a = "always".equalsIgnoreCase(answer)
                    ? com.builder.htmlapp.engine.GateAnswer.ALWAYS
                    : "reject".equalsIgnoreCase(answer)
                        ? com.builder.htmlapp.engine.GateAnswer.REJECT
                        : com.builder.htmlapp.engine.GateAnswer.ONCE;
                com.builder.htmlapp.engine.NovaOutcome out =
                    com.builder.htmlapp.engine.NovaGate.answer(id, token == null ? "" : token, a);
                if (out instanceof com.builder.htmlapp.engine.NovaOutcome.Granted) {
                    return "{\"ok\":true,\"retry\":true}";
                }
                boolean ok = out instanceof com.builder.htmlapp.engine.NovaOutcome.Ran
                    && ((com.builder.htmlapp.engine.NovaOutcome.Ran) out).getOk();
                return ok ? "{\"ok\":true}" : "{\"ok\":false}";
            }
            /** تنفيذ / تعليم / معاينة: الصفحة بتحفظ الاختيار، والخدمة بتقراه قبل أي ضغطة. */
            @JavascriptInterface public void setGuideMode(String mode) {
                if (!isTrustedCaller()) { return; }
                String m = mode == null ? "" : mode.trim().toLowerCase();
                if (!m.equals("guide") && !m.equals("preview") && !m.equals("execute")) { m = "execute"; }
                getSharedPreferences(com.builder.htmlapp.engine.GuideMode.KEY, 0)
                    .edit().putString("mode", m).apply();
            }

            @JavascriptInterface public String guideMode() {
                if (!isTrustedCaller()) { return "execute"; }
                return getSharedPreferences(com.builder.htmlapp.engine.GuideMode.KEY, 0)
                    .getString("mode", "execute");
            }

            /** «دوس على إرسال» بلا موديل: بتتقرا الشاشة ويتختار الزرار محليًا. */
            @JavascriptInterface public String a11yTapByText(String query) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"untrusted\"}"; }
                com.builder.htmlapp.NovaAccessibilityService svc = com.builder.htmlapp.NovaAccessibilityService.instance;
                if (svc == null) { return "{\"ok\":false,\"why\":\"no-service\"}"; }
                try { return svc.tapByText(query); } catch (Throwable t) { return "{\"ok\":false,\"why\":\"failed\"}"; }
            }

            /**
             * «شوف معايا»: وضع بيشغّله فتحي بإيده (زرار أو أمر)، وبيقفل بزرار أو أمر.
             * التشغيل من هنا بيروح لخدمة أمامية عشان الوضع يفضل شغال وهو في تطبيق تاني.
             */
            /**
             * «شوف معايا»: بيرجع "ok" أو "no-a11y" أو "fail".
             * لو خدمة الوصول مقفولة، شاشة الصلاحية بتتفتح من هنا بنفسها: فتحي بيدوس مرة واحدة بس.
             */
            @JavascriptInterface public String seeWithMe(boolean on) {
                if (!isTrustedCaller()) { return "untrusted"; }
                try {
                    if (!on) {
                        stopService(new android.content.Intent(MainActivity.this, com.builder.htmlapp.see.SeeWithMeService.class));
                        return "ok";
                    }
                    /* الخدمة مش مفعّلة: مفيش تنقّل من هنا. فتحي ٢٤ ديسمبر: «اتكت عليه حولتني لصفحة» —
                       القفزة دي كانت من السطر ده. الصفحة بقت تقول الكلام الأول، وبتنادي
                       seeWithMeOpenSettings لما هو يوافق، فالصفحة بتتفتح بضغطة منه مش لوحدها. */
                    if (com.builder.htmlapp.NovaAccessibilityService.instance == null) {
                        return "no-a11y";
                    }
                    android.content.Intent i = new android.content.Intent(MainActivity.this, com.builder.htmlapp.see.SeeWithMeService.class);
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
                    return "ok";
                } catch (Throwable t) {
                    return "fail";
                }
            }

            /* ---------- الإصلاح الذاتي: قياس ونقل وحجر، على ملفات التطبيق بس ---------- */
            private String repairRoot(String path) {
                if (path == null) { return null; }
                String t = path.trim();
                if (t.isEmpty() || t.contains("..")) { return null; }
                java.io.File f = new java.io.File(t);
                if (!f.isAbsolute()) { return null; }
                try {
                    String canon = f.getCanonicalPath();
                    String[] roots = new String[] { getFilesDir().getCanonicalPath(), getCacheDir().getCanonicalPath() };
                    for (String r : roots) {
                        if (canon.equals(r) || canon.startsWith(r + java.io.File.separator)) { return canon; }
                    }
                } catch (Throwable ignored) { }
                return null;
            }

            /** الحجم والبصمة المقيسين على الملف نفسه. */
            @JavascriptInterface public String repairMeasure(String path) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"untrusted\"}"; }
                String p = repairRoot(path);
                if (p == null) { return "{\"ok\":false,\"why\":\"path\"}"; }
                java.io.File f = new java.io.File(p);
                if (!f.isFile()) { return "{\"ok\":false,\"why\":\"missing\"}"; }
                java.io.InputStream in = null;
                try {
                    java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
                    in = new java.io.FileInputStream(f);
                    byte[] buf = new byte[65536];
                    int n;
                    long size = 0;
                    while ((n = in.read(buf)) > 0) { md.update(buf, 0, n); size += n; }
                    StringBuilder sb = new StringBuilder(64);
                    for (byte b : md.digest()) { sb.append(String.format("%02x", b)); }
                    return "{\"ok\":true,\"size\":" + size + ",\"sha256\":\"" + sb + "\"}";
                } catch (Throwable t) {
                    return "{\"ok\":false,\"why\":\"read\"}";
                } finally {
                    if (in != null) { try { in.close(); } catch (Throwable ignored) { } }
                }
            }

            /** نقلة واحدة. الهدف ميتكتبش فوقه، والاتنين جوه مجلدات التطبيق. */
            @JavascriptInterface public String repairMove(String from, String to) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"untrusted\"}"; }
                String a = repairRoot(from), b = repairRoot(to);
                if (a == null || b == null) { return "{\"ok\":false,\"why\":\"path\"}"; }
                java.io.File src = new java.io.File(a), dst = new java.io.File(b);
                if (!src.isFile()) { return "{\"ok\":false,\"why\":\"missing\"}"; }
                if (dst.exists()) { return "{\"ok\":false,\"why\":\"exists\"}"; }
                try {
                    java.io.File parent = dst.getParentFile();
                    if (parent != null && !parent.isDirectory() && !parent.mkdirs()) { return "{\"ok\":false,\"why\":\"mkdir\"}"; }
                    if (!src.renameTo(dst)) { return "{\"ok\":false,\"why\":\"rename\"}"; }
                    return "{\"ok\":true,\"to\":\"" + b.replace("\"", "") + "\"}";
                } catch (Throwable t) {
                    return "{\"ok\":false,\"why\":\"rename\"}";
                }
            }

            /** الحجر: الملف التالف بيتزح لمكان مالوش رجوع لمسار التشغيل. */
            @JavascriptInterface public String repairQuarantine(String path, String id) {
                if (!isTrustedCaller()) { return "{\"ok\":false,\"why\":\"untrusted\"}"; }
                String a = repairRoot(path);
                if (a == null) { return "{\"ok\":false,\"why\":\"path\"}"; }
                java.io.File src = new java.io.File(a);
                if (!src.isFile()) { return "{\"ok\":false,\"why\":\"missing\"}"; }
                String tag = (id == null || id.trim().isEmpty()) ? "unknown" : id.trim().replaceAll("[^A-Za-z0-9_.-]", "_");
                java.io.File dir = new java.io.File(getFilesDir(), "repair/quarantine");
                if (!dir.isDirectory() && !dir.mkdirs()) { return "{\"ok\":false,\"why\":\"mkdir\"}"; }
                java.io.File dst = new java.io.File(dir, System.currentTimeMillis() + "-" + tag + "-" + src.getName());
                try {
                    if (!src.renameTo(dst)) { return "{\"ok\":false,\"why\":\"rename\"}"; }
                    return "{\"ok\":true,\"to\":\"" + dst.getAbsolutePath().replace("\"", "") + "\"}";
                } catch (Throwable t) {
                    return "{\"ok\":false,\"why\":\"rename\"}";
                }
            }

            /** حالة الوضع ومين ماسك المايك، بنص واحد للصفحة. */
            /** بتفتح صفحة «تسهيل الاستخدام» لما الصفحة تقول إنها قالت الكلام لفتحي. مفيش تنقّل من غيرها. */
            @JavascriptInterface public boolean seeWithMeOpenSettings() {
                if (!isTrustedCaller()) { return false; }
                try {
                    startActivity(new android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                    return true;
                } catch (Throwable t) {
                    return false;
                }
            }
            @JavascriptInterface public String seeWithMeState() {
                if (!isTrustedCaller()) { return "{\"on\":false}"; }
                boolean on = com.builder.htmlapp.see.SeeWithMeService.isOn(MainActivity.this);
                /* a11y: هل خدمة نوفا مفعّلة دلوقتي؟ الصفحة محتاجاها قبل ما تدوس، عشان الزرار يوضّح
                   الحالة قبل الضغط، والكلام يتقال قبل أي انتقال لصفحة الإعدادات. */
                boolean a11y = com.builder.htmlapp.NovaAccessibilityService.instance != null;
                String mic = "";
                try { mic = com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.snapshot().replace("\"", ""); } catch (Throwable ignored) {}
                return "{\"on\":" + on + ",\"a11y\":" + a11y + ",\"mic\":\"" + mic + "\"}";
            }

            @JavascriptInterface public void toast(String message) {
                if (!isTrustedCaller()) { return; }
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
            }
            @JavascriptInterface public void vibrate(long ms) {
                if (!isTrustedCaller()) { return; }
                android.os.Vibrator vib;
                if (Build.VERSION.SDK_INT >= 31) {
                    android.os.VibratorManager vm = (android.os.VibratorManager) getSystemService(VIBRATOR_MANAGER_SERVICE);
                    vib = vm == null ? null : vm.getDefaultVibrator();
                } else {
                    vib = (android.os.Vibrator) getSystemService(VIBRATOR_SERVICE);
                }
                if (vib == null || !vib.hasVibrator()) {
                    showToast("No vibration motor available");
                    return;
                }
                if (Build.VERSION.SDK_INT >= 26) {
                    vib.vibrate(android.os.VibrationEffect.createOneShot(ms, 255));
                } else {
                    vib.vibrate(ms);
                }
                showToast("Vibrating");
            }
            @JavascriptInterface public void keepScreenOn(boolean on) {
                if (!isTrustedCaller()) { return; }
                final boolean f = on;
                runOnUiThread(new Runnable() { public void run() {
                    if (f) {
                        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    } else {
                        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    }
                    w.setKeepScreenOn(f);
                }});
                showToast(f ? "Screen will stay on" : "Keep screen on off");
            }
            @JavascriptInterface public void setFullscreen(boolean on) {
                if (!isTrustedCaller()) { return; }
                final boolean f = on;
                runOnUiThread(new Runnable() { public void run() {
                    android.view.View decor = getWindow().getDecorView();
                    if (f) {
                        decor.setSystemUiVisibility(
                            android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                            | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
                    } else {
                        decor.setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_VISIBLE);
                    }
                }});
            }
        }, "Android");
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT <= 28) {
            requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE"}, PERMISSION_REQUEST);
        }
        boolean hasSplash = false;
        try { getAssets().open("www/splash.html").close(); hasSplash = true; } catch (Exception ignored) {}
        if (hasSplash) {
            WebView sw = new WebView(this);
            sw.setBackgroundColor(com.builder.htmlapp.theme.NovaThemeStore.theme(MainActivity.this).splash);
            sw.loadUrl("file:///android_asset/www/splash.html");
            splashView = sw;
        } else {
            android.widget.FrameLayout fl = new android.widget.FrameLayout(this);
            fl.setBackgroundColor(com.builder.htmlapp.theme.NovaThemeStore.theme(MainActivity.this).splash);
            splashView = fl;
        }
        try { w.getSettings().setBlockNetworkLoads(com.builder.htmlapp.net.NovaNet.isOffline(this)); } catch (Exception ignored) {}
        android.util.Log.i("NOVA_STARTUP", "bridges_ready_ms=" + (android.os.SystemClock.elapsedRealtime() - splashStart));
        w.loadUrl("file:///android_asset/www/index.html");
        android.util.Log.i("NOVA_STARTUP", "page_load_requested_ms=" + (android.os.SystemClock.elapsedRealtime() - splashStart));
        setContentView(w);
        applyGateAnswer(getIntent());
        addContentView(splashView, new android.view.ViewGroup.LayoutParams(-1, -1));
    }
    /**
     * The one record of a failed microphone attempt, written after it failed. The answer for the step
     * that is now running is carried out here: the second answer lets go of what the app holds so the
     * next attempt starts clean.
     */
    private void micAttemptFailed(String reason) {
        com.builder.htmlapp.engine.asr.MicFallback.Result r =
            com.builder.htmlapp.engine.asr.MicFallback.INSTANCE.onFailedOpen(reason);
        if (r.getStep() == com.builder.htmlapp.engine.asr.MicFallback.Step.CLOSE_AND_RETRY) {
            releaseMicForWebView();
        }
    }

    /** Which of this app's own recorders hold the microphone, by name. */
    private String micHolders() {
        StringBuilder b = new StringBuilder();
        /* The single owner is the record, not the flag. glRun is a *request* to stop: it goes false
           before the reader thread has closed the recorder, so reading it here reported "free" while
           our own AudioRecord was still open. That is what the page's getUserMedia then failed on
           (NotReadableError) while the panel said nothing of ours was holding the mic. MicOwner keeps
           the token until the thread that owns the recorder has ended. */
        String owner = "";
        try { owner = com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.snapshot(); } catch (Throwable ignored) {}
        if (owner != null && !owner.isEmpty() && !owner.startsWith("free")) { b.append(owner); }
        try {
            if (com.builder.htmlapp.engine.asr.AsrBridge.INSTANCE.isRecording()) {
                if (b.length() > 0) { b.append(" "); }
                b.append("recogniser");
            }
        } catch (Throwable ignored) {}
        return b.toString().trim();
    }

    /**
     * Lets go of the microphone so the page can open it. Asks the reader thread to stop and waits for
     * it, because that thread is the only one that frees the recorder; freeing it here as well was the
     * double release. If the wait times out it says so instead of claiming the microphone is free.
     */
    private void releaseMicForWebView() {
        String held = micHolders();
        /* مفيش حاجة عندنا ماسكة = مفيش حاجة نعملها. اللي بنقيسه هنا ملكية المسجّل الحقيقية، مش glRun. */
        if (held.isEmpty()) { return; }
        com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.moveTo("live",
                com.builder.htmlapp.engine.asr.MicOwner.State.STOPPING);
        glRun = false;
        /* «اتطلب منه يقف» مش «اتقفل». بنستنى خيط القراءة بالاسم (هو اللي بيملك المسجّل)، وبعدها
           بنستنى الملكية نفسها — اللي بتغطي كمان الحالة اللي الخيط مات فيها من غير ما يحرّر.
           قبل كده الجسر كان بيرجع على طول، والصفحة تفتح getUserMedia والمسجل لسه مفتوح. */
        Thread reader = glRecThread;
        boolean readerDone = true;
        if (reader != null && reader != Thread.currentThread()) {
            try { reader.join(1500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            readerDone = !reader.isAlive();
            if (!readerDone) {
                android.util.Log.w("NOVA_MIC", "MIC_STOP_REQUEST path=live state=STOPPING timeout 1500 ms");
            }
        }
        boolean closed = readerDone;
        if (closed) {
            try { closed = com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.waitForRelease("live", 1500); } catch (Throwable ignored) {}
        }
        try { if (com.builder.htmlapp.engine.asr.AsrBridge.INSTANCE.isRecording()) { com.builder.htmlapp.engine.asr.AsrBridge.INSTANCE.cancel(); } } catch (Throwable ignored) {}
        if (closed) {
            try { com.builder.htmlapp.engine.asr.MicOwner.INSTANCE.release("live", "released-for-webview"); } catch (Throwable ignored) { }
            android.util.Log.i("NOVA_MIC", "released before getUserMedia: " + held + " (recorder closed)");
        } else {
            android.util.Log.w("NOVA_MIC", "MIC_STILL_OPEN before getUserMedia: " + held + " (not closed after 1500 ms)");
        }
    }

    private void postNotification(String title, String body) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel("alerts", "App alerts", NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(MainActivity.this, "alerts") : new Notification.Builder(MainActivity.this);
        b.setContentTitle(title).setContentText(body).setSmallIcon(android.R.drawable.ic_dialog_info).setAutoCancel(true);
        nm.notify((int) System.currentTimeMillis(), b.build());
    }
    private void showToast(final String message) {
        runOnUiThread(new Runnable() { public void run() {
            Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
        }});
    }
    private static String jsStr(String s) {
        if (s == null) { return "''"; }
        return "'" + s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ").replace("\r", " ") + "'";
    }
    private static void evalJs(final String js) {
        final WebView w = sWebView;
        if (w == null) { return; }
        w.post(new Runnable() { public void run() {
            try { w.evaluateJavascript(js, null); } catch (Throwable ignored) {}
        }});
    }
    static void reportUpdateProgress(final int pct, final String stage) {
        evalJs("if(window.__upProgress){window.__upProgress(" + pct + "," + jsStr(stage) + ");}");
    }
    static void reportUpdateError(final String msg) {
        evalJs("if(window.__upError){window.__upError(" + jsStr(msg) + ");}");
    }
    static void reportUpdateDone() {
        evalJs("if(window.__upDone){window.__upDone();}");
    }
    private long lastRmsMs = 0;
    private void startListening() {
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) {
            showToast("Voice recognition not available on this device");
            return;
        }
        try {
            if (sr != null) { sr.destroy(); }
            sr = android.speech.SpeechRecognizer.createSpeechRecognizer(this);
            sr.setRecognitionListener(new android.speech.RecognitionListener() {
                public void onReadyForSpeech(Bundle b) {}
                public void onBeginningOfSpeech() {}
                public void onRmsChanged(float r) {
                    long nowMs = System.currentTimeMillis();
                    if (nowMs - lastRmsMs < 70 || w == null) { return; }
                    lastRmsMs = nowMs;
                    final String rf = "window.__onRms && window.__onRms(" + r + ")";
                    w.post(new Runnable() { public void run() { w.evaluateJavascript(rf, null); }});
                }
                public void onBufferReceived(byte[] buf) {}
                public void onEndOfSpeech() {}
                public void onError(int error) { voiceCallback(null, error, 0f); }
                public void onResults(Bundle results) {
                    java.util.ArrayList<String> l = results.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
                    float[] cs = results.getFloatArray(android.speech.SpeechRecognizer.CONFIDENCE_SCORES);
                    float conf = (cs != null && cs.length > 0) ? cs[0] : -1f;
                    voiceCallback(l != null && !l.isEmpty() ? l.get(0) : null, 0, conf);
                }
                public void onPartialResults(Bundle b) {
                    java.util.ArrayList<String> pl = b.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
                    if (pl != null && !pl.isEmpty() && w != null) {
                        final String pf = "window.__onPartial && window.__onPartial(" + jsQuote(pl.get(0)) + ")";
                        w.post(new Runnable() { public void run() { w.evaluateJavascript(pf, null); }});
                    }
                }
                public void onEvent(int t, Bundle b) {}
            });
            Intent i = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "ar-EG");
            i.putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra("android.speech.extra.SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS", 1600L);
            i.putExtra("android.speech.extra.SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS", 1600L);
            sr.startListening(i);
        } catch (Exception e) { showToast("Voice input failed"); }
    }
    private void fetchCallback(final int id, final boolean ok, final String body) {
        fetchCallback(id, ok, body, 0, 0);
    }
    /**
     * نفس النداء ومعاه دليل الجلب: كود الحالة وعدد البايتات اللي وصلت فعلًا.
     *
     * ليه: الصفحة كانت بتعرف «نجح/فشل» وبس، فمقدرتش تقول للموديل ولا لفتحي حاجة عن الجلب
     * نفسه (HTTP كام، والصفحة كبيرة قد إيه). من غير الرقمين دول، أي جملة «فتحت الصفحة» تبقى
     * ادعاء، والصفحة ماعندهاش دليل تعرضه.
     */
    private void fetchCallback(final int id, final boolean ok, final String body, final int status, final int bytes) {
        if (w == null) { return; }
        final String f = "window.__onFetch && window.__onFetch(" + id + "," + (ok ? "true" : "false") + ","
            + jsQuoteBig(body) + "," + status + "," + bytes + ")";
        w.post(new Runnable() { public void run() { w.evaluateJavascript(f, null); }});
    }
    private String jsQuoteBig(String s) {
        if (s == null) { return "\"\""; }
        String r = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", " ").replace("\n", " ")
            .replace("\u2028", " ").replace("\u2029", " ");
        return "\"" + r + "\"";
    }
    private byte[] httpPostJson(String urlStr, String json, String key) throws Exception {
        if (com.builder.htmlapp.net.NovaNet.isOffline(this)) { throw new Exception(com.builder.htmlapp.net.NovaNet.refuse("الصوت من جوجل")); }
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(urlStr).openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("x-goog-api-key", key);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(30000);
        conn.setDoOutput(true);
        java.io.OutputStream os = conn.getOutputStream();
        os.write(json.getBytes("UTF-8"));
        os.close();
        int code = conn.getResponseCode();
        java.io.InputStream in = code == 200 ? conn.getInputStream() : conn.getErrorStream();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int r;
        while ((r = in.read(buf)) != -1) { bos.write(buf, 0, r); }
        in.close();
        conn.disconnect();
        if (code != 200) { throw new Exception("http " + code); }
        return bos.toByteArray();
    }
    private String jsJson(String v) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '"' || c == '\\') { b.append('\\').append(c); }
            else if (c == '\n') { b.append("\\n"); }
            else if (c == '\r') { b.append(" "); }
            else if (c == '\t') { b.append(" "); }
            else if (c < 32) { b.append(' '); }
            else { b.append(c); }
        }
        return b.toString();
    }
    private String extractAudioB64(String json) {
        int i = json.indexOf("\"data\"");
        while (i >= 0) {
            int q1 = json.indexOf('"', i + 6);
            int q2 = q1 < 0 ? -1 : json.indexOf('"', q1 + 1);
            if (q2 > q1) {
                String v = json.substring(q1 + 1, q2);
                if (v.length() > 500) { return v; }
            }
            i = json.indexOf("\"data\"", i + 6);
        }
        return null;
    }
    private byte[] geminiTts(String text, String key, String voice) {
        String t = jsJson(text);
        String tm = "";
        try { tm = getSharedPreferences("nova", 0).getString("ttsModel", ""); } catch (Exception e) {}
        if (tm == null || tm.length() == 0 || !tm.matches("[A-Za-z0-9._-]+")) { tm = "gemini-3.8-flash-tts"; }
        String tm2 = tm.equals("gemini-3.8-flash-tts") ? "gemini-2.5-flash-preview-tts" : tm;
        try {
            String ann = ttsStyleOk ? ",\"annotations\":[{\"type\":\"speech_metadata\",\"style\":\"warm, soft and natural, like a friendly Egyptian woman chatting with a close friend, relaxed pacing with small natural pauses\"}]" : "";
            String body = "{\"model\":\"" + tm + "\",\"input\":[{\"type\":\"user_input\",\"content\":[{\"type\":\"text\",\"text\":\"" + t + "\"" + ann + "}]}],\"response_format\":{\"type\":\"audio\"},\"generation_config\":{\"speech_config\":[{\"voice\":\"" + jsJson(voice) + "\"}]}}";
            byte[] resp = httpPostJson("https://generativelanguage.googleapis.com/v1beta/interactions", body, key);
            String b64 = extractAudioB64(new String(resp, "UTF-8"));
            if (b64 != null) { return android.util.Base64.decode(b64, android.util.Base64.DEFAULT); }
            if (ttsStyleOk) { ttsStyleOk = false; return geminiTts(text, key, voice); }
        } catch (Exception e) {
            if (ttsStyleOk) { ttsStyleOk = false; return geminiTts(text, key, voice); }
        }
        try {
            String body = "{\"contents\":[{\"parts\":[{\"text\":\"" + t + "\"}]}],\"generationConfig\":{\"responseModalities\":[\"AUDIO\"],\"speechConfig\":{\"voiceConfig\":{\"prebuiltVoiceConfig\":{\"voiceName\":\"" + jsJson(voice) + "\"}}}}}";
            byte[] resp = httpPostJson("https://generativelanguage.googleapis.com/v1beta/models/" + tm2 + ":generateContent", body, key);
            String b64 = extractAudioB64(new String(resp, "UTF-8"));
            if (b64 != null) {
                byte[] pcm = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                if (pcm.length > 4 && pcm[0] == 'R' && pcm[1] == 'I' && pcm[2] == 'F' && pcm[3] == 'F') { return pcm; }
                return wrapWav(pcm);
            }
        } catch (Exception e) {}
        return null;
    }
    private byte[] wrapWav(byte[] pcm) {
        int rate = 24000;
        int dataLen = pcm.length;
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        try {
            o.write(new byte[]{'R','I','F','F'});
            writeLeInt(o, 36 + dataLen);
            o.write(new byte[]{'W','A','V','E','f','m','t',' '});
            writeLeInt(o, 16);
            writeLeShort(o, 1);
            writeLeShort(o, 1);
            writeLeInt(o, rate);
            writeLeInt(o, rate * 2);
            writeLeShort(o, 2);
            writeLeShort(o, 16);
            o.write(new byte[]{'d','a','t','a'});
            writeLeInt(o, dataLen);
            o.write(pcm);
        } catch (Exception e) {}
        return o.toByteArray();
    }
    private void writeLeInt(java.io.ByteArrayOutputStream o, int v) {
        o.write(v & 0xFF); o.write((v >> 8) & 0xFF); o.write((v >> 16) & 0xFF); o.write((v >> 24) & 0xFF);
    }
    private void writeLeShort(java.io.ByteArrayOutputStream o, int v) {
        o.write(v & 0xFF); o.write((v >> 8) & 0xFF);
    }
    private void playBytesSync(byte[] wav) throws Exception {
        if (w != null) { w.post(new Runnable() { public void run() { w.evaluateJavascript("window.__onSpeakStart && window.__onSpeakStart()", null); }}); }
        final java.io.File f = java.io.File.createTempFile("novag", ".wav", getCacheDir());
        java.io.FileOutputStream fos = new java.io.FileOutputStream(f);
        fos.write(wav);
        fos.close();
        /* The player is released before playFileSync returns, so deleting the file here cannot pull
           the audio out from under a player that is still reading it. */
        try { playFileSync(f); } finally { f.delete(); }
    }
    /**
     * The engines that still live here (Gemini and ElevenLabs) fall back to the phone's voice, and
     * that voice now belongs to the one speech owner like everything else.
     */
    private void speakInternal(final String text) {
        speech().speakSystem(text);
    }
    private java.util.List<String> splitSentences(String text) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        String t = text == null ? "" : text.replace("*", "").replace("#", "").replace("`", "").trim();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            cur.append(c);
            boolean end = c == '.' || c == '!' || c == '?' || c == '\u061F' || c == '\n';
            int minLen = out.isEmpty() ? 25 : 60;
            if ((end && cur.length() >= minLen) || cur.length() >= 230) {
                String s = cur.toString().trim();
                if (s.length() > 0) { out.add(s); }
                cur.setLength(0);
            }
        }
        String last = cur.toString().trim();
        if (last.length() > 0) {
            if (!out.isEmpty() && last.length() < 20) { out.set(out.size() - 1, out.get(out.size() - 1) + " " + last); }
            else { out.add(last); }
        }
        return out;
    }
    /**
     * One chunk, played to its end and released before this returns. The rules live in
     * {@link com.builder.htmlapp.speech.ChunkPlayer} so the JVM tests can run them; this method only
     * hands it the file and turns a failure into an exception.
     *
     * What used to be here, and what it cost: a MediaPlayer field the whole activity shared, released
     * only when the next chunk started or when something called stop, with no release at all on the
     * timeout and error paths. It also returned as soon as onCompletion fired - which is the moment
     * the last sample reached the output, not the moment it left the speaker. The next chunk's
     * stop() then threw away whatever the device still held: a click and a clipped last word at the
     * end of every sentence. That is measured in qa/chunk-player, before and after.
     */
    private void playFileSync(final java.io.File f) throws Exception {
        if (cancelled()) { throw new Exception("playback: cancelled"); }
        chunks().play(f.getAbsolutePath());
    }

    /** The one chunk player for this activity, made on first use. */
    private synchronized com.builder.htmlapp.speech.ChunkPlayer chunks() {
        if (chunks == null) {
            chunks = new com.builder.htmlapp.speech.ChunkPlayer(
                new MediaChunkDevice(),
                new com.builder.htmlapp.speech.ChunkPlayer.Clock() {
                    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
                    public long now() { return android.os.SystemClock.uptimeMillis(); }
                    public void postDelayed(Runnable r, long delayMs) { h.postDelayed(r, delayMs); }
                    public void removeCallbacks(Runnable r) { h.removeCallbacks(r); }
                },
                new com.builder.htmlapp.speech.ChunkPlayer.Log() {
                    public void line(String event, int gen, String detail) {
                        try { android.util.Log.i("Nova", "chunk_player " + event + " gen=" + gen + " " + detail); }
                        catch (Throwable ignored) {}
                    }
                });
        }
        return chunks;
    }

    /** The Android side of {@link com.builder.htmlapp.speech.ChunkPlayer}: one MediaPlayer per chunk. */
    private final class MediaChunkDevice implements com.builder.htmlapp.speech.ChunkPlayer.Device {
        private android.media.MediaPlayer p;
        private int pGen = 0;

        public void start(final int gen, final String path) {
            runOnUiThread(new Runnable() { public void run() {
                releaseAny("replaced");
                final android.media.MediaPlayer np = new android.media.MediaPlayer();
                p = np;
                pGen = gen;
                try {
                    np.setAudioAttributes(new android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build());
                    /* Listeners before preparation: a player that fails at once must still be heard. */
                    np.setOnCompletionListener(new android.media.MediaPlayer.OnCompletionListener() {
                        public void onCompletion(android.media.MediaPlayer m) { chunks().onCompleted(gen); }
                    });
                    np.setOnErrorListener(new android.media.MediaPlayer.OnErrorListener() {
                        public boolean onError(android.media.MediaPlayer m, int what, int extra) {
                            chunks().onError(gen, "what=" + what + " extra=" + extra);
                            return true;
                        }
                    });
                    np.setDataSource(path);
                    np.prepare();
                    np.start();
                    chunks().onStarted(gen);
                } catch (Throwable t) {
                    chunks().onError(gen, "setup:" + t.getClass().getSimpleName());
                }
            }});
        }

        public void release(final int gen, final String why) {
            runOnUiThread(new Runnable() { public void run() {
                if (p != null && pGen == gen) { releaseAny(why); }
            }});
        }

        /** The only place a player goes away, on the UI thread, whatever generation asked. */
        private void releaseAny(String why) {
            final android.media.MediaPlayer old = p;
            if (old == null) { return; }
            p = null;
            pGen = 0;
            try { old.setOnCompletionListener(null); } catch (Throwable ignored) {}
            try { old.setOnErrorListener(null); } catch (Throwable ignored) {}
            try { if (old.isPlaying()) { old.stop(); } } catch (Throwable ignored) {}
            try { old.reset(); } catch (Throwable ignored) {}
            try { old.release(); } catch (Throwable ignored) {}
        }
    }

    /* ---- audio focus for the cloud voice: the in-app music player really does play over a reply ---- */

    private void takeSpeechFocus() {
        if (speechFocusHeld) { return; }
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) { return; }
            if (Build.VERSION.SDK_INT >= 26) {
                android.media.AudioFocusRequest r = new android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(new android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setWillPauseWhenDucked(false)
                    .build();
                speechFocusRequest = r;
                speechFocusHeld = am.requestAudioFocus(r) == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            } else {
                speechFocusHeld = am.requestAudioFocus(null, android.media.AudioManager.STREAM_MUSIC,
                    android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            }
        } catch (Throwable t) { speechFocusHeld = false; }
        try { android.util.Log.i("Nova", "speech_focus taken=" + speechFocusHeld); } catch (Throwable ignored) {}
    }

    private void dropSpeechFocus(String why) {
        if (!speechFocusHeld && speechFocusRequest == null) { return; }
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) {
                if (Build.VERSION.SDK_INT >= 26 && speechFocusRequest instanceof android.media.AudioFocusRequest) {
                    am.abandonAudioFocusRequest((android.media.AudioFocusRequest) speechFocusRequest);
                } else {
                    am.abandonAudioFocus(null);
                }
            }
        } catch (Throwable ignored) {}
        speechFocusRequest = null;
        speechFocusHeld = false;
        try { android.util.Log.i("Nova", "speech_focus released why=" + why); } catch (Throwable ignored) {}
    }
    /* ===== reminders the page scheduled, kept so a reboot does not lose them ===== */
    private static final String REM_PREFS = "nova_reminders";

    private static String remKey(int id) { return "r_" + id; }

    static void rememberReminder(android.content.Context c, int id, String title, String body, boolean speak, long at) {
        try {
            c.getSharedPreferences(REM_PREFS, 0).edit()
                .putString(remKey(id), at + "|" + (speak ? 1 : 0) + "|" + (title == null ? "" : title) + "|" + (body == null ? "" : body))
                .apply();
        } catch (Exception e) { android.util.Log.w("Nova", "rememberReminder: " + e); }
    }

    static void forgetReminder(android.content.Context c, int id) {
        try { c.getSharedPreferences(REM_PREFS, 0).edit().remove(remKey(id)).apply(); }
        catch (Exception e) { android.util.Log.w("Nova", "forgetReminder: " + e); }
    }

    /** What the app knows about one reminder, for the contract's verifier: armed, fired, or nothing.
     *  Android has no query for an armed alarm, so this reads our own store of what we armed. */
    public static String reminderState(android.content.Context c, int id) {
        try {
            android.content.SharedPreferences sp = c.getSharedPreferences(REM_PREFS, 0);
            String fired = sp.getString("f_" + id, "");
            if (fired != null && fired.length() > 0) { return "fired"; }
            String v = sp.getString(remKey(id), "");
            if (v == null || v.length() == 0) { return null; }
            String[] p = v.split("\\|", 4);
            if (p.length < 4) { return null; }
            long at = 0L;
            /* الشكل المتخزن "at|speak|title|body": الوقت في p[0]. كان بيقرا p[3] (النص) ويفشل
               دايمًا، فreminderState كانت بترجع null لمؤقت شغال. */
            try { at = Long.parseLong(p[0]); } catch (Exception ignored) { }
            return at > System.currentTimeMillis() ? "armed" : null;
        } catch (Throwable t) { return null; }
    }

    /** Records that a reminder rang. The scheduling record stays what it was; this is a second fact. */
    public static void markReminderFired(android.content.Context c, int id, long at) {
        try {
            c.getSharedPreferences(REM_PREFS, 0).edit().putString("f_" + id, String.valueOf(at)).apply();
        } catch (Throwable ignored) { }
    }

    /** Arms one reminder. Falls back to an inexact alarm and says so in the log. */
    static boolean armReminder(android.content.Context c, int id, String title, String body, boolean speak, long atMs) {
        try {
            Intent i = new Intent(c, NotificationReceiver.class);
            i.putExtra("id", id);
            i.putExtra("title", title);
            i.putExtra("body", body);
            i.putExtra("speak", speak);
            android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(c, id, i,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(ALARM_SERVICE);
            if (am == null) { return false; }
            try {
                am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, atMs, pi);
            } catch (Exception e) {
                android.util.Log.w("Nova", "exact alarm refused for " + id + ", falling back to an inexact alarm: " + e);
                am.set(android.app.AlarmManager.RTC_WAKEUP, atMs, pi);
            }
            return true;
        } catch (Exception e) {
            android.util.Log.w("Nova", "armReminder " + id + " failed: " + e);
            return false;
        }
    }

    /** Called from BootReceiver: re-arms every reminder still in the future, drops the ones that passed. */
    public static void restoreReminders(android.content.Context c) {
        try {
            android.content.SharedPreferences sp = c.getSharedPreferences(REM_PREFS, 0);
            long now = System.currentTimeMillis();
            int restored = 0;
            for (java.util.Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                String v = String.valueOf(e.getValue());
                String[] f = v.split("\\|", 4);
                if (f.length < 4 || !e.getKey().startsWith("r_")) { sp.edit().remove(e.getKey()).apply(); continue; }
                long at;
                try { at = Long.parseLong(f[0]); } catch (Exception bad) { sp.edit().remove(e.getKey()).apply(); continue; }
                if (at <= now) { sp.edit().remove(e.getKey()).apply(); continue; }
                int id;
                try { id = Integer.parseInt(e.getKey().substring(2)); } catch (Exception bad) { continue; }
                if (armReminder(c, id, f[2], f[3], "1".equals(f[1]), at)) { restored++; }
            }
            android.util.Log.i("Nova", "reminders restored after boot: " + restored);
        } catch (Exception e) {
            android.util.Log.w("Nova", "restoreReminders failed: " + e);
        }
    }

    public static void scheduleAdhkarAlarms(android.content.Context c, int morningMin, int eveningMin) {
        scheduleAdhkarOne(c, 7001, morningMin, "adhkar_m", "\u0623\u0630\u0643\u0627\u0631 \u0627\u0644\u0635\u0628\u0627\u062d");
        scheduleAdhkarOne(c, 7002, eveningMin, "adhkar_e", "\u0623\u0630\u0643\u0627\u0631 \u0627\u0644\u0645\u0633\u0627\u0621");
    }
    public static void scheduleMorningAlarm(android.content.Context c, int minutesOfDay) {
        scheduleAdhkarOne(c, 7003, minutesOfDay, "morning_nudge", "\u0635\u0628\u0627\u062d \u0627\u0644\u062e\u064a\u0631 \u064a\u0627 \u0641\u062a\u062d\u064a");
    }
    private static void scheduleAdhkarOne(android.content.Context c, int id, int minutesOfDay, String kind, String title) {
        try {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            cal.set(java.util.Calendar.HOUR_OF_DAY, minutesOfDay / 60);
            cal.set(java.util.Calendar.MINUTE, minutesOfDay % 60);
            cal.set(java.util.Calendar.SECOND, 0);
            if (cal.getTimeInMillis() <= System.currentTimeMillis()) { cal.add(java.util.Calendar.DAY_OF_YEAR, 1); }
            Intent i = new Intent(c, NotificationReceiver.class);
            i.putExtra("id", id);
            i.putExtra("title", title);
            i.putExtra("kind", kind);
            i.putExtra("speak", !"morning_nudge".equals(kind));
            android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(c, id, i, android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(ALARM_SERVICE);
            try {
                am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pi);
            } catch (Exception e) {
                am.set(android.app.AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pi);
            }
        } catch (Exception ignored) {}
    }
    /* ===== أذان الصلاة في الخلفية =====
       الصفحة بتدي الإحداثيات مرة واحدة، والطبقة الأصلية بقت هي اللي بتجيب المواقيت وتضرب المنبهات
       وتعيد ضربها كل يوم. قبل كده الصفحة كانت بتضرب ٣ أيام قدام بس، فلما التطبيق يقفل تلات أيام
       الأذان كان بيقف من غير ما حد يعرف. */
    /** هل النظام سامح بالمنبه الدقيق؟ من غيره المنبهات بتتأخر، فالحالة بتتعرض للمستخدم. */
    public static String exactAlarmStateFor(android.content.Context c) {
        try {
            if (Build.VERSION.SDK_INT < 31) { return "granted"; }
            android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(ALARM_SERVICE);
            if (am == null) { return "na"; }
            return am.canScheduleExactAlarms() ? "granted" : "denied";
        } catch (Throwable t) { return "na"; }
    }

    /** التجديل القديم: بيشغّل الأذان من غير ما يحفظ موقع. الحفظ بقى قرار لوحده. */
    public static void schedulePrayerAlarms(final android.content.Context c, final double lat, final double lon) {
        schedulePrayerAlarms(c, lat, lon, false);
    }

    /**
     * الإحداثيات المحفوظة للأذان، أو null لو المستخدم ما وافقش على حفظها. كل قراءة لموقع محفوظ
     * بتمر من هنا، عشان ما يبقاش فيه رجوع لإحداثيات قديمة من غير موافقة.
     */
    public static double[] savedPrayerLocation(android.content.Context c) {
        try {
            android.content.SharedPreferences p = c.getSharedPreferences("nova", 0);
            if (!p.getBoolean("pray_loc_saved", false)) { return null; }
            return new double[]{Double.parseDouble(p.getString("pray_lat", "30.79")),
                    Double.parseDouble(p.getString("pray_lon", "31.0"))};
        } catch (Throwable t) { return null; }
    }

    /** مسح الموقع المحفوظ للأذان: بيتنادى لما المستخدم يرفض الحفظ. */
    public static void forgetPrayerLocation(android.content.Context c) {
        try {
            c.getSharedPreferences("nova", 0).edit().remove("pray_lat").remove("pray_lon")
                    .putBoolean("pray_loc_saved", false).apply();
        } catch (Throwable ignored) {}
    }

    /** تشغيل الأذان: بيدّي الإحداثيات للمنبهات، وبيحفظها بس لما remember. */
    public static void armPrayer(android.content.Context c, double lat, double lon, boolean remember) {
        if (remember) {
            schedulePrayerAlarms(c, lat, lon, true);
        } else {
            forgetPrayerLocation(c);
            schedulePrayerAlarms(c, lat, lon, false);
        }
    }

    /** إعادة تجديل بعد إعادة تشغيل أو بعد أذان ضرب: من الحالة المحفوظة بموافقتها. */
    public static void rearmPrayerFromState(android.content.Context c) {
        try {
            if (!c.getSharedPreferences("nova", 0).getBoolean("pray", false)) { return; }
        } catch (Throwable t) { return; }
        double[] saved = savedPrayerLocation(c);
        if (saved != null) { schedulePrayerAlarms(c, saved[0], saved[1], true); }
        else { schedulePrayerAlarms(c, 30.79, 31.0, false); }
    }

    public static void schedulePrayerAlarms(final android.content.Context c, final double lat, final double lon, final boolean remember) {
        final android.content.Context app = c.getApplicationContext();
        android.content.SharedPreferences.Editor ed = app.getSharedPreferences("nova", 0).edit().putBoolean("pray", true);
        if (remember) {
            ed.putString("pray_lat", String.valueOf(lat)).putString("pray_lon", String.valueOf(lon))
                    .putBoolean("pray_loc_saved", true);
        }
        ed.apply();
        new Thread(new Runnable() { public void run() {
            try {
                String[] en = {"Fajr", "Dhuhr", "Asr", "Maghrib", "Isha"};
                String[] ar = {"\u0627\u0644\u0641\u062c\u0631", "\u0627\u0644\u0638\u0647\u0631", "\u0627\u0644\u0639\u0635\u0631", "\u0627\u0644\u0645\u063a\u0631\u0628", "\u0627\u0644\u0639\u0634\u0627\u0621"};
                java.util.Calendar day = java.util.Calendar.getInstance();
                for (int d = 0; d < 2; d++) {
                    String ds = String.format(java.util.Locale.US, "%02d-%02d-%04d",
                            day.get(java.util.Calendar.DAY_OF_MONTH), day.get(java.util.Calendar.MONTH) + 1,
                            day.get(java.util.Calendar.YEAR));
                    org.json.JSONObject t = timingsFor(ds, lat, lon);
                    if (t != null) {
                        for (int i = 0; i < en.length; i++) {
                            String hm = t.optString(en[i], "");
                            int sp = hm.indexOf(':');
                            if (sp <= 0) { continue; }
                            int hh, mm;
                            try {
                                hh = Integer.parseInt(hm.substring(0, sp).trim());
                                mm = Integer.parseInt(hm.substring(sp + 1, sp + 3).trim());
                            } catch (Throwable bad) { continue; }
                            java.util.Calendar w = (java.util.Calendar) day.clone();
                            w.set(java.util.Calendar.HOUR_OF_DAY, hh);
                            w.set(java.util.Calendar.MINUTE, mm);
                            w.set(java.util.Calendar.SECOND, 0);
                            long delay = w.getTimeInMillis() - 10L * 60L * 1000L - System.currentTimeMillis();
                            if (delay < 5000) { continue; }
                            armPrayer(app, 9100 + d * 10 + i,
                                    "\u0628\u0627\u0642\u064a 10 \u062f\u0642\u0627\u064a\u0642 \u0639\u0644\u0649 \u0623\u0630\u0627\u0646 " + ar[i],
                                    "\u0628\u0627\u0642\u064a \u0639\u0634\u0631 \u062f\u0642\u0627\u064a\u0642 \u0639\u0644\u0649 \u0623\u0630\u0627\u0646 " + ar[i], delay);
                        }
                    }
                    day.add(java.util.Calendar.DAY_OF_YEAR, 1);
                }
            } catch (Throwable ignored) {}
        }}, "nova-prayer").start();
    }

    private static org.json.JSONObject timingsFor(String date, double lat, double lon) {
        java.net.HttpURLConnection cn = null;
        try {
            String url = "https://api.aladhan.com/v1/timings/" + date
                    + "?latitude=" + String.format(java.util.Locale.US, "%.3f", lat)
                    + "&longitude=" + String.format(java.util.Locale.US, "%.3f", lon) + "&method=5";
            cn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            cn.setConnectTimeout(15000);
            cn.setReadTimeout(15000);
            if (cn.getResponseCode() != 200) { return null; }
            java.io.InputStream in = cn.getInputStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) { bo.write(buf, 0, n); }
            in.close();
            org.json.JSONObject o = new org.json.JSONObject(bo.toString("UTF-8"));
            org.json.JSONObject data = o.optJSONObject("data");
            return data == null ? null : data.optJSONObject("timings");
        } catch (Throwable t) {
            return null;
        } finally {
            if (cn != null) { try { cn.disconnect(); } catch (Throwable ignored) {} }
        }
    }

    private static void armPrayer(android.content.Context c, int id, String title, String body, long delayMs) {
        try {
            android.content.Intent i = new android.content.Intent(c, NotificationReceiver.class);
            i.putExtra("id", id);
            i.putExtra("title", title);
            i.putExtra("body", body);
            i.putExtra("kind", "prayer");
            i.putExtra("speak", true);
            android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(c, id, i,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(ALARM_SERVICE);
            long at = System.currentTimeMillis() + delayMs;
            /* أندرويد ١٤ بيرفض المنبه الدقيق لو الإذن مقفول. قبل كده الاستثناء كان بيتبلع
               (catch Throwable ignored) فالمنبه عمره ما اتظبط والصفحة مش بتقول حاجة —
               ده البند ٦ في مراجعة سلمى. دلوقتي: منبه عادي + سطر في اللوج بالنص. */
            try {
                if (android.os.Build.VERSION.SDK_INT >= 23) {
                    am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi);
                } else {
                    am.setExact(android.app.AlarmManager.RTC_WAKEUP, at, pi);
                }
            } catch (Throwable refused) {
                am.set(android.app.AlarmManager.RTC_WAKEUP, at, pi);
                android.util.Log.w("Nova", com.builder.htmlapp.alarm.AlarmPlan.INSTANCE.note(
                    com.builder.htmlapp.alarm.AlarmPlan.Mode.INEXACT, "الأذان") + " (" + refused + ")");
            }
        } catch (Throwable ignored) {}
    }

    public static void cancelPrayerAlarms(android.content.Context c) {
        try {
            c.getSharedPreferences("nova", 0).edit().putBoolean("pray", false).apply();
            android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(ALARM_SERVICE);
            for (int d = 0; d < 2; d++) {
                for (int i = 0; i < 5; i++) {
                    android.content.Intent in = new android.content.Intent(c, NotificationReceiver.class);
                    android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(c, 9100 + d * 10 + i, in,
                            android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
                    am.cancel(pi);
                }
            }
        } catch (Throwable ignored) {}
    }

    public static void cancelAdhkarAlarms(android.content.Context c) {
        try {
            android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(ALARM_SERVICE);
            int[] ids = new int[]{7001, 7002};
            for (int id : ids) {
                Intent i = new Intent(c, NotificationReceiver.class);
                android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(c, id, i, android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
                am.cancel(pi);
            }
        } catch (Exception ignored) {}
    }
    private void speakDone() {
        if (w == null) { return; }
        w.post(new Runnable() { public void run() { w.evaluateJavascript("window.__onSpeakDone && window.__onSpeakDone()", null); }});
    }
    private void voiceCallback(final String text, final int error, final float conf) {
        if (w == null) { return; }
        final String f = text != null
            ? "window.__onVoice && window.__onVoice(" + jsQuote(text) + "," + conf + ")"
            : "window.__onVoiceError && window.__onVoiceError(" + error + ")";
        w.post(new Runnable() { public void run() { w.evaluateJavascript(f, null); }});
    }
    private String jsQuote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ") + "\"";
    }
    /** خطوة من مهمة الموبايل، بتروح للصفحة سطر سطر وهي شغالة. */
    private void agentStep(String line) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("step", line == null ? "" : line);
            agentJs("window.__onAgentStep&&window.__onAgentStep(" + jsQuote(o.toString()) + ")");
        } catch (Throwable ignored) {}
    }
    /** نهاية المهمة: النتيجة، أو سبب إنها ما بدأتش. */
    /* ---- فحص عنوان السيرفر: في الخلفية ومتخزن، مش متزامن على خيط الجسور ---- */
    private volatile String diagProbeUrl = "";
    private volatile boolean diagProbeAlive = false;
    private volatile String diagProbeError = "";
    private volatile long diagProbeAt = 0L;
    private volatile int diagProbeCode = -1;
    private volatile boolean diagProbeRunning = false;
    /* قراءات الملفات (سجل الأوامر وتدقيق الصور) بتتحسب في الخلفية وتتخزن: phoneDiagJson مابيعملش
       I/O على خيط الجسور، لأن أي وقفة هناك بتوقف الصفحة كلها. */
    private volatile boolean diagFilesAt = false;
    private volatile long diagFilesReadAt = 0L;
    private volatile boolean diagFilesRunning = false;
    private volatile int diagOcrSeen = 0;
    private volatile long diagOcrAt = 0L;
    private volatile long diagOcrChars = 0L;
    private volatile long diagVisionAt = 0L;
    private volatile boolean diagVisionOk = false;
    private volatile String diagVisionProvider = "";
    private static final long DIAG_FILES_FRESH_MS = 120000L;

    /** بيقرا الملفين في الخيط ده وبيخزن النتيجة؛ phoneDiagJson بيقرا المتخزن بس. */
    private void refreshDiagFiles() {
        if (diagFilesRunning) { return; }
        diagFilesRunning = true;
        new Thread(new Runnable() { public void run() {
            try {
                long[] ocr = lastOcrRead();
                diagOcrSeen = ocr == null ? 0 : 1;
                diagOcrAt = ocr == null ? 0L : ocr[0];
                diagOcrChars = ocr == null ? 0L : ocr[1];
            } catch (Throwable ignored) { }
            try {
                String[] va = lastVisionAudit();
                diagVisionAt = va == null ? 0L : Long.parseLong(va[0]);
                diagVisionOk = va != null && "1".equals(va[1]);
                diagVisionProvider = va == null ? "" : va[2];
            } catch (Throwable ignored) { }
            diagFilesReadAt = System.currentTimeMillis();
            diagFilesAt = true;
            diagFilesRunning = false;
        }}, "nova-diag-files").start();
    }

    /* دليل إن جسر agentRun اتنداء فعلًا ونجح — وجود الدالة مش دليل. */
    private static volatile int agentBridgeCalls = 0;
    private static volatile long lastAgentBridgeAt = 0L;
    private static volatile boolean lastAgentBridgeOk = false;
    private static final long DIAG_PROBE_FRESH_MS = 60000L;

    /** عنوان محلي؟ في الوضع بدون إنترنت بنفحص المحلي بس، مش بنعمل طلب شبكة. */
    private static boolean isLoopbackUrl(String url) {
        try {
            java.net.URL u = new java.net.URL(url);
            String h = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.ROOT);
            return h.equals("localhost") || h.equals("::1") || h.startsWith("127.")
                    || h.startsWith("10.") || h.startsWith("192.168.")
                    || h.matches("172\\.(1[6-9]|2[0-9]|3[01])\\..*");
        } catch (Throwable t) { return false; }
    }

    /** آخر قراءة OCR مسجلة فعلًا من سجل أوامر نوفا (nova-audit.jsonl): {ts, chars} أو null.
     *  بنقرا حقل النتيجة بس («ocr: N chars») — نص الأمر نفسه ممكن يكون كلام المستخدم، وعمره ما بيتعرض. */
    private long[] lastOcrRead() {
        try {
            java.io.File f = new java.io.File(getFilesDir(), "nova-audit.jsonl");
            if (!f.isFile()) { return null; }
            java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r");
            long len = raf.length();
            long start = Math.max(0L, len - 65536L);
            byte[] buf = new byte[(int) (len - start)];
            try { raf.seek(start); raf.readFully(buf); } finally { raf.close(); }
            String[] lines = new String(buf, "UTF-8").split("\n");
            String last = null;
            for (String line : lines) { if (line.contains("\"ocr: ")) { last = line; } }
            if (last == null) { return null; }
            org.json.JSONObject o = new org.json.JSONObject(last);
            String res = o.optString("result", "");
            if (!res.startsWith("ocr: ")) { return null; }
            String digits = res.substring(5).replace("chars", "").trim();
            return new long[]{ o.optLong("ts", 0L), Long.parseLong(digits.isEmpty() ? "0" : digits) };
        } catch (Throwable t) { return null; }
    }

    /** آخر نتيجة حقيقية لطلب صورة للمزوّد: {ts, ok, provider} أو null.
     *  الملف بتكتبه خدمة الوصول، وفيه provider + status لكل طلب، ومفيش فيه أي بايتات صورة. */
    private String[] lastVisionAudit() {
        try {
            java.io.File f = new java.io.File(getFilesDir(), "screen-provider-audit.jsonl");
            if (!f.isFile()) { return null; }
            java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r");
            long len = raf.length();
            long start = Math.max(0L, len - 65536L);
            byte[] buf = new byte[(int) (len - start)];
            try { raf.seek(start); raf.readFully(buf); } finally { raf.close(); }
            String[] lines = new String(buf, "UTF-8").split("\n");
            String last = null;
            for (String line : lines) { if (line.trim().startsWith("{")) { last = line; } }
            if (last == null) { return null; }
            org.json.JSONObject o = new org.json.JSONObject(last);
            return new String[]{ String.valueOf(o.optLong("timestamp", 0L)),
                    "completed".equals(o.optString("status", "")) ? "1" : "0",
                    o.optString("provider", "") };
        } catch (Throwable t) { return null; }
    }

    /** طلب HTTP واحد على العنوان الفعلي، في خيط لوحده. النتيجة بتتقري من phoneDiagJson. */
    private void refreshDiagProbe(final String url) {
        if (url == null || url.length() == 0 || diagProbeRunning) { return; }
        diagProbeRunning = true;
        new Thread(new Runnable() { public void run() {
            boolean alive = false;
            int code = -1;
            String error = "";
            java.net.HttpURLConnection conn = null;
            try {
                java.net.URL u = new java.net.URL(url);
                conn = (java.net.HttpURLConnection) u.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(1500);
                conn.setReadTimeout(1500);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("Accept", "application/json");
                /* أي كود HTTP معناه إن السيرفر رد (٤٠١ و٤٠٤ كمان رد)؛ الاستثناء معناه إن مفيش رد. */
                code = conn.getResponseCode();
                alive = code > 0;
            } catch (Throwable t) {
                error = t.getClass().getSimpleName() + (t.getMessage() == null ? "" : (": " + t.getMessage()));
            } finally {
                if (conn != null) { try { conn.disconnect(); } catch (Throwable ignored) { } }
            }
            diagProbeError = error;
            diagProbeCode = code;
            diagProbeAlive = alive;
            diagProbeUrl = url;
            diagProbeAt = System.currentTimeMillis();
            diagProbeRunning = false;
        }}, "nova-diag-probe").start();
    }

    private void agentDone(String task, boolean ran, String text, boolean setup) {
        /* «خلصت» من الحلقة = نجاح مسجل للجسر. أي حاجة تانية (وقفت/مش متحقق/محتاج قرار) مش نجاح. */
        lastAgentBridgeOk = ran && text != null && text.startsWith("خلصت");
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("ok", ran);
            o.put("text", text == null ? "" : text);
            o.put("setup", setup);
            o.put("task", task == null ? "" : task);
            agentJs("window.__onAgentDone&&window.__onAgentDone(" + jsQuote(o.toString()) + ")");
        } catch (Throwable ignored) {}
    }
    private void agentJs(final String code) {
        runOnUiThread(new Runnable() { public void run() {
            try { if (w != null) { w.evaluateJavascript(code, null); } } catch (Throwable ignored) {}
        }});
    }
    private void ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
            && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            runOnUiThread(new Runnable() { public void run() {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, NOTIFICATION_PERMISSION_REQUEST);
            }});
        }
    }
    /** Cancels one alarm, its notification, and any saved reminder behind it. */
    private void cancelAlarm(int id) {
        try {
            Intent i = new Intent(MainActivity.this, NotificationReceiver.class);
            android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(MainActivity.this, id, i, android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
            if (am != null) { am.cancel(pi); }
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) { nm.cancel(id); }
            forgetReminder(MainActivity.this, id);
        } catch (Exception e) { android.util.Log.w("Nova", "cancelAlarm " + id + " failed: " + e); }
    }

    private boolean isLocalPage() {
        /* العنوان الحيّ الأول: currentUrl بيتكتب في onPageStarted بس، وdocument.open() في الشِل
           مابيشغّلهاش، فكان بيفضل عنوان قديم أو فاضي — وكل جسر بيرد 0/false بسببها. */
        String live = null;
        try { if (w != null) { live = w.getUrl(); } } catch (Throwable ignored) { }
        String u = (live != null && !live.isEmpty()) ? live : currentUrl;
        return u != null && u.startsWith("file:///android_asset/");
    }
    private boolean isTrustedCaller() {
        // الصفحة المحلية بس. أي محتوى جاي من النت مابيوصّلش للجسر، حتى لو المستخدم سمح بتنزيله.
        return isLocalPage();
    }
    /** فهرس المهارات: قارئ واحد للعملية، بيتقرا أول مرة بس (فهرس + نصوص ≤16 كيلوبايت). */
    private volatile com.builder.htmlapp.engine.skills.SkillCatalog skillCatalog;
    private com.builder.htmlapp.engine.skills.SkillCatalog skills() {
        com.builder.htmlapp.engine.skills.SkillCatalog c = skillCatalog;
        if (c != null) { return c; }
        synchronized (this) {
            if (skillCatalog == null) {
                skillCatalog = com.builder.htmlapp.engine.skills.SkillCatalog.Companion.forContext(MainActivity.this);
            }
            return skillCatalog;
        }
    }
    /** يسجّل الطلب الممنوع من غير ما يكبّر الذاكرة: عدد + آخر 20 نطاق بس. */
    private void noteBlockedRemote(String host) {
        blockedRemoteCount.incrementAndGet();
        if (host == null || host.length() == 0) { return; }
        synchronized (blockedHosts) {
            if (blockedHosts.size() >= BLOCKED_HOSTS_MAX) { return; }
            blockedHosts.add(host);
        }
    }
    // ===== صندوق الإرسال: الرسالة تتسجل قبل ما تتفتح، فلو التطبيق اتقفل في النص مفيش رسالة تضيع =====
    private boolean outboxRecovered;
    private void recoverOutboxOnce() {
        if (outboxRecovered) { return; }
        outboxRecovered = true;
        // SQLite recovery used to run directly from WebView.onPageFinished (the UI thread).
        // Move both recovery passes to a worker; flushOutbox posts only the dispatch step to UI.
        Thread worker = new Thread(new Runnable() { public void run() {
            try { outbox().recover(); } catch (Throwable t) { android.util.Log.w("Nova", "outbox recover: " + t); }
            flushOutbox();
            // A row left in-flight by a process death is reconsidered after the policy window.
            new android.os.Handler(getMainLooper()).postDelayed(new Runnable() { public void run() {
                Thread retry = new Thread(new Runnable() { public void run() {
                    try {
                        if (outbox().recover() > 0) { flushOutbox(); }
                    } catch (Throwable t) { android.util.Log.w("Nova", "outbox recover 2: " + t); }
                }}, "nova-outbox-recovery-retry");
                retry.setDaemon(true);
                retry.start();
            }}, com.builder.htmlapp.outbox.OutboxPolicy.INFLIGHT_UNKNOWN_AFTER_MS + 1500L);
        }}, "nova-outbox-recovery");
        worker.setDaemon(true);
        worker.start();
    }
    private com.builder.htmlapp.outbox.Outbox outbox() {
        return com.builder.htmlapp.outbox.Outbox.Companion.get(this);
    }
    /** يسجّل الرسالة في صندوق الإرسال وبعدين يحاول يبعتها على طول. */
    /** فتح تطبيق. البوابة بتناديها من مكان واحد بس (openApp في الجسر). */
    private boolean openAppNow(final String pkg) {
        /* جسر الصفحة بيعدي من نفس البوابة، مش بيبدأ من نفسه. */
        boolean ok = com.builder.htmlapp.engine.AppLaunchGate.INSTANCE.launch(this, pkg);
        if (!ok) {
            boolean allowed = com.builder.htmlapp.engine.AppLaunchGate.INSTANCE.may(this, pkg);
            showToast(allowed ? "App not installed" : "التطبيق ده مش مسموح. شوف الإعدادات ← التحكم في الموبايل");
        }
        return ok;
    }

    /** قراءة صفحة من النت للصفحة. البوابة بتناديها من مكان واحد بس (fetchUrl وreadPage في الجسر). */
    private boolean startFetch(final int id, final String url) {
        new Thread(new Runnable() { public void run() {

            boolean ok = false;
            String result;
            int status = 0;
            int bytes = 0;
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(15000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Mobile Safari/537.36");
                c.setInstanceFollowRedirects(true);
                c.connect();
                int code = c.getResponseCode();
                status = code;
                java.io.InputStream in = (code >= 200 && code < 400) ? c.getInputStream() : c.getErrorStream();
                StringBuilder sb = new StringBuilder();
                if (in != null) {
                    java.io.BufferedReader rd = new java.io.BufferedReader(new java.io.InputStreamReader(in, "UTF-8"));
                    char[] buf = new char[4096];
                    int n; int total = 0;
                    while ((n = rd.read(buf)) != -1 && total < 400000) { sb.append(buf, 0, n); total += n; }
                    rd.close();
                }
                ok = code >= 200 && code < 300;
                bytes = sb.length();
                if (!ok && sb.length() == 0) { sb.append("HTTP ").append(code); }
                result = sb.toString();
                c.disconnect();
            } catch (Exception e) {
                result = "Fetch failed: " + e.getClass().getSimpleName();
            }
            fetchCallback(id, ok, result, status, bytes);
        } }).start();
        return true;
    }

    /** اسم المضيف من رابط، للمورد اللي البوابة بتسجل عليه. */
    /* المضيفين المسموحين للصفحة: واجهات بيانات وموديلات. مش فيهم أي CDN بيسلّم كود.
       عضو في MainActivity نفسها لأن الـWebViewClient وجسر الجافاسكريبت الاتنين بيسألوا. */
    private boolean remoteAllowed(String h) {
        if (h == null || h.isEmpty()) { return false; }
        for (String ok : REMOTE_OK) {
            if (h.equals(ok) || h.endsWith("." + ok)) { return true; }
        }
        return false;
    }

    private static String hostOf(String url) {
        if (url == null) { return ""; }
        String s = url.trim();
        int i = s.indexOf("://");
        if (i >= 0) { s = s.substring(i + 3); }
        int j = s.indexOf('/');
        if (j >= 0) { s = s.substring(0, j); }
        return s;
    }

    /** تنزيل موديل التفريغ. البوابة بتناديها من مكان واحد بس (asrDownload في الجسر). */
    private boolean startAsrDownload() {
        final com.builder.htmlapp.engine.asr.AsrBridge abr = com.builder.htmlapp.engine.asr.AsrBridge.INSTANCE;
        new Thread(new Runnable() { public void run() {
            abr.download(new com.builder.htmlapp.engine.asr.AsrBridge.Cb() {
                public void progress(int percent, long have, long total) {
                    if (w == null) { return; }
                    final String js = "window.__onAsrProgress && window.__onAsrProgress(" + percent + "," + have + "," + total + ")";
                    w.post(new Runnable() { public void run() { w.evaluateJavascript(js, null); }});
                }
                public void done(boolean ok, String note) {
                    if (w == null) { return; }
                    final String js = "window.__onAsrDone && window.__onAsrDone(" + ok + "," + jsQuote(note == null ? "" : note) + ")";
                    w.post(new Runnable() { public void run() { w.evaluateJavascript(js, null); }});
                }
            });
        }}, "asr-dl").start();
        return true;
    }

    /** تنزيل موديل الأفاتار. البوابة بتناديها من مكان واحد بس (avDownload في الجسر). */
    private boolean startAvatarDownload() {
        final com.builder.htmlapp.engine.avatar.AvatarBridge avb = com.builder.htmlapp.engine.avatar.AvatarBridge.INSTANCE;
        new Thread(new Runnable() { public void run() {
            avb.download(MainActivity.this, new com.builder.htmlapp.engine.avatar.AvatarBridge.Cb() {
                public void progress(int percent, long have, long total) {
                    if (w == null) { return; }
                    final String js = "window.__onAvProgress && window.__onAvProgress(" + percent + "," + have + "," + total + ")";
                    w.post(new Runnable() { public void run() { w.evaluateJavascript(js, null); }});
                }
                public void done(boolean ok, String note) {
                    if (w == null) { return; }
                    final String js = "window.__onAvDone && window.__onAvDone(" + ok + "," + jsQuote(note == null ? "" : note) + ")";
                    w.post(new Runnable() { public void run() { w.evaluateJavascript(js, null); }});
                }
            });
        }}, "av-dl").start();
        return true;
    }

    /**
     * الإرسال كله بيعدي من هنا: البوابة بترجع مسودة، ومفيش مسار بيبعت لوحده.
     * القاعدة «ما تبعتش بدالي»: صاحب الجهاز هو اللي بيدوس إرسال في شاشة الرسائل.
     */
    private void gateSend(final String action, final String target, final String text, final String subject) {
        gatePush(com.builder.htmlapp.engine.NovaGate.invoke(action,
            com.builder.htmlapp.engine.NovaGate.args("target", target == null ? "" : target,
                "text", text == null ? "" : text, "subject", subject == null ? "" : subject),
            new com.builder.htmlapp.engine.Commit() { public boolean run() { return false; } },
            new com.builder.htmlapp.engine.DraftSink() {
                public void hand(com.builder.htmlapp.engine.SendDraft d) { openSendComposer(d); }
            }));
    }

    /**
     * الجواب اللي جاي من نوتيفيكيشن الموافقة. بيعدي على نفس البوابة بنفس الـtoken، فالسؤال اللي
     * انتهى وقته أو اللي اتغيّر بيترفض هنا كمان، وبيتقفل في الصفحة لو كانت لسه عارضاه.
     */
    private void applyGateAnswer(Intent in) {
        if (in == null) { return; }
        final String gid = in.getStringExtra(GateNotifier.EXTRA_ID);
        if (gid == null || gid.isEmpty()) { return; }
        final String gtok = in.getStringExtra(GateNotifier.EXTRA_TOKEN);
        final String how = in.getStringExtra(GateNotifier.EXTRA_HOW);
        in.removeExtra(GateNotifier.EXTRA_ID);
        final WebView page = w;
        Runnable work = new Runnable() { public void run() {
            com.builder.htmlapp.engine.GateAnswer a = "reject".equals(how)
                ? com.builder.htmlapp.engine.GateAnswer.REJECT
                : com.builder.htmlapp.engine.GateAnswer.ONCE;
            boolean granted = false;
            try {
                granted = com.builder.htmlapp.engine.NovaGate.answer(gid, gtok == null ? "" : gtok, a)
                    instanceof com.builder.htmlapp.engine.NovaOutcome.Granted;
            } catch (Throwable ignored) { }
            try { GateNotifier.cancel(MainActivity.this); } catch (Throwable ignored) { }
            if (page != null) {
                /* أداة بترجع نص: الموافقة منحت سماح مرة واحدة، والصفحة هي اللي بتعيد النداء. */
                final String js = "window.__novaGateClose && window.__novaGateClose(" + jsQuoteBig(gid) + ","
                    + (granted ? "true" : "false") + ")";
                page.post(new Runnable() { public void run() { page.evaluateJavascript(js, null); } });
            }
        }};
        if (page != null) { page.post(work); } else { work.run(); }
    }

    /**
     * لو البوابة رجعت «محتاج موافقة»، السؤال بيتبعت للصفحة وهي اللي بتعرضه.
     * مفيش تنفيذ هنا: الفعل نفسه بيستنى الجواب (أو إعادة النداء لو الأداة بترجع نص).
     */
    /** رد الاتصال للصفحة: الشكل واحد دايمًا (ok, mode, number, name). */
    private String telJson(boolean ok, String mode, String number, String name) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("ok", ok);
            o.put("mode", mode);
            o.put("number", number);
            o.put("name", name);
            return o.toString();
        } catch (Throwable t) { return "{\"ok\":false,\"why\":\"رد غير مفهوم\"}"; }
    }

    /** البوابة سألت: الصفحة بتعرض السؤال، والأداة بتقول إن الحاجة محصلتش. */
    private String approvalJson(String question) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("ok", false);
            o.put("code", "needs_approval");
            o.put("why", question == null ? "محتاج موافقة" : question);
            return o.toString();
        } catch (Throwable t) { return "{\"ok\":false,\"code\":\"needs_approval\",\"why\":\"محتاج موافقة\"}"; }
    }

    /**
     * بتفتح شاشة الاتصال أو المكالمة. بترجع false لو مفيش تطبيق بيستقبل الـintent، عشان الأداة
     * تقول الحقيقة بدل ما تقول «اتصلت» والجهاز ما عملش حاجة.
     */
    private boolean startTel(final String action, final String digits) {
        final Intent i = new Intent(action, Uri.parse("tel:" + digits));
        if (Intent.ACTION_CALL.equals(action)) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); }
        if (i.resolveActivity(getPackageManager()) == null) { return false; }
        runOnUiThread(new Runnable() { public void run() {
            try { startActivity(i); } catch (Throwable t) { showToast("مقدرتش أفتح شاشة الاتصال"); }
        }});
        return true;
    }

    private boolean contactsGranted(int[] grantResults) {
        return grantResults.length > 0
            && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private String phoneTypeLabel(int type) {
        switch (type) {
            case android.provider.ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE: return "موبايل";
            case android.provider.ContactsContract.CommonDataKinds.Phone.TYPE_HOME: return "بيت";
            case android.provider.ContactsContract.CommonDataKinds.Phone.TYPE_WORK: return "شغل";
            default: return "";
        }
    }

    /** بيبدأ التقاط صورة واحدة. الرد بيروح للصفحة من onActivityResult، مش من هنا. */
    private String startCaptureNow() {
        Intent probe = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
        if (probe.resolveActivity(getPackageManager()) == null) {
            return "{\"ok\":false,\"code\":\"no_camera_app\",\"why\":\"مفيش تطبيق كاميرا على الموبايل\"}";
        }
        final java.io.File dir = new java.io.File(getCacheDir(), "diag");
        if (!dir.exists() && !dir.mkdirs()) {
            return "{\"ok\":false,\"why\":\"مقدرتش أجهز مكان للصورة\"}";
        }
        final java.io.File f = new java.io.File(dir, "photo-" + System.currentTimeMillis() + ".jpg");
        final String[] bad = new String[] { "" };
        com.builder.htmlapp.engine.NovaOutcome r = com.builder.htmlapp.engine.NovaGate.invoke("capture_photo",
            com.builder.htmlapp.engine.NovaGate.args("target", "camera"),
            new com.builder.htmlapp.engine.Commit() {
                public boolean run() {
                    try {
                        final Uri uri = androidx.core.content.FileProvider.getUriForFile(
                            MainActivity.this, getPackageName() + ".diag", f);
                        final Intent i = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
                        i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri);
                        i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        capturePath = f.getAbsolutePath();
                        runOnUiThread(new Runnable() { public void run() {
                            try { startActivityForResult(i, CAPTURE_REQUEST); }
                            catch (Throwable t) { nvPhotoFail("الكاميرا ما فتحتش: " + t.getClass().getSimpleName(), "camera_failed"); }
                        }});
                        return true;
                    } catch (Throwable t) {
                        bad[0] = t.getClass().getSimpleName();
                        return false;
                    }
                }
            });
        if (r instanceof com.builder.htmlapp.engine.NovaOutcome.Ran
            && ((com.builder.htmlapp.engine.NovaOutcome.Ran) r).getOk()) {
            return "{\"ok\":true,\"pending\":true}";
        }
        if (r instanceof com.builder.htmlapp.engine.NovaOutcome.NeedsApproval) {
            gatePush(r);
            return approvalJson(((com.builder.htmlapp.engine.NovaOutcome.NeedsApproval) r).getQuestion().text());
        }
        return "{\"ok\":false,\"why\":\"الكاميرا ما فتحتش" + (bad[0].isEmpty() ? "" : ": " + bad[0]) + "\"}";
    }

    /** نتيجة الكاميرا كـJSON للصفحة: الصورة نفسها (مصغّرة) أو سبب حقيقي لغيابها. */
    private String captureResult(boolean ok) {
        org.json.JSONObject o = new org.json.JSONObject();
        try {
            if (!ok) {
                o.put("ok", false);
                o.put("why", "مفيش صورة: الكاميرا اتقفلت من غير ما تصور");
                return o.toString();
            }
            java.io.File f = new java.io.File(capturePath == null ? "" : capturePath);
            if (!f.isFile() || f.length() == 0) {
                o.put("ok", false);
                o.put("why", "الكاميرا رجعت من غير ملف صورة");
                return o.toString();
            }
            byte[] jpeg = readPhotoJpeg(f);
            if (jpeg == null || jpeg.length == 0) {
                o.put("ok", false);
                o.put("why", "قراءة الصورة فشلت");
                return o.toString();
            }
            o.put("ok", true);
            o.put("name", f.getName());
            o.put("bytes", jpeg.length);
            o.put("b64", android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP));
            return o.toString();
        } catch (Throwable t) {
            return "{\"ok\":false,\"why\":\"قراءة الصورة فشلت: " + t.getClass().getSimpleName() + "\"}";
        }
    }

    /**
     * الصورة بتتصغّر قبل ما تدخل المحادثة: كاميرا 12 ميجا بتطلع 3 ميجا، وده مش بيتعرض في WebView
     * ولا بيتخزن. 1280 بكسل و78% جودة كفاية لسؤال «إيه ده؟».
     */
    private byte[] readPhotoJpeg(java.io.File f) {
        try {
            android.graphics.BitmapFactory.Options probe = new android.graphics.BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), probe);
            int max = Math.max(probe.outWidth, probe.outHeight);
            int sample = 1;
            while (max / sample > 1600) { sample *= 2; }
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = sample;
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
            if (bmp == null) { return null; }
            int w = bmp.getWidth(), h = bmp.getHeight();
            int side = Math.max(w, h);
            if (side > 1280) {
                float s = 1280f / side;
                bmp = android.graphics.Bitmap.createScaledBitmap(bmp,
                    Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true);
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 78, out);
            bmp.recycle();
            return out.toByteArray();
        } catch (Throwable t) { return null; }
    }

    /** الكاميرا رجعت بحاجة غير صورة: الصفحة لازم تعرف، مش تستنى دقيقتين. */
    private void nvPhotoFail(final String why, final String code) {
        final WebView wv = w;
        if (wv == null) { return; }
        final String payload;
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("ok", false);
            o.put("why", why);
            o.put("code", code == null ? "" : code);
            payload = o.toString();
        } catch (Throwable t) { return; }
        wv.post(new Runnable() { public void run() {
            try {
                wv.evaluateJavascript("window.__onPhoto && window.__onPhoto("
                    + org.json.JSONObject.quote(payload) + ")", null);
            } catch (Throwable ignored) { }
        }});
    }

    private void gatePush(com.builder.htmlapp.engine.NovaOutcome out) {
        if (!(out instanceof com.builder.htmlapp.engine.NovaOutcome.NeedsApproval)) { return; }
        final com.builder.htmlapp.engine.NovaOutcome.NeedsApproval ask =
            (com.builder.htmlapp.engine.NovaOutcome.NeedsApproval) out;
        com.builder.htmlapp.engine.GateQuestion q = ask.getQuestion();
        org.json.JSONObject o = new org.json.JSONObject();
        try {
            o.put("id", ask.getId());
            o.put("action", q.getAction());
            o.put("category", q.getCategory().name());
            o.put("resource", q.getResource());
            o.put("effect", q.getEffect().name());
            o.put("question", q.text());
            o.put("token", ask.getToken());
            o.put("expiresAt", ask.getExpiresAt());
            org.json.JSONObject args = new org.json.JSONObject();
            for (java.util.Map.Entry<String, String> e : q.getArgs().entrySet()) {
                args.put(e.getKey(), e.getValue());
            }
            o.put("args", args);
        } catch (Exception e) { return; }
        /* السؤال بيظهر بره الصفحة كمان: الجواب من بره الصفحة هو اللي ميقدرش كود شغال في الصفحة
           يزوّره، والـtoken بيرجع معاه فبيتقفل بنفس الفعل ونفس الوقت. */
        try { GateNotifier.show(this, ask.getId(), ask.getToken(), q.text()); } catch (Throwable ignored) { }
        final String js = "window.__novaGateAsk && window.__novaGateAsk(" + jsQuoteBig(o.toString()) + ")";
        if (w != null) {
            w.post(new Runnable() { public void run() { w.evaluateJavascript(js, null); } });
        }
    }

    /** يفتح شاشة الإرسال على المسودة. مفيش إرسال هنا: الزر بتاع صاحب الجهاز. */
    private void openSendComposer(com.builder.htmlapp.engine.SendDraft d) {
        if (d == null) { return; }
        if ("share".equals(d.getAction())) {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, d.getBody());
            startActivity(Intent.createChooser(i, null));
            return;
        }
        if ("send_sms".equals(d.getAction())) { queueSend("sms", d.getTarget(), d.getBody()); return; }
        if ("send_whatsapp".equals(d.getAction())) { queueSend("wa", d.getTarget(), d.getBody()); return; }
        if ("send_email".equals(d.getAction())) {
            String payload;
            try {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("subject", d.getSubject());
                o.put("body", d.getBody());
                payload = o.toString();
            } catch (Exception e) { payload = "{\"subject\":\"\",\"body\":\"\"}"; }
            queueSend("email", d.getTarget(), payload);
        }
    }

    /**
     * كتابة الملف نفسه (تنزيل من الصفحة). مفيش حد بيناديها غير البوابة، من [saveBlob] في الجسر.
     */
    /** Writes the backup into Downloads and answers with its name. Every failure names itself. */
    private String writeBackup(final String b64) {
        try {
            if (b64 == null || b64.isEmpty()) { return "{\"ok\":false,\"why\":\"مفيش بيانات جاية من الصفحة\"}"; }
            byte[] data = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.US);
            String name = "nova-backup-" + f.format(new java.util.Date()) + ".json";
            Uri uri = null;
            java.io.File legacy = null;
            if (Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues v = new android.content.ContentValues();
                v.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/json");
                v.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) { return "{\"ok\":false,\"why\":\"مقدرتش أفتح مكان الحفظ في التنزيلات\"}"; }
                java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                if (os == null) { return "{\"ok\":false,\"why\":\"مقدرتش أكتب الملف\"}"; }
                os.write(data);
                os.close();
            } else {
                legacy = new java.io.File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), name);
                java.io.FileOutputStream os = new java.io.FileOutputStream(legacy);
                os.write(data);
                os.close();
            }
            /* Read it back. The write returning without an exception is not the file being there:
               a full disk or a provider that truncates leaves a short file, and the page would then
               say "the backup is done" over a backup that cannot be restored. */
            long got = -1L;
            try {
                if (uri != null) {
                    java.io.InputStream is = getContentResolver().openInputStream(uri);
                    if (is != null) {
                        got = 0L;
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = is.read(buf)) != -1) { got += n; }
                        is.close();
                    }
                } else if (legacy != null) {
                    got = legacy.length();
                }
            } catch (Throwable t) {
                return "{\"ok\":false,\"why\":\"الملف اتحفظ بس مقدرتش أقراه تاني للتأكد\"}";
            }
            if (got != data.length) {
                return "{\"ok\":false,\"why\":\"الملف اتحفظ ناقص: " + got + " من " + data.length + " بايت\"}";
            }
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("ok", true);
            o.put("name", name);
            o.put("bytes", got);
            o.put("verified", true);
            return o.toString();
        } catch (Throwable t) {
            return "{\"ok\":false,\"why\":\"الحفظ فشل: " + t.getClass().getSimpleName() + "\"}";
        }
    }

    /**
     * True when this app may read a path outside its own storage on its own.
     *
     * <p>٢٨ ديسمبر: كان بيرجع {@code true} لكل أندرويد ١٠ وأقل من غير ما يسأل عن
     * READ_EXTERNAL_STORAGE، فالفحص كان بيكدب والقراءة تفشل بعديه وتقول «مفيش ملف». على
     * أندرويد ١١ وفوق الحاكم هو «الوصول لكل الملفات»؛ وتحته الحاكم هو إذن التخزين وقت التشغيل.
     */
    private boolean canReadAllFiles() {
        try {
            if (Build.VERSION.SDK_INT >= 30) { return Environment.isExternalStorageManager(); }
            return checkSelfPermission("android.permission.READ_EXTERNAL_STORAGE")
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) { return false; }
    }

    /** The app's own folders are always readable; a path outside them needs the storage permission. */
    private boolean isInsideAppStorage(final String p) {
        try {
            java.io.File[] own = new java.io.File[] { getFilesDir(), getCacheDir(), getExternalFilesDir(null) };
            for (int i = 0; i < own.length; i++) {
                if (own[i] == null) { continue; }
                String base = own[i].getAbsolutePath();
                if (p.equals(base) || p.startsWith(base + "/")) { return true; }
            }
        } catch (Throwable ignored) { }
        return false;
    }

    /** Where a bare file name is looked for first: the folder a person and a model both mean. */
    private String downloadsDirPath() {
        try { return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).getAbsolutePath(); }
        catch (Throwable t) { return ""; }
    }

    private String appFilesPath() {
        try { return getFilesDir() == null ? "" : getFilesDir().getAbsolutePath(); }
        catch (Throwable t) { return ""; }
    }

    /** The honest answer when the permission is what stands in the way, and the ask when it can be asked. */
    private String readFileNoPermission() {
        try {
            if (Build.VERSION.SDK_INT <= 29
                && checkSelfPermission("android.permission.READ_EXTERNAL_STORAGE")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[] { "android.permission.READ_EXTERNAL_STORAGE" }, READ_STORAGE_REQUEST);
                return "{\"ok\":false,\"code\":\"not_readable\",\"can\":false,"
                    + "\"why\":\"محتاج إذن قراءة الملفات\","
                    + "\"hint\":\"طلبت منك السماح دلوقتي — وافق على النافذة اللي ظهرت وبعدها اطلب الملف تاني\"}";
            }
        } catch (Throwable ignored) { }
        return "{\"ok\":false,\"code\":\"not_readable\",\"can\":false,"
            + "\"why\":\"التطبيق مش عنده وصول لكل الملفات\","
            + "\"hint\":\"افتح إعدادات التطبيق > الصلاحيات > الملفات والوسائط واسمح «الوصول لكل الملفات»، أو نادِ read_file من غير مسار وأنا أفتح لك منتقي الملفات\"}";
    }

    /** One failure shape for every reason, so the page can tell them apart by code, not by wording. */
    private String readFileFail(final String code, final String why, final String hint, final String path) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("ok", false);
            o.put("code", code == null || code.isEmpty() ? "tool_error" : code);
            o.put("why", why == null ? "" : why);
            if (hint != null && !hint.isEmpty()) { o.put("hint", hint); }
            if (path != null && !path.isEmpty()) { o.put("path", path); }
            return o.toString();
        } catch (Throwable t) {
            return "{\"ok\":false,\"code\":\"tool_error\",\"why\":\"القراءة فشلت\"}";
        }
    }

    private String displayName(final String p) {
        try {
            int i = p == null ? -1 : p.lastIndexOf('/');
            String n = i >= 0 ? p.substring(i + 1) : (p == null ? "" : p);
            return n.isEmpty() ? "ملف" : n;
        } catch (Throwable t) { return "ملف"; }
    }

    private boolean isPermissionProblem(final Throwable t) {
        if (t == null) { return false; }
        String m = String.valueOf(t.getMessage());
        String cls = t.getClass().getSimpleName();
        return m.contains("EACCES") || m.contains("EPERM") || cls.contains("SecurityException")
            || m.toLowerCase(java.util.Locale.US).contains("permission denied");
    }

    /** Reads up to 400 KB. A longer file is cut, and the caller says so instead of pretending. */
    private byte[] readCapped(final java.io.InputStream in, final boolean[] cut) throws Exception {
        byte[] buf = new byte[65536];
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        int n, total = 0, capBytes = 400000;
        while ((n = in.read(buf)) > 0) {
            if (total + n > capBytes) {
                bos.write(buf, 0, Math.max(0, capBytes - total));
                cut[0] = true;
                break;
            }
            bos.write(buf, 0, n);
            total += n;
        }
        return bos.toByteArray();
    }

    /**
     * A file that lives inside the APK (persona.json, the page itself) has no path on the storage:
     * «persona.json» is in assets, and looking for it with java.io.File can only fail.
     */
    /** السجل بيتقرا مرة واحدة ويتخزن: ملف ثابت جوّه الـAPK، مش بيتغيّر والتطبيق شغال. */
    private volatile com.builder.htmlapp.registry.NovaRegistry.Loaded registryCache = null;

    private com.builder.htmlapp.registry.NovaRegistry.Loaded registryLoaded() {
        com.builder.htmlapp.registry.NovaRegistry.Loaded c = registryCache;
        if (c != null) { return c; }
        synchronized (this) {
            if (registryCache == null) {
                String txt = null;
                try {
                    txt = readAssetText(com.builder.htmlapp.registry.NovaRegistry.ASSET);
                } catch (Throwable ignored) {
                }
                registryCache = com.builder.htmlapp.registry.NovaRegistry.INSTANCE.parse(txt);
            }
            return registryCache;
        }
    }

    private String readAssetText(final String raw) {
        String n = raw == null ? "" : raw.trim();
        if (n.isEmpty() || n.length() > 200) { return null; }
        while (n.startsWith("/")) { n = n.substring(1); }
        if (n.contains("..")) { return null; }
        String[] tries = new String[] { n, "assets/" + n, "www/" + n };
        for (int i = 0; i < tries.length; i++) {
            java.io.InputStream is = null;
            try {
                is = getAssets().open(tries[i]);
                byte[] data = readCapped(is, new boolean[1]);
                for (int k = 0; k < Math.min(data.length, 4096); k++) {
                    if (data[k] == 0) { return null; }
                }
                return new String(data, "UTF-8");
            } catch (Throwable ignored) {
            } finally {
                try { if (is != null) { is.close(); } } catch (Throwable ignored) { }
            }
        }
        return null;
    }

    /** A folder is an answer, not a failure: say it is a folder and name what is in it. */
    private String readFileDirJson(final java.io.File dir) {
        try {
            java.util.List<String> names = com.builder.htmlapp.NovaFilePaths.listNames(dir, 50);
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("ok", true);
            o.put("code", "is_directory");
            o.put("path", dir.getAbsolutePath());
            o.put("name", displayName(dir.getAbsolutePath()));
            o.put("why", "ده مجلد مش ملف");
            org.json.JSONArray arr = new org.json.JSONArray();
            for (int i = 0; i < names.size(); i++) { arr.put(names.get(i)); }
            o.put("entries", arr);
            o.put("count", names.size());
            o.put("text", "ده مجلد مش ملف: " + dir.getAbsolutePath()
                + (names.isEmpty() ? "\nمفيش حاجة جواه." : "\nاللي جواه: " + com.builder.htmlapp.NovaFilePaths.join(names, " · ")));
            return o.toString();
        } catch (Throwable t) {
            return readFileFail("tool_error", "المجلد موجود بس مقدرتش أقرا محتوياته", "", dir == null ? "" : dir.getAbsolutePath());
        }
    }

    /**
     * Reads text from a path or a picked URI. The path is resolved first (bare name → Downloads,
     * then the app's own folder; /sdcard → the real storage; content:// → the resolver), a folder
     * answers with its contents, and every failure names its own reason.
     */
    private String readFileNow(final String path, final Uri uri, final String name) {
        java.io.InputStream in = null;
        final String raw = path == null ? "" : path.trim();
        try {
            String source = "storage";
            String shown = raw;
            boolean[] cut = new boolean[] { false };
            byte[] data;
            if (uri != null) {
                source = "picked";
                in = getContentResolver().openInputStream(uri);
                if (in == null) {
                    return readFileFail("not_readable", "مقدرتش أفتح الملف المختار", "جرّب تختار الملف تاني من منتقي الملفات", raw);
                }
                data = readCapped(in, cut);
            } else if (com.builder.htmlapp.NovaFilePaths.isContentUri(raw)) {
                source = "uri";
                try {
                    in = getContentResolver().openInputStream(Uri.parse(raw));
                } catch (Throwable t) {
                    return readFileFail("not_readable", "مش قادر أفتح المسار ده: " + raw,
                        "ده مسار جوه تطبيق تاني؛ اختار الملف من منتقي الملفات بدل ما تكتب مساره", raw);
                }
                if (in == null) {
                    return readFileFail("not_readable", "مش قادر أفتح المسار ده: " + raw,
                        "اختار الملف من منتقي الملفات", raw);
                }
                data = readCapped(in, cut);
            } else {
                String[] cands = com.builder.htmlapp.NovaFilePaths.candidates(raw, downloadsDirPath(), appFilesPath());
                java.io.File f = com.builder.htmlapp.NovaFilePaths.firstExisting(cands);
                if (f == null) {
                    String asset = readAssetText(raw);
                    if (asset == null) {
                        return readFileFail("not_found", "مفيش ملف على المسار ده",
                            "جرّبت: " + com.builder.htmlapp.NovaFilePaths.join(cands, " · "), raw);
                    }
                    source = "assets";
                    data = asset.getBytes("UTF-8");
                } else if (f.isDirectory()) {
                    return readFileDirJson(f);
                } else {
                    shown = f.getAbsolutePath();
                    try {
                        in = new java.io.FileInputStream(f);
                    } catch (Throwable t) {
                        if (isPermissionProblem(t)) {
                            return readFileFail("not_readable", "مش مسموح لي أقرا الملف ده",
                                "سماح «الوصول لكل الملفات» للتطبيق، أو اختار الملف من منتقي الملفات", shown);
                        }
                        return readFileFail("tool_error", "القراءة فشلت: " + t.getClass().getSimpleName(), "", shown);
                    }
                    data = readCapped(in, cut);
                }
            }
            for (int i = 0; i < Math.min(data.length, 4096); i++) {
                if (data[i] == 0) {
                    return readFileFail("binary", "الملف ده مش نص (فيه بيانات ثنائية)",
                        "read_file بيقرا نص بس؛ الصور والملفات المضغوطة ليها أدوات تانية", shown);
                }
            }
            String text = new String(data, "UTF-8");
            if (text.length() > READ_FILE_CHARS) { text = text.substring(0, READ_FILE_CHARS); cut[0] = true; }
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("ok", true);
            o.put("code", "ok");
            o.put("name", name != null && !name.isEmpty() ? name : displayName(shown));
            o.put("path", shown);
            o.put("source", source);
            o.put("chars", text.length());
            o.put("cut", cut[0]);
            o.put("text", text);
            return o.toString();
        } catch (Throwable t) {
            if (isPermissionProblem(t)) {
                return readFileFail("not_readable", "مش مسموح لي أقرا الملف ده",
                    "سماح «الوصول لكل الملفات» للتطبيق، أو اختار الملف من منتقي الملفات", raw);
            }
            return readFileFail("tool_error", "القراءة فشلت: " + t.getClass().getSimpleName(), "", raw);
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
        }
    }

    /**
     * Read a whole backup file, up to 8 MB, with no character cut. The preview reader stops at
     * 12k chars, which would hand the page half a JSON document; a truncated restore has to fail
     * loudly instead of restoring half of anything.
     */
    /** ملف اختاره المستخدم: القراءة (٨ ميجا) كانت على خيط الواجهة، فالشاشة كانت بتتجمّد.
     *  بتتقرا في الخلفية وبتتبعت للصفحة بنفس النداء اللي كان بيتنادى قبل كده بالحرف. */
    private void deliverPickedFile(final Uri uri, final boolean restore) {
        final WebView wv = w;
        new Thread(new Runnable() { public void run() {
            String payload;
            if (uri == null) {
                payload = "{\"ok\":false,\"why\":\"مفيش ملف اتختار\"}";
            } else {
                String nm = null;
                try { nm = uri.getLastPathSegment(); } catch (Throwable ignored) { }
                payload = restore ? readRestoreNow(uri, nm) : readFileNow("", uri, nm);
            }
            final String fp = payload;
            if (wv == null) { return; }
            wv.post(new Runnable() {
                public void run() {
                    try {
                        wv.evaluateJavascript("window.__onPickedFile && window.__onPickedFile("
                            + org.json.JSONObject.quote(fp) + ")", null);
                    } catch (Throwable ignored) { }
                }
            });
        }}, "nova-picked-file").start();
    }

    private String readRestoreNow(final Uri uri, final String name) {
        java.io.InputStream in = null;
        try {
            in = getContentResolver().openInputStream(uri);
            if (in == null) { return "{\"ok\":false,\"why\":\"مقدرتش أفتح الملف\"}"; }
            byte[] buf = new byte[65536];
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            int n, total = 0, capBytes = 8000000;
            boolean cut = false;
            while ((n = in.read(buf)) > 0) {
                if (total + n > capBytes) { cut = true; break; }
                bos.write(buf, 0, n);
                total += n;
            }
            if (cut) {
                return "{\"ok\":false,\"why\":\"الملف أكبر من 8 ميجا، ومش هسترجع نص نسخة\"}";
            }
            byte[] data = bos.toByteArray();
            for (int i = 0; i < Math.min(data.length, 4096); i++) {
                if (data[i] == 0) { return "{\"ok\":false,\"why\":\"الملف ده مش نص (فيه بيانات ثنائية)\"}"; }
            }
            String text = new String(data, "UTF-8");
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("ok", true);
            o.put("name", name != null && !name.isEmpty() ? name : "backup.json");
            o.put("chars", text.length());
            o.put("cut", false);
            o.put("text", text);
            return o.toString();
        } catch (Throwable t) {
            return "{\"ok\":false,\"why\":\"القراءة فشلت: " + t.getClass().getSimpleName() + "\"}";
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
        }
    }

    /** Encodes one note and keeps it. Returns JSON; a failure always says which step failed. */
    private String writeVoiceNote(final String pcmB64, final int sampleRate, final int samples) {
        java.io.File f = null;
        try {
            if (pcmB64 == null || pcmB64.isEmpty()) {
                return "{\"ok\":false,\"why\":\"مفيش صوت جاي من الصفحة\"}";
            }
            if (sampleRate != com.builder.htmlapp.share.AudioSession.SAMPLE_RATE) {
                return "{\"ok\":false,\"why\":\"معدل العينات لازم 48000، وصل " + sampleRate + "\"}";
            }
            byte[] raw = android.util.Base64.decode(pcmB64, android.util.Base64.DEFAULT);
            if (raw.length < 4800) {
                return "{\"ok\":false,\"why\":\"الصوت قصير أوي (" + (raw.length / 2) + " عينة)\"}";
            }
            short[] pcm = new short[raw.length / 2];
            for (int i = 0; i < pcm.length; i++) {
                pcm[i] = (short) ((raw[i * 2] & 0xFF) | (raw[i * 2 + 1] << 8));
            }
            if (samples > 0 && samples != pcm.length) {
                return "{\"ok\":false,\"why\":\"عدد العينات مش متطابق: الصفحة قالت " + samples + " والبايتات فيها " + pcm.length + "\"}";
            }
            java.io.File dir = new java.io.File(getFilesDir(), "voice");
            if (!dir.isDirectory() && !dir.mkdirs()) {
                return "{\"ok\":false,\"why\":\"مقدرتش أعمل مجلد النوتات في التطبيق\"}";
            }
            f = new java.io.File(dir, "note-" + System.currentTimeMillis() + ".ogg");
            long t0 = System.currentTimeMillis();
            boolean ok = com.builder.htmlapp.share.AudioSession.Companion.encodePcmToOgg(pcm, f);
            long ms = System.currentTimeMillis() - t0;
            if (!ok || !f.isFile() || f.length() < 200) {
                return "{\"ok\":false,\"why\":\"الترميز فشل — يمكن الجهاز ده مفيهوش مُرمِّز Opus\"}";
            }
            byte[] ogg = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            try {
                int off = 0;
                while (off < ogg.length) {
                    int n = in.read(ogg, off, ogg.length - off);
                    if (n <= 0) break;
                    off += n;
                }
            } finally {
                in.close();
            }
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("ok", true);
            o.put("path", f.getAbsolutePath());
            o.put("bytes", f.length());
            o.put("ms", ms);
            o.put("dur", Math.round((pcm.length / (double) com.builder.htmlapp.share.AudioSession.SAMPLE_RATE) * 10.0) / 10.0);
            o.put("b64", android.util.Base64.encodeToString(ogg, android.util.Base64.NO_WRAP));
            return o.toString();
        } catch (Throwable t) {
            return "{\"ok\":false,\"why\":\"استثناء أثناء الترميز: " + t.getClass().getSimpleName() + "\"}";
        }
    }

    private String saveBlobNow(final String base64, final String mimeType, final String fileName) {
        try {
            byte[] data = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
            String ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType);
            final String name = safeFileName(fileName, ext);
            String shown;
            if (Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues v = new android.content.ContentValues();
                v.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(android.provider.MediaStore.Downloads.MIME_TYPE, mimeType);
                v.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                java.io.OutputStream os = getContentResolver().openOutputStream(uri);
                os.write(data);
                os.close();
                shown = downloadsDirPath() + "/" + name;
            } else {
                java.io.File f = new java.io.File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), name);
                java.io.FileOutputStream os = new java.io.FileOutputStream(f);
                os.write(data);
                os.close();
                shown = f.getAbsolutePath();
            }
            w.post(new Runnable() { public void run() {
                Toast.makeText(MainActivity.this, "Saved to Downloads: " + name, Toast.LENGTH_LONG).show();
            }});
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("ok", true);
            o.put("name", name);
            o.put("path", shown);
            o.put("bytes", data.length);
            return o.toString();
        } catch (Exception e) {
            w.post(new Runnable() { public void run() {
                Toast.makeText(MainActivity.this, "Save failed", Toast.LENGTH_LONG).show();
            }});
            return "{\"ok\":false,\"why\":\"الحفظ فشل: " + e.getClass().getSimpleName() + "\"}";
        }
    }

    /** A name he gave, minus anything that would escape Downloads or break the write. */
    private String safeFileName(final String wanted, final String ext) {
        String n = wanted == null ? "" : wanted.trim();
        if (n.isEmpty()) { return "download-" + System.currentTimeMillis() + (ext != null ? "." + ext : ""); }
        n = n.replace('/', '_').replace('\\', '_').replace("..", "_");
        n = n.replaceAll("[\\p{Cntrl}]", "_");
        if (n.length() > 100) { n = n.substring(0, 100); }
        if (n.indexOf('.') < 0 && ext != null) { n = n + "." + ext; }
        return n;
    }

    private void queueSend(final String kind, final String target, final String payload) {
        final com.builder.htmlapp.engine.Risk risk = com.builder.htmlapp.engine.RiskGate.INSTANCE.classify(payload);
        long id;
        try {
            id = outbox().enqueue(kind, target, payload, risk);
        } catch (Throwable t) {
            id = -1L;
        }
        if (id < 0) {
            showToast("مش قادر أسجّل الرسالة في قائمة الإرسال");
            return;
        }
        flushOutbox();
    }
    /** يحاول يبعت كل اللي مستحق، واحد ورا التاني، في نفس ترتيب ما اتكتب. */
    private void flushOutbox() {
        runOnUiThread(new Runnable() { public void run() {
            try {
                com.builder.htmlapp.outbox.Outbox ob = outbox();
                for (int n = 0; n < 5; n++) {
                    com.builder.htmlapp.outbox.Outbox.Row row = ob.claimNext();
                    if (row == null) { break; }
                    dispatchPending(row);
                }
            } catch (Throwable t) {
                android.util.Log.w("Nova", "outbox flush failed: " + t);
            }
        }});
    }
    /**
     * ينفّذ صف واحد. الخطر بيتقاس تاني هنا، مش وقت ما اتكتب: لو بقى أعلى من اللي المستخدم وافق عليه،
     * الصف بيتلغى وبيتقاله، ومش بيتبعت سراً.
     */
    private void dispatchPending(final com.builder.htmlapp.outbox.Outbox.Row row) {
        com.builder.htmlapp.outbox.Outbox ob = outbox();
        String text = row.getPayload();
        String subject = "";
        if (row.getKind().equals("email")) {
            try {
                org.json.JSONObject o = new org.json.JSONObject(row.getPayload());
                subject = o.optString("subject", "");
                text = o.optString("body", "");
            } catch (Exception ignored) {}
        }
        com.builder.htmlapp.engine.Risk replay = com.builder.htmlapp.engine.RiskGate.INSTANCE.classify(text);
        com.builder.htmlapp.outbox.OutboxPolicy.Replay verdict =
            com.builder.htmlapp.outbox.OutboxPolicy.INSTANCE.replay(
                com.builder.htmlapp.outbox.OutboxPolicy.INSTANCE.parse(row.getRisk()), replay);
        if (verdict == com.builder.htmlapp.outbox.OutboxPolicy.Replay.CANCEL) {
            ob.markCanceled(row.getId(), "مرفوض: الخطر اتغيّر لـ" + replay.name());
            showToast("الرسالة اتلغت: الخطر اتغيّر");
            return;
        }
        if (verdict == com.builder.htmlapp.outbox.OutboxPolicy.Replay.ASK_AGAIN) {
            ob.markCanceled(row.getId(), "محتاج موافقة تانية قبل الإرسال");
            showToast("الرسالة مستنية موافقة تانية");
            return;
        }
        try {
            Intent i;
            if (row.getKind().equals("sms")) {
                i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + row.getTarget()));
                i.putExtra("sms_body", text);
            } else if (row.getKind().equals("wa")) {
                String digits = row.getTarget().replaceAll("[^0-9]", "");
                i = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://wa.me/" + digits + "?text=" + java.net.URLEncoder.encode(text, "UTF-8")));
            } else if (row.getKind().equals("email")) {
                i = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + row.getTarget()));
                i.putExtra(Intent.EXTRA_SUBJECT, subject);
                i.putExtra(Intent.EXTRA_TEXT, text);
            } else {
                ob.markCanceled(row.getId(), "نوع إرسال مش معروف: " + row.getKind());
                return;
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            // اتسلّمت للتطبيق اللي هيرسلها. الإرسال نفسه مش في إيدينا، والصف بيقول كده.
            ob.markDone(row.getId());
        } catch (Exception e) {
            String msg = row.getKind().equals("wa") ? "واتساب مش متثبت" :
                (row.getKind().equals("email") ? "مفيش تطبيق إيميل" : "مفيش تطبيق رسايل");
            ob.markRetry(row.getId(), msg + ": " + e.getClass().getSimpleName());
            showToast(msg);
        }
    }
    private void hideSplash() {
        if (splashView != null && splashView.getParent() != null) {
            ((android.view.ViewGroup) splashView.getParent()).removeView(splashView);
        }
        splashView = null;
    }
    private void showLock() {
        if (lockOverlay != null) { promptUnlock(); return; }
        android.widget.FrameLayout fl = new android.widget.FrameLayout(this);
        fl.setBackgroundColor(0xFF0F172A);
        android.widget.Button btn = new android.widget.Button(this);
        btn.setText("Locked - tap to unlock");
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.CENTER);
        fl.addView(btn, lp);
        btn.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) { promptUnlock(); }
        });
        addContentView(fl, new android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        lockOverlay = fl;
        if (Build.VERSION.SDK_INT >= 28) { promptUnlock(); }
    }
    private void hideLock() {
        if (lockOverlay != null && lockOverlay.getParent() != null) {
            ((android.view.ViewGroup) lockOverlay.getParent()).removeView(lockOverlay);
        }
        lockOverlay = null;
    }
    private void promptUnlock() {
        if (Build.VERSION.SDK_INT >= 28) {
            android.hardware.biometrics.BiometricPrompt bp = new android.hardware.biometrics.BiometricPrompt.Builder(this)
                .setTitle("App locked")
                .setSubtitle("Unlock to continue")
                .setDeviceCredentialAllowed(true)
                .build();
            bp.authenticate(new android.os.CancellationSignal(), getMainExecutor(),
                new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult result) {
                        hideLock();
                    }
                });
        } else {
            hideLock();
        }
    }
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == NOTIFICATION_PERMISSION_REQUEST && pendingNotification != null) {
            if (grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                postNotification(pendingNotification[0], pendingNotification[1]);
                showToast("Notification posted");
            } else {
                showToast("Notifications are blocked - enable them in app settings");
            }
            pendingNotification = null;
            return;
        }
        if (requestCode == AUDIO_PERMISSION_REQUEST) {
            boolean ok = grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            showToast(ok ? "Music access allowed - ask again" : "Music access denied - the app cannot see your songs");
            return;
        }
        if (requestCode == GEO_PERMISSION_REQUEST && pendingGeoCallback != null) {
            boolean ok = grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            pendingGeoCallback.invoke(pendingGeoOrigin, ok, false);
            pendingGeoCallback = null;
            pendingGeoOrigin = null;
            showToast(ok ? "Location allowed" : "Location denied - the page cannot get your position");
            return;
        }
        if (requestCode == WEB_PERMISSION_REQUEST && pendingPermissionRequest != null) {
            boolean all = grantResults.length > 0;
            for (int r : grantResults) { if (r != android.content.pm.PackageManager.PERMISSION_GRANTED) { all = false; } }
            if (all) {
                /* نفس اللي بيعمله onPermissionRequest قبل المنح: الصفحة هتفتح الميك دلوقتي، فأي حاجة
                   التطبيق ماسكها لازم تتحرّر الأول. المسار المؤجل كان بينحّي المنح من غير تحرير. */
                boolean wantsMic = false;
                for (String r : pendingPermissionRequest.getResources()) {
                    if (r.equals(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE)) { wantsMic = true; }
                }
                if (wantsMic) { releaseMicForWebView(); }
                pendingPermissionRequest.grant(pendingPermissionRequest.getResources());
            }
            else { pendingPermissionRequest.deny(); }
            pendingPermissionRequest = null;
            showToast(all ? "Camera/mic allowed" : "Camera/mic denied - the page cannot use them");
            return;
        }
        if (requestCode == VOICE_PERMISSION_REQUEST) {
            boolean ok = grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            pendingVoice = false;
            showToast(ok ? "Microphone allowed" : "Microphone denied - voice input will not work");
            if (ok) { startListening(); }
            return;
        }
        if (requestCode == CAPTURE_PERMISSION_REQUEST) {
            boolean ok = grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean was = pendingCapture;
            pendingCapture = false;
            if (was) {
                if (ok) { startCaptureNow(); }
                else { nvPhotoFail("صلاحية الكاميرا مقفولة", "need_permission"); }
            }
            showToast(ok ? "Camera allowed" : "Camera denied - the camera cannot open");
            return;
        }
        if (requestCode == CONTACTS_PERMISSION_REQUEST) {
            boolean ok = contactsGranted(grantResults);
            showToast(ok ? "Contacts allowed" : "Contacts denied - search by name will not work");
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_REQUEST) {
            if (fileCallback != null) {
                Uri[] results = null;
                if (resultCode == RESULT_OK && data != null) {
                    results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
                }
                fileCallback.onReceiveValue(results);
                fileCallback = null;
            }
        } else if (requestCode == RESTORE_FILE_REQUEST) {
            deliverPickedFile((resultCode == RESULT_OK && data != null) ? data.getData() : null, true);
        } else if (requestCode == READ_FILE_REQUEST) {
            deliverPickedFile((resultCode == RESULT_OK && data != null) ? data.getData() : null, false);
        } else if (requestCode == IMPORT_DB_REQUEST) {
            final Uri uri = (resultCode == RESULT_OK && data != null) ? data.getData() : null;
            final WebView wv = w;
            if (uri == null) {
                if (wv != null) {
                    wv.post(new Runnable() { public void run() {
                        try { wv.evaluateJavascript("window.__onKnowledgeImport && window.__onKnowledgeImport('{\"ok\":false,\"why\":\"مفيش ملف اتختار\"}')", null); } catch (Throwable ignored) { }
                    } });
                }
            } else {
                String nm = null;
                try { nm = uri.getLastPathSegment(); } catch (Throwable ignored) { }
                final String name = nm == null ? "" : nm;
                /* النسخ بيحصل على خيط خلفي: ٢٫٤ جيجا على خيط الواجهة بيجمّد التطبيق. */
                new Thread(new Runnable() {
                    public void run() {
                        String payload;
                        java.io.InputStream in = null;
                        try {
                            in = getContentResolver().openInputStream(uri);
                            if (in == null) { payload = "{\"ok\":false,\"why\":\"مقدرتش أفتح الملف\"}"; }
                            else { payload = knowledgeBridge.importFrom(in, name).toString(); }
                        } catch (Throwable t) {
                            payload = "{\"ok\":false,\"why\":\"" + String.valueOf(t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()).replace("\\", " ").replace("\"", " ") + "\"}";
                        } finally {
                            try { if (in != null) { in.close(); } } catch (Throwable ignored) { }
                        }
                        final String out = payload;
                        final WebView page = w;
                        if (page != null) {
                            page.post(new Runnable() { public void run() {
                                try { page.evaluateJavascript("window.__onKnowledgeImport && window.__onKnowledgeImport(" + org.json.JSONObject.quote(out) + ")", null); } catch (Throwable ignored) { }
                            } });
                        }
                    }
                }, "nova-knowledge-import").start();
            }
        } else if (requestCode == CAPTURE_REQUEST) {
            final String payload = captureResult(resultCode == RESULT_OK);
            final WebView wv = w;
            if (wv != null) {
                wv.post(new Runnable() {
                    public void run() {
                        try {
                            wv.evaluateJavascript("window.__onPhoto && window.__onPhoto("
                                + org.json.JSONObject.quote(payload) + ")", null);
                        } catch (Throwable ignored) { }
                    }
                });
            }
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }
    @Override public void onBackPressed() {
        if (w != null && w.canGoBack()) { w.goBack(); } else { super.onBackPressed(); }
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // الذاكرة قلت: نسيب اتصال فهرس الكتب، والبحث الجاي بيفتحه تاني لوحده.
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            try { com.builder.htmlapp.sufi.SufiStore.closeIdle(); } catch (Throwable ignored) {}
        }
    }
    /**
     * The wake word lives in a bridge only the release build compiles in, so the Activity cannot call
     * it directly. WakeHost is the app-side owner that always exists: the bridge registers itself
     * there, and these two hooks stop it. Without this the listening loop outlived the screen and kept
     * opening the microphone with a dead Activity behind it.
     */
    @Override protected void onPause() {
        try { com.builder.htmlapp.engine.wake.WakeHost.INSTANCE.onBackground("pause"); } catch (Throwable ignored) {}
        /* The page is told as well: the switch has to show what actually happened, and the wake word
           has to come back on its own when the app returns, because the loop was stopped here. */
        try {
            if (w != null) { w.evaluateJavascript("window.__onAppBackground&&window.__onAppBackground()", null); }
        } catch (Throwable ignored) {}
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        try { com.builder.htmlapp.engine.wake.WakeHost.INSTANCE.onForeground(); } catch (Throwable ignored) {}
        try {
            if (w != null) { w.evaluateJavascript("window.__onAppForeground&&window.__onAppForeground()", null); }
        } catch (Throwable ignored) {}
    }

    @Override protected void onDestroy() {
        try { com.builder.htmlapp.engine.wake.WakeHost.INSTANCE.onBackground("destroy"); } catch (Throwable ignored) {}
        glRun = false;
        try { if (speech != null) { speech.shutdown(); } } catch (Throwable ignored) {}
        if (sr != null) { try { sr.destroy(); } catch (Exception ignored) {} sr = null; }
        super.onDestroy();
    }
    /**
     * جسر دورة الحياة: هل خدمة نوفا في الخلفية شغالة؟
     *
     * اسم مش كائن مجهول عن قصد: خطوة حقن الصوت الأصلي في build-native.yml بتشترط إن فيه كائن مجهول
     * واحد بس في الملف ده (القاعدة في تعليق السطر 328)، ووجود كائن تاني كان بيفشّل بناء الـAPK.
     */
    private final class LifecycleBridge {
        @JavascriptInterface public boolean novaAliveEnabled() {
            return isTrustedCaller() && NovaAliveService.isOn(MainActivity.this);
        }
    }
}
