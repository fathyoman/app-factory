
package com.builder.htmlapp;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.Base64;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import android.os.Build;
import android.view.Display;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import android.os.Bundle;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import com.builder.htmlapp.engine.AppPolicy;
import com.builder.htmlapp.engine.FallbackTap;
import com.builder.htmlapp.engine.GuideMode;
import com.builder.htmlapp.engine.ButtonPick;
import com.builder.htmlapp.engine.Settle;
import com.builder.htmlapp.engine.TapCand;
import com.builder.htmlapp.engine.TapChoice;
import com.builder.htmlapp.engine.TapGuard;
import com.builder.htmlapp.engine.TapIdentity;
import com.builder.htmlapp.engine.DslNode;
import com.builder.htmlapp.engine.ScreenDsl;

import java.util.ArrayList;
import java.util.List;

/**
 * Lets Nova read the screen as text and act on it, only inside apps the user
 * switched on in Nova Control. Password fields are never read. Free, local, no network.
 */
public class NovaAccessibilityService extends AccessibilityService {
    public static volatile NovaAccessibilityService instance;
    private static final String TAG = "NOVA_A11Y";
    private static final int SCREEN_AUDIT_MAX_LINES = 500;
    private final List<AccessibilityNodeInfo> indexed = new ArrayList<AccessibilityNodeInfo>();
    /* What each indexed node was, recorded with the same screen read, so a press can look the thing
       up again instead of trusting a node that may be stale by then. */
    private final List<TapIdentity> indexedIds = new ArrayList<TapIdentity>();

