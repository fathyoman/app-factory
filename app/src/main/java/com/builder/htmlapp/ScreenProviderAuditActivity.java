package com.builder.htmlapp;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/** Read-only local viewer for metadata about screenshots sent to vision providers. */
public final class ScreenProviderAuditActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().getDecorView().setLayoutDirection(android.view.View.LAYOUT_DIRECTION_RTL);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);
        TextView title = new TextView(this);
        title.setText("سجل إرسال صور الشاشة");
        title.setTextSize(21);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);
        TextView subtitle = new TextView(this);
        subtitle.setText("السجل محلي. لا يحتوي على الصور أو نصوص الحقول.");
        subtitle.setTextSize(14);
        root.addView(subtitle);
        ScrollView scroll = new ScrollView(this);
        TextView body = new TextView(this);
        body.setTextSize(14);
        body.setText("بيقرأ السجل المحلي…");
        body.setTextIsSelectable(true);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        new Thread(new Runnable() {
            @Override public void run() {
                final String entries = readEntries();
                runOnUiThread(new Runnable() {
                    @Override public void run() { body.setText(entries); }
                });
            }
        }, "nova-screen-audit-read").start();
    }

    private String readEntries() {
        File file = new File(getFilesDir(), "screen-provider-audit.jsonl");
        if (!file.isFile()) return "مفيش صور شاشة اتبعتت لمزود لحد دلوقتي.";
        StringBuilder out = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            int count = 0;
            while ((line = reader.readLine()) != null) {
                try {
                    JSONObject e = new JSONObject(line);
                    count++;
                    out.append("\n").append(count).append(") ")
                        .append(android.text.format.DateFormat.format("yyyy-MM-dd HH:mm:ss", e.optLong("timestamp"))).append("\n")
                        .append("المزود: ").append(e.optString("provider", "غير معروف")).append("\n")
                        .append("التطبيق: ").append(e.optString("foreground_package", "غير معروف")).append("\n")
                        .append("طريقة الالتقاط: ").append(e.optString("capture_mode", "غير معروف")).append("\n")
                        .append("الحدث: ").append(e.optString("purpose", "غير معروف")).append("\n")
                        .append("النتيجة: ").append(e.optString("status", "تم تجهيز الصورة")).append("\n")
                        .append("العناصر المرقمة: ").append(e.optInt("numbered_elements")).append("\n")
                        .append("إخفاء الحقول الحساسة: ").append(e.optBoolean("masked_editable_and_sensitive_bounds") ? "تم" : "غير مؤكد").append("\n")
                        .append("SHA-256: ").append(e.optString("sha256", "")).append("\n");
                } catch (Exception ignored) { }
            }
            return count == 0 ? "السجل فارغ." : out.toString();
        } catch (Exception e) {
            return "تعذر قراءة السجل المحلي.";
        }
    }
}