    @Override
    protected void onServiceConnected() {
        instance = this;
        /* A baseline, so the first change after this has something to be a change from. */
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null && root.getPackageName() != null) {
                com.builder.htmlapp.engine.contract.ForegroundLog.INSTANCE.record(
                        root.getPackageName().toString(), System.currentTimeMillis());
            }
        } catch (Throwable ignored) { }
    }

    /* آخر باكدجات ظهرت على الشاشة، وإمتى. الباكدج اللي كان قدام قبل النداء ما يثبتش إن النداء
       هو اللي فتحه، فالمتحقّق بيدوّر على «دخول» مش على «حالة». السجل في ForegroundLog. */
    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        lastEventMs = android.os.SystemClock.uptimeMillis();
        try {
            if (event != null && event.getPackageName() != null) {
                com.builder.htmlapp.engine.contract.ForegroundLog.INSTANCE.record(
                        event.getPackageName().toString(), System.currentTimeMillis());
            }
        } catch (Throwable ignored) { }
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    /** Package of the app on screen, or null when unreadable. Used to keep sensitive apps off cloud models. */
    public String foregroundPackage() {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r == null) return null;
        CharSequence p = r.getPackageName();
        return p == null ? null : p.toString();
    }

    private final ExecutorService shotExecutor = Executors.newSingleThreadExecutor();

    /**
     * Reads the screen with offline OCR (Tesseract, models in the app dir). Only in apps the user allowed
     * (bank and wallet apps are never allowed). The text stays on the phone. Needs Android 11+.
     */
    @android.annotation.TargetApi(30)
    public String screenOcr(java.io.File dataDir) {
        if (Build.VERSION.SDK_INT < 30) return "قراءة الشاشة بالـ OCR محتاجة أندرويد 11 أو أحدث";
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "الشاشة مش متاحة";
        if (!allowedNow(root)) return "التطبيق ده مش مسموح لنوفا. فعّله من شاشة تحكم نوفا.";
        com.builder.htmlapp.engine.OcrEngine ocr = new com.builder.htmlapp.engine.OcrEngine(dataDir, "ara+eng");
        if (!ocr.isReady()) return "موديلات الـ OCR مش متنزلة على الجهاز لسه";
        final Bitmap[] shot = new Bitmap[1];
        final CountDownLatch latch = new CountDownLatch(1);
        takeScreenshot(Display.DEFAULT_DISPLAY, shotExecutor, new AccessibilityService.TakeScreenshotCallback() {
            @Override public void onSuccess(AccessibilityService.ScreenshotResult r) {
                try {
                    Bitmap hw = Bitmap.wrapHardwareBuffer(r.getHardwareBuffer(), r.getColorSpace());
                    if (hw != null) shot[0] = hw.copy(Bitmap.Config.ARGB_8888, false);
                    r.getHardwareBuffer().close();
                } catch (Throwable ignored) {
                }
                latch.countDown();
            }
            @Override public void onFailure(int errorCode) { latch.countDown(); }
        });
        try {
            if (!latch.await(8, TimeUnit.SECONDS)) return "لقطة الشاشة اتأخرت";
        } catch (InterruptedException e) {
            return "اتقطع";
        }
        if (shot[0] == null) return "معرفتش آخد لقطة للشاشة";
        String t = ocr.read(shot[0]);
        if (t == null || t.trim().isEmpty()) return "مفيش نص واضح على الشاشة";
        return t.length() > 3000 ? t.substring(0, 3000) : t;
    }

    /**
     * Android 14+ visual frame for a remote vision provider.
     * All editable/password/secret-labelled bounds are blacked out before encoding.
     * A durable metadata-only audit record is appended before bytes are returned.
     */
    @android.annotation.TargetApi(34)
    public synchronized String screenshotForProvider(String provider) {
        if (Build.VERSION.SDK_INT < 34) return null;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !allowedNow(root) || root.getPackageName() == null ||
                com.builder.htmlapp.engine.PrivacyGuard.INSTANCE.isSensitivePackage(root.getPackageName().toString())) return null;
        if (root.getPackageName() == null ||
                !root.getPackageName().toString().equals(lastRenderedPackage) ||
                lastRenderEventMs != lastEventMs) return null;
        final long captureEventMs = lastEventMs;
        List<DslNode> captureNodes = new ArrayList<DslNode>(indexed.size());
        for (AccessibilityNodeInfo node : indexed) captureNodes.add(new A11yDslNode(node));
        final String capturePackage = lastRenderedPackage;
        final Bitmap[] shot = new Bitmap[1];
        final CountDownLatch latch = new CountDownLatch(1);
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, shotExecutor, new AccessibilityService.TakeScreenshotCallback() {
                @Override public void onSuccess(AccessibilityService.ScreenshotResult result) {
                    try {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(result.getHardwareBuffer(), result.getColorSpace());
                        if (hw != null) shot[0] = hw.copy(Bitmap.Config.ARGB_8888, true);
                        result.getHardwareBuffer().close();
                    } catch (Throwable ignored) { }
                    latch.countDown();
                }
                @Override public void onFailure(int errorCode) { latch.countDown(); }
            });
            if (!latch.await(5, TimeUnit.SECONDS) || shot[0] == null) return null;
            AccessibilityNodeInfo afterCapture = getRootInActiveWindow();
            if (lastEventMs != captureEventMs || afterCapture == null ||
                    afterCapture.getPackageName() == null ||
                    !capturePackage.equals(afterCapture.getPackageName().toString()) ||
                    !allowedNow(afterCapture) ||
                    com.builder.htmlapp.engine.PrivacyGuard.INSTANCE.isSensitivePackage(capturePackage)) return null;
            Bitmap bitmap = shot[0];
            Canvas canvas = new Canvas(bitmap);
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            float sx = bitmap.getWidth() / (float) Math.max(1, dm.widthPixels);
            float sy = bitmap.getHeight() / (float) Math.max(1, dm.heightPixels);
            Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG);
            mask.setColor(android.graphics.Color.BLACK);
            Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
            marker.setColor(0xFF1565C0);
            Paint number = new Paint(Paint.ANTI_ALIAS_FLAG);
            number.setColor(android.graphics.Color.WHITE);
            number.setTextAlign(Paint.Align.CENTER);
            number.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD));
            number.setTextSize(Math.max(18f, bitmap.getWidth() / 42f));

            for (int i = 0; i < captureNodes.size(); i++) {
                DslNode node = captureNodes.get(i);
                float l = node.getLeft() * sx, t = node.getTop() * sy;
                float rr = node.getRight() * sx, b = node.getBottom() * sy;
                String raw = (node.getText() == null ? "" : node.getText()) + " " +
                        (node.getContentDescription() == null ? "" : node.getContentDescription()) + " " +
                        (node.getHint() == null ? "" : node.getHint());
                boolean sensitiveAncestor = node instanceof A11yDslNode &&
                        ((A11yDslNode) node).hasSensitiveSurfaceAncestor();
                boolean redact = com.builder.htmlapp.engine.ScreenshotPrivacy.INSTANCE.mustRedact(
                        node.isPassword(), node.getEditable(), raw, node.getClassName(), sensitiveAncestor);
                if (redact) {
                    canvas.drawRect(l, t, rr, b, mask);
                } else {
                    float radius = Math.max(16f, Math.min(rr-l, b-t) * 0.16f);
                    float cx = Math.max(radius, Math.min(bitmap.getWidth()-radius, (l+rr)/2f));
                    float cy = Math.max(radius, Math.min(bitmap.getHeight()-radius, (t+b)/2f));
                    canvas.drawCircle(cx, cy, radius, marker);
                    canvas.drawText(String.valueOf(i), cx, cy + number.getTextSize()*0.34f, number);
                }
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 82, bytes)) return null;
            byte[] payload = bytes.toByteArray();
            String hash = hex(MessageDigest.getInstance("SHA-256").digest(payload));
            lastPreparedScreenHash = hash;
            JSONObject event = new JSONObject();
            event.put("timestamp", System.currentTimeMillis());
            event.put("provider", provider == null ? "unknown" : provider);
            event.put("purpose", "screenshot_prepared_for_provider");
            event.put("foreground_package", capturePackage);
            event.put("capture_mode", "android_accessibility_screenshot_api34");
            event.put("sha256", hash);
            event.put("masked_editable_and_sensitive_bounds", true);
            event.put("numbered_elements", captureNodes.size());
            java.io.File auditFile = new java.io.File(getFilesDir(), "screen-provider-audit.jsonl");
            if (auditFile.isFile()) {
                java.util.ArrayList<String> previous = new java.util.ArrayList<String>();
                try {
                    java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(auditFile));
                    try { String line; while ((line = reader.readLine()) != null) previous.add(line); }
                    finally { reader.close(); }
                } catch (Throwable ignored) { previous.clear(); }
                if (previous.size() >= SCREEN_AUDIT_MAX_LINES) {
                    int from = Math.max(0, previous.size() - (SCREEN_AUDIT_MAX_LINES - 1));
                    FileOutputStream rotated = new FileOutputStream(auditFile, false);
                    try {
                        for (int n = from; n < previous.size(); n++) rotated.write((previous.get(n) + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    } finally { rotated.close(); }
                }
            }
            FileOutputStream log = new FileOutputStream(auditFile, true);
            try { log.write((event.toString() + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8)); log.flush(); }
            finally { log.close(); }
            return Base64.encodeToString(payload, Base64.NO_WRAP);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Throwable e) {
            Log.w(TAG, "provider screenshot refused", e);
            return null;
        }
    }

    private static String hex(byte[] data) {
        StringBuilder out = new StringBuilder(data.length * 2);
        for (byte b : data) out.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
        return out.toString();
    }

    /** Append the provider outcome, correlated by the SHA-256 of the prepared image. */
    public synchronized void recordScreenshotProviderResult(String provider, boolean success) {
        try {
            JSONObject event = new JSONObject();
            event.put("timestamp", System.currentTimeMillis());
            event.put("provider", provider == null ? "unknown" : provider);
            event.put("purpose", "provider_request_result");
            event.put("status", success ? "completed" : "failed");
            event.put("sha256", lastPreparedScreenHash);
            FileOutputStream log = new FileOutputStream(new java.io.File(getFilesDir(), "screen-provider-audit.jsonl"), true);
            try { log.write((event.toString() + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8)); log.flush(); }
            finally { log.close(); }
        } catch (Throwable e) {
            Log.e(TAG, "could not record vision provider result", e);
        }
    }

    /** Metadata-only audit for a future in-app audit viewer; never contains image bytes or field text. */
    public String readScreenProviderAudit() {
        java.io.File file = new java.io.File(getFilesDir(), "screen-provider-audit.jsonl");
        if (!file.isFile()) return "";
        try {
            byte[] data = java.nio.file.Files.readAllBytes(file.toPath());
            return new String(data, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable ignored) { return ""; }
    }

    private boolean allowedNow(AccessibilityNodeInfo root) {
        if (root == null || root.getPackageName() == null) return false;
        String saved = getSharedPreferences("nova_policy", Context.MODE_PRIVATE).getString("allowed", null);
        return AppPolicy.INSTANCE.isAllowed(AppPolicy.INSTANCE.parse(saved), root.getPackageName().toString());
    }

    /**
     * Screen as numbered text lines, rendered by ScreenDsl: secret-looking text is masked before
     * any model can see it, lines are clipped and the tree is capped. Policy answer if the app is off.
     */
    public synchronized String screenText() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "الشاشة مش متاحة";
        if (!allowedNow(root)) return "التطبيق ده مش مسموح لنوفا. فعّله من شاشة تحكم نوفا.";
        String activeText = renderLocked(root).getText();
        String secondary = secondaryWindowsText(root);
        return secondary.isEmpty() ? activeText : activeText + "\n\n" + secondary;
    }

    /**
     * Secondary split-screen app windows are context only. Their element numbers are namespaced
     * and explicitly read-only; tap(index) continues to target only the active window.
     */
    private String secondaryWindowsText(AccessibilityNodeInfo activeRoot) {
        if (Build.VERSION.SDK_INT < 21) return "";
        final String activePackage = activeRoot.getPackageName() == null
                ? "" : activeRoot.getPackageName().toString();
        final android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        StringBuilder out = new StringBuilder();
        int included = 0;
        try {
            List<android.view.accessibility.AccessibilityWindowInfo> windows = getWindows();
            for (android.view.accessibility.AccessibilityWindowInfo window : windows) {
                if (included >= 2) break;
                if (window == null || window.getType() != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo other = null;
                try {
                    other = window.getRoot();
                    if (other == null || other.getPackageName() == null) continue;
                    String pkg = other.getPackageName().toString();
                    if (pkg.equals(activePackage) || !allowedNow(other)) continue;
                    ScreenDsl.Rendered rendered = ScreenDsl.INSTANCE.render(
                            new A11yDslNode(other), dm.widthPixels, dm.heightPixels,
                            ScreenDsl.MAX_LINES, ScreenDsl.MAX_TEXT, renderVersion);
                    android.graphics.Rect bounds = new android.graphics.Rect();
                    window.getBoundsInScreen(bounds);
                    String block = com.builder.htmlapp.engine.SplitWindowContext.INSTANCE.format(
                            window.getId(), pkg, bounds.toShortString(), rendered.getText());
                    if (out.length() > 0) out.append("\n\n");
                    out.append(block);
                    included++;
                } catch (Throwable ignored) {
                    // A disappearing or inaccessible secondary window is omitted, never guessed.
                } finally {
                    if (other != null) other.recycle();
                }
            }
        } catch (Throwable ignored) { return ""; }
        return out.toString();
    }

    /**
     * Renders the screen through ScreenDsl and remembers the indexed nodes for tap(index).
     * Null when the screen is unreadable or the foreground app is not allowed.
     */
    public synchronized ScreenDsl.Rendered dumpScreen() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !allowedNow(root)) return null;
        return renderLocked(root);
    }

    /** Which read of the screen this is; bumped by every render. */
    private long renderVersion = 0;
    private long lastRenderEventMs = 0L;
    private volatile String lastPreparedScreenHash = "";
    private String lastRenderedPackage = "";
    /* إمتى آخر حدث من النظام. الانتظار بيقيس عليه بدل ما يعيد قراءة الشجرة كل شوية. */
    private volatile long lastEventMs = 0L;

    private ScreenDsl.Rendered renderLocked(AccessibilityNodeInfo root) {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        /* Every read gets its own number, so a press can say which read it was aimed at. */
        renderVersion++;
        ScreenDsl.Rendered r = ScreenDsl.INSTANCE.render(
                new A11yDslNode(root), dm.widthPixels, dm.heightPixels,
                ScreenDsl.MAX_LINES, ScreenDsl.MAX_TEXT, renderVersion);
        lastRenderEventMs = lastEventMs;
        lastRenderedPackage = r.getForegroundPackage();
        indexed.clear();
        indexedIds.clear();
        for (DslNode d : r.getNodes()) {
            AccessibilityNodeInfo n = ((A11yDslNode) d).node();
            indexed.add(n);
            indexedIds.add(identityOf(n, dm.widthPixels, dm.heightPixels));
        }
        return r;
    }

    /**
     * Waits until the system says the screen stopped changing, and two reads in a row agree. A screen
     * that is still costs the first window; a loading one costs the load. [timeoutMs] is the ceiling
     * for a screen that never goes quiet.
     */
    public boolean awaitSettle(long timeoutMs) {
        return Settle.awaitAfterEvents(
                this::screenText,
                android.os.SystemClock::uptimeMillis,
                android.os.SystemClock::sleep,
                this::lastEventMs,
                timeoutMs);
    }

    /** When the system last said something changed on this screen. */
    public long lastEventMs() { return lastEventMs; }

    /** The number of the last screen read. A press carries it back, see [tap(int, long)]. */
    public long screenVersion() { return renderVersion; }

    /** Presses against whatever the screen is now. Kept for callers that do not number their reads. */
    public synchronized boolean tap(int index) { return tap(index, renderVersion); }

    /**
     * Presses the control the number referred to in the read it came from.
     *
     * The numbers only mean something against the read they were taken from: if the screen has been
     * read again since, the same number can be a different control, so a press from an older read is
     * refused by name instead of being aimed at whatever now sits in that place.
     */
    public synchronized boolean tap(int index, long version) {
        TapChoice stale = TapGuard.INSTANCE.refuseStale(version, renderVersion);
        if (stale instanceof TapChoice.Refused) {
            Log.i(TAG, "tap refused: " + ((TapChoice.Refused) stale).getReason() + " - " +
                    ((TapChoice.Refused) stale).getDetail());
            return false;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !allowedNow(root)) return false;
        if (index < 0 || index >= indexedIds.size()) return false;
        TapIdentity want = indexedIds.get(index);
        /* The screen may have moved since it was read. Wait for it to stop, read it again, and look
           the control up by what it is and where it sits - not by the position it had in a list that
           described a screen that is no longer there. */
        awaitSettle(Settle.MAX_WAIT_MS);
        root = getRootInActiveWindow();
        if (root == null) { Log.i(TAG, "tap refused: " + TapGuard.DISAPPEARED + " (no screen)"); return false; }
        if (!allowedNow(root)) return false;
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        renderLocked(root);
        List<TapCand> screen = new ArrayList<TapCand>();
        for (int i = 0; i < indexed.size(); i++) {
            screen.add(candOf(indexed.get(i), dm.widthPixels, dm.heightPixels));
        }
        TapChoice choice = TapGuard.INSTANCE.choose(want, screen);
        if (choice instanceof TapChoice.Refused) {
            TapChoice.Refused no = (TapChoice.Refused) choice;
            Log.i(TAG, "tap refused: " + no.getReason() + " - " + no.getDetail());
            return false;
        }
        int at = ((TapChoice.Hit) choice).getIndex();
        AccessibilityNodeInfo n = indexed.get(at);
        while (n != null && !n.isClickable()) n = n.getParent();
        /* وضع التعليم: نوفا بتلاقي الزرار وبتعلّم عليه، والضغطة ضغطة صاحب الموبايل. */
        GuideMode.Mode guide = GuideMode.from(
                getSharedPreferences(GuideMode.KEY, 0).getString("mode", ""));
        if (!GuideMode.presses(guide)) {
            android.graphics.Rect box = new android.graphics.Rect();
            AccessibilityNodeInfo shown = n != null ? n : indexed.get(at);
            if (shown != null) { shown.getBoundsInScreen(box); }
            GuideOverlay.show(this, box, GuideMode.hint(guide, want.getText()));
            Log.i(TAG, "tap guided (" + guide.name() + "): " + box.toShortString());
            return false;
        }
        if (n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        /* الحارس وافق على الضغط والكنترول نفسه رفض يستقبله (شايفين ده في تطبيقات كتير)، فبندوس
           على النقطة بدل ما الضغطة تفشل. الرفض (اختفت/اتكررت/مش ظاهرة/مغطاة) مابيوصلش هنا خالص. */
        int[] fallback = FallbackTap.point(want.getLeftPct(), want.getTopPct(),
                want.getRightPct(), want.getBottomPct(), dm.widthPixels, dm.heightPixels);
        if (fallback == null) {
            Log.i(TAG, "tap: the control would not take a press and its box cannot be aimed at");
            return false;
        }
        return gestureTap(fallback[0], fallback[1]);
    }

    /**
     * «دوس على إرسال» بلا موديل: الشاشة بتتقرا، والأزرار القابلة للدوس بتتقارن بالطلب محليًا.
     * نتيجة واضحة = ضغطة (بتحترم وضع التعليم)، ونتيجة ملتبسة = أفضل ٣ أسماء بتتعرض على المستخدم.
     */
    public synchronized String tapByText(String query) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) { return "{\"ok\":false,\"why\":\"no-screen\"}"; }
        if (!allowedNow(root)) { return "{\"ok\":false,\"why\":\"blocked\"}"; }
        awaitSettle(Settle.MAX_WAIT_MS);
        root = getRootInActiveWindow();
        if (root == null) { return "{\"ok\":false,\"why\":\"no-screen\"}"; }
        renderLocked(root);
        java.util.List<ButtonPick.Cand> cands = new ArrayList<ButtonPick.Cand>();
        for (int i = 0; i < indexed.size(); i++) {
            AccessibilityNodeInfo n = indexed.get(i);
            String label = n.getText() != null ? n.getText().toString() : "";
            if (label.isEmpty() && n.getContentDescription() != null) {
                label = n.getContentDescription().toString();
            }
            String pkg = n.getPackageName() == null ? "" : n.getPackageName().toString();
            cands.add(new ButtonPick.Cand(pkg, label, n.isClickable()));
        }
        ButtonPick.Pick pick = ButtonPick.INSTANCE.pick(cands, query == null ? "" : query);
        long version = renderVersion;
        if (pick instanceof ButtonPick.Pick.Hit) {
            ButtonPick.Pick.Hit hit = (ButtonPick.Pick.Hit) pick;
            boolean pressed = tap(hit.getIndex(), version);
            Log.i(TAG, "tapByText: " + query + " -> " + hit.getLabel() + " (" + pressed + ")");
            return "{\"ok\":" + pressed + ",\"label\":" + jsonString(hit.getLabel()) + "}";
        }
        if (pick instanceof ButtonPick.Pick.Ambiguous) {
            ButtonPick.Pick.Ambiguous a = (ButtonPick.Pick.Ambiguous) pick;
            StringBuilder names = new StringBuilder();
            for (int idx : a.getBest()) {
                String label = indexedIds.get(idx).getText();
                if (names.length() > 0) names.append("\u060c ");
                names.append(label);
            }
            Log.i(TAG, "tapByText: ambiguous " + names);
            return "{\"ok\":false,\"why\":\"ambiguous\",\"options\":" + jsonString(names.toString()) + "}";
        }
        Log.i(TAG, "tapByText: nothing like " + query);
        return "{\"ok\":false,\"why\":\"none\"}";
    }

    private static String jsonString(String s) {
        if (s == null) return "\"\"";
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '\n') b.append("\\n");
            else b.append(c);
        }
        return b.append('"').toString();
    }

    /** A short touch at one point, for a control that will not take a click action. */
    private boolean gestureTap(int x, int y) {
        if (Build.VERSION.SDK_INT < 24) return false;
        try {
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(x, y);
            android.accessibilityservice.GestureDescription.StrokeDescription stroke =
                    new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 40);
            android.accessibilityservice.GestureDescription gesture =
                    new android.accessibilityservice.GestureDescription.Builder().addStroke(stroke).build();
            boolean sent = dispatchGesture(gesture, null, null);
            Log.i(TAG, "tap: gesture fallback at " + x + "," + y + " -> " + sent);
            return sent;
        } catch (Throwable t) {
            Log.i(TAG, "tap: gesture fallback failed: " + t);
            return false;
        }
    }

    /** What a node is, in the terms a later press can look it up by. Percentages of the screen. */
    private static TapIdentity identityOf(AccessibilityNodeInfo n, int w, int h) {
        android.graphics.Rect b = new android.graphics.Rect();
        n.getBoundsInScreen(b);
        return new TapIdentity(
                n.getPackageName() == null ? "" : n.getPackageName().toString(),
                n.getViewIdResourceName(),
                n.getText() == null ? "" : n.getText().toString(),
                n.getClassName() == null ? "" : n.getClassName().toString(),
                pct(b.left, w), pct(b.top, h), pct(b.right, w), pct(b.bottom, h));
    }

    /** The same node as a candidate the guard can weigh without touching Android. */
    private static TapCand candOf(AccessibilityNodeInfo n, int w, int h) {
        android.graphics.Rect b = new android.graphics.Rect();
        n.getBoundsInScreen(b);
        return new TapCand(
                n.getPackageName() == null ? "" : n.getPackageName().toString(),
                n.getViewIdResourceName(),
                n.getText() == null ? "" : n.getText().toString(),
                n.getClassName() == null ? "" : n.getClassName().toString(),
                pct(b.left, w), pct(b.top, h), pct(b.right, w), pct(b.bottom, h),
                n.isVisibleToUser(),
                n.isClickable());
    }

    private static int pct(int v, int whole) {
        if (whole <= 0) return 0;
        int p = (int) Math.round(v * 100.0 / whole);
        return p < 0 ? 0 : (p > 100 ? 100 : p);
    }

    public boolean type(String text) {
        /* نفس انتظار الضغط: الكتابة في خانة على شاشة لسه بتتحمل بتروح في الهوا. */
        if (!awaitSettle(Settle.MAX_WAIT_MS)) {
            Log.i(TAG, "type: the screen did not go quiet, typing anyway");
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !allowedNow(root)) return false;
        AccessibilityNodeInfo f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f == null || f.isPassword()) return false;
        Bundle a = new Bundle();
        a.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, a);
    }

    /** Package of the app in front, for the share guard. */
    public String captureForegroundPackage() {
        return foregroundPackage();
    }

    /**
     * Text of the visible screen for the floating share button, flattened to plain values.
     * Not gated by the nova_policy allowlist: the user tapped the button himself, so this is one
     * deliberate read. The privacy guard still refuses banking and password apps, and password
     * fields are never read.
     */
    public java.util.List<com.builder.htmlapp.engine.CapturedNode> readCaptureNodes() {
        java.util.ArrayList<com.builder.htmlapp.engine.CapturedNode> out =
                new java.util.ArrayList<com.builder.htmlapp.engine.CapturedNode>();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return out;
        CharSequence p = root.getPackageName();
        String pkg = p == null ? "" : p.toString();
        if (!com.builder.htmlapp.engine.CapturePolicy.INSTANCE.allows(pkg, getPackageName())) {
            return out;
        }
        collectCapture(root, out, 0);
        return out;
    }

    private void collectCapture(AccessibilityNodeInfo node,
                                java.util.List<com.builder.htmlapp.engine.CapturedNode> out,
                                int depth) {
        if (node == null || depth > 40 || out.size() >= 400) return;
        if (!node.isPassword()) {
            String text = "";
            CharSequence t = node.getText();
            if (t != null) text = t.toString();
            if (text.trim().isEmpty()) {
                CharSequence d = node.getContentDescription();
                if (d != null) text = d.toString();
            }
            if (!text.trim().isEmpty()) {
                android.graphics.Rect r = new android.graphics.Rect();
                node.getBoundsInScreen(r);
                CharSequence cls = node.getClassName();
                String id = node.getViewIdResourceName();
                out.add(new com.builder.htmlapp.engine.CapturedNode(
                        text,
                        cls == null ? "" : cls.toString(),
                        id == null ? "" : id,
                        node.isClickable(),
                        r.top));
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectCapture(node.getChild(i), out, depth + 1);
        }
    }

    /**
     * الكتابة في خانة محددة بالمعرّف. الخانة لازم تكون موجودة **في الشجرة الحالية** وبنفس بوابة
     * الخصوصية اللي بتقرا منها formFieldsJson: يعني الصفحة ما تقدرش تكتب في خانة هي مش شايفاها،
     * ولا في خانة مش ظاهرة، ولا في خانة سر (الباسورد بيترفض هنا كمان، مش بس في الخطة).
     * النتيجة: ok / notfound / secret / policy / failed.
     */
    public String typeIntoField(String viewId, String value) {
        if (viewId == null || viewId.trim().isEmpty()) return "notfound";
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "notfound";
        CharSequence p = root.getPackageName();
        String pkg = p == null ? "" : p.toString();
        if (!com.builder.htmlapp.engine.CapturePolicy.INSTANCE.allows(pkg, getPackageName())) {
            return "policy";
        }
        /* التطبيق لازم يعدي بوابة فتح التطبيقات وقايمة المستخدم قبل أي كتابة. */
        if (!com.builder.htmlapp.engine.AppLaunchGate.INSTANCE.may(this, pkg)) {
            return "blocked";
        }
        AccessibilityNodeInfo hit = findEditableById(root, viewId.trim(), 0);
        if (hit == null) return "notfound";
        if (hit.isPassword()) return "secret";
        if (!awaitSettle(Settle.MAX_WAIT_MS)) {
            Log.i(TAG, "typeIntoField: the screen did not go quiet, typing anyway");
        }
        Bundle a = new Bundle();
        a.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value == null ? "" : value);
        return hit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, a) ? "ok" : "failed";
    }

    /**
     * بيقرا نص حقل بعد الكتابة فيه — عشان نوفا ماتقولش «كتبت» وهي مش متأكدة.
     *
     * قراءة بس، وبعد بوابة [CapturePolicy] وقايمة المستخدم. خانة السر بترجع "secret" من غير نص.
     * بيرجّع null لو الحقل مش موجود أو مقدرتش أقراه — وساعتها الكتابة ماتعتبرش متأكدة.
     */
    public String readFieldText(String viewId) {
        if (viewId == null || viewId.trim().isEmpty()) return null;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        CharSequence p = root.getPackageName();
        String pkg = p == null ? "" : p.toString();
        if (!com.builder.htmlapp.engine.CapturePolicy.INSTANCE.allows(pkg, getPackageName())) return null;
        AccessibilityNodeInfo hit = findEditableById(root, viewId.trim(), 0);
        if (hit == null) return null;
        if (hit.isPassword()) return "secret";
        CharSequence t = null;
        try { t = hit.getText(); } catch (Throwable ignored) { }
        return t == null ? "" : t.toString();
    }

    private AccessibilityNodeInfo findEditableById(AccessibilityNodeInfo node, String viewId, int depth) {
        if (node == null || depth > 40) return null;
        try {
            String id = node.getViewIdResourceName();
            if (id != null && id.equals(viewId) && node.isEditable() && node.isVisibleToUser()) {
                return node;
            }
        } catch (Throwable ignored) {
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo r = findEditableById(node.getChild(i), viewId, depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    /**
     * حقول الشاشة القابلة للكتابة: اسم الخانة وتلميحها وهل هي خانة سر. قراءة بس.
     *
     * مفيش قيمة بتتقرا هنا: الحقل المليان نصّه هو القيمة، فبنقرا التلميح أو الوصف أو اسم المعرّف
     * بس ومش بننده getText على خانة قابلة للكتابة. ونفس بوابة الخصوصية بتاعة زرار المشاركة
     * (CapturePolicy) بتمنع تطبيقات البنوك والباسوردات من الأول.
     */
    public String formFieldsJson(int max) {
        org.json.JSONArray arr = new org.json.JSONArray();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return arr.toString();
        CharSequence p = root.getPackageName();
        String pkg = p == null ? "" : p.toString();
        if (!com.builder.htmlapp.engine.CapturePolicy.INSTANCE.allows(pkg, getPackageName())) {
            return arr.toString();
        }
        /* نفس بوابة فتح التطبيقات: التطبيق لازم يكون في القايمة المسموحة اللي المستخدم حطها. */
        if (!com.builder.htmlapp.engine.AppLaunchGate.INSTANCE.may(this, pkg)) {
            return arr.toString();
        }
        collectFormFields(root, arr, 0, max <= 0 ? 40 : Math.min(max, 80));
        return arr.toString();
    }

    private void collectFormFields(AccessibilityNodeInfo node, org.json.JSONArray out, int depth, int max) {
        if (node == null || depth > 40 || out.length() >= max) return;
        try {
            if (node.isEditable() && node.isVisibleToUser()) {
                String label = "";
                CharSequence h = node.getHintText();
                if (h != null) label = h.toString();
                if (label.trim().isEmpty()) {
                    CharSequence d = node.getContentDescription();
                    if (d != null) label = d.toString();
                }
                String id = node.getViewIdResourceName();
                if (label.trim().isEmpty() && id != null) {
                    int slash = id.indexOf('/');
                    label = slash >= 0 ? id.substring(slash + 1) : id;
                }
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("label", label.trim());
                o.put("secret", node.isPassword());
                o.put("id", id == null ? "" : id);
                android.graphics.Rect r = new android.graphics.Rect();
                node.getBoundsInScreen(r);
                o.put("top", r.top);
                out.put(o);
            }
        } catch (Throwable ignored) {
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectFormFields(node.getChild(i), out, depth + 1, max);
        }
    }

    /** One frame of the screen as a bitmap, or null. Used when the tree exposes no link. */
    public Bitmap captureScreenshotBitmap() {
        if (Build.VERSION.SDK_INT < 30) return null;
        final Bitmap[] shot = new Bitmap[1];
        final CountDownLatch latch = new CountDownLatch(1);
        takeScreenshot(Display.DEFAULT_DISPLAY, shotExecutor, new AccessibilityService.TakeScreenshotCallback() {
            @Override public void onSuccess(AccessibilityService.ScreenshotResult r) {
                try {
                    Bitmap hw = Bitmap.wrapHardwareBuffer(r.getHardwareBuffer(), r.getColorSpace());
                    if (hw != null) shot[0] = hw.copy(Bitmap.Config.ARGB_8888, false);
                    r.getHardwareBuffer().close();
                } catch (Throwable ignored) {
                }
                latch.countDown();
            }
            @Override public void onFailure(int errorCode) { latch.countDown(); }
        });
        try {
            if (!latch.await(8, TimeUnit.SECONDS)) return null;
        } catch (InterruptedException e) {
            return null;
        }
        return shot[0];
    }

    public boolean back() { return performGlobalAction(GLOBAL_ACTION_BACK); }

    public boolean home() { return performGlobalAction(GLOBAL_ACTION_HOME); }

    public boolean scroll() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !allowedNow(root)) return false;
        return scrollFirst(root);
    }

    private boolean scrollFirst(AccessibilityNodeInfo n) {
        if (n == null) return false;
        if (n.isScrollable() && n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true;
        for (int i = 0; i < n.getChildCount(); i++) if (scrollFirst(n.getChild(i))) return true;
        return false;
    }

    /**
     * PhoneDive-inspired directional gesture, implemented on Nova's existing service.
     * Coordinates stay inside the active app's central content area; no screen text or
     * credentials are captured by this operation.
     */
    public synchronized boolean swipe(String direction) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !allowedNow(root) || Build.VERSION.SDK_INT < 24) return false;
        try {
            android.app.KeyguardManager keyguard = getSystemService(android.app.KeyguardManager.class);
            android.os.PowerManager power = getSystemService(android.os.PowerManager.class);
            if ((keyguard != null && keyguard.isKeyguardLocked()) ||
                    (power != null && !power.isInteractive())) return false;

            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int w = dm.widthPixels;
            int h = dm.heightPixels;
            if (w < 2 || h < 2) return false;
            float sx = w * 0.5f, sy = h * 0.68f, ex = sx, ey = h * 0.34f;
            String d = direction == null ? "" : direction.trim().toLowerCase(java.util.Locale.ROOT);
            switch (d) {
                case "up": break;
                case "down": sy = h * 0.34f; ey = h * 0.68f; break;
                case "left": sx = w * 0.82f; ex = w * 0.18f; sy = ey = h * 0.48f; break;
                case "right": sx = w * 0.18f; ex = w * 0.82f; sy = ey = h * 0.48f; break;
                default: return false;
            }
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(sx, sy);
            path.lineTo(ex, ey);
            android.accessibilityservice.GestureDescription gesture =
                    new android.accessibilityservice.GestureDescription.Builder()
                            .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 320))
                            .build();
            return dispatchGesture(gesture, null, null);
        } catch (Throwable t) {
            Log.w(TAG, "directional swipe failed: " + t.getClass().getSimpleName());
            return false;
        }
    }

    private boolean allowedGlobalAction(int action) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        return root != null && allowedNow(root) && performGlobalAction(action);
    }

    public boolean recents() { return allowedGlobalAction(GLOBAL_ACTION_RECENTS); }

    public boolean notifications() { return allowedGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); }

    public boolean quickSettings() { return allowedGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS); }
}
