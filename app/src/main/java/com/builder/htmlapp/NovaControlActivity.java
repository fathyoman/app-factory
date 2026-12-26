package com.builder.htmlapp;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Toast;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.builder.htmlapp.engine.AppPolicy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Nova control screen: permissions shortcuts and the per-app allow list.
 * Nothing here sends messages or spends money. Those always need in-app confirmation.
 */
public class NovaControlActivity extends Activity {
    private static final String PREFS = "nova_policy";
    private Set<String> allowed;
    private SharedPreferences sp;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        allowed = AppPolicy.INSTANCE.parse(sp.getString("allowed", null));

        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad * 2, pad, pad);
        sv.addView(root);
        setContentView(sv);

        root.addView(title("تحكم نوفا"));
        root.addView(note("الصلاحيات: كل زرار يفتح شاشة الإعدادات المناسبة. الإرسال باسمك بيطلب موافقتك جوه التطبيق دايمًا. والفلوس والدفع ممنوعين خالص في نوفا."));

        root.addView(button("صلاحيات التشغيل (مايك، كاميرا، جهات، تقويم، موقع، إشعارات، وسائط)", new View.OnClickListener() {
            public void onClick(View v) { requestRuntime(); }
        }));
        root.addView(settingsButton("خدمة إمكانية الوصول (للتحكم في الشاشة)", Settings.ACTION_ACCESSIBILITY_SETTINGS, null));
        root.addView(settingsButton("الظهور فوق التطبيقات", Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:" + getPackageName()));
        root.addView(settingsButton("الوصول للإشعارات", "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS", null));
        root.addView(settingsButton("الوصول لكل الملفات", Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:" + getPackageName()));
        root.addView(settingsButton("تجاهل توفير البطارية", Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, null));

        /* نوفا سامعاك: مفتاح واحد. الخدمة بتشتغل والميك مفتوح، وبترد بالصوت وتسأل قبل ما تنفّذ.
           أندرويد ١٤ بيسمح بالبدء من هنا والتطبيق مفتوح بس، فالمفتاح ده هو الباب. */
        root.addView(title("السماع الدايم"));
        root.addView(note("من غير «يا نوفا»: قول «اتصل بماما» وهي تسألك وتنفّذ. الميك بيفضل مفتوح، وده بياكل بطارية — اقفله لما مش محتاجه. لازم إذن المايك، والخدمة بتفضل شغالة بعد ما تقفل التطبيق."));
        final Switch voiceSw = new Switch(this);
        voiceSw.setText("نوفا سامعاك");
        voiceSw.setChecked(com.builder.htmlapp.voice.VoiceService.isOn(this));
        voiceSw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton c, boolean on) {
                if (on) {
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                        requestRuntime();
                        Toast.makeText(NovaControlActivity.this, "وافق على المايك الأول وبعدين شغّل السماع", Toast.LENGTH_LONG).show();
                        voiceSw.setChecked(false);
                        return;
                    }
                    com.builder.htmlapp.voice.VoiceService.start(NovaControlActivity.this);
                    Toast.makeText(NovaControlActivity.this, "سامعاك. قول أمرك من غير يا نوفا", Toast.LENGTH_SHORT).show();
                } else {
                    com.builder.htmlapp.voice.VoiceService.stop(NovaControlActivity.this);
                }
            }
        });
        root.addView(voiceSw);

        // ---- floating share button (share module) ----
        root.addView(title("زرار المشاركة العائم"));
        root.addView(note("زرار بيظهر فوق التطبيقات. دوسة واحدة تاخد لينك البوست أو صورة الشاشة وتبعتها على تليجرام، ودوسة مزدوجة تبدأ جلسة شاشة وصوت. الأبلكيشنز اللي فيها فلوس أو باسورد مش بتتصور خالص."));
        root.addView(button("إعداد البوت (توكن وشات آي دي)", new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(NovaControlActivity.this, com.builder.htmlapp.share.ShareSetupActivity.class));
            }
        }));
        root.addView(button("شغّل زرار المشاركة", new View.OnClickListener() {
            public void onClick(View v) {
                if (!com.builder.htmlapp.share.ShareLaunch.INSTANCE.canDrawOverlays(NovaControlActivity.this)) {
                    Toast.makeText(NovaControlActivity.this, "لازم صلاحية الظهور فوق التطبيقات الأول", Toast.LENGTH_LONG).show();
                    startActivity(com.builder.htmlapp.share.ShareLaunch.INSTANCE.overlaySettings(NovaControlActivity.this));
                    return;
                }
                com.builder.htmlapp.share.ShareLaunch.INSTANCE.requestMic(NovaControlActivity.this, 41);
                com.builder.htmlapp.share.ShareLaunch.INSTANCE.start(NovaControlActivity.this);
                Toast.makeText(NovaControlActivity.this, "الزرار شغال ✓", Toast.LENGTH_SHORT).show();
            }
        }));
        root.addView(button("اقفل زرار المشاركة", new View.OnClickListener() {
            public void onClick(View v) {
                com.builder.htmlapp.share.ShareLaunch.INSTANCE.stop(NovaControlActivity.this);
                Toast.makeText(NovaControlActivity.this, "الزرار اتقفل", Toast.LENGTH_SHORT).show();
            }
        }));

        addModelAndProfiles(root);
        root.addView(title("التطبيقات اللي نوفا يتحكم فيها"));
        root.addView(note("شغّل أو اطفي لكل تطبيق. التطبيقات المالية (بنوك ومحافظ) ممنوعة ومقفولة ومش ممكن تتفعل."));

        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris = pm.queryIntentActivities(main, 0);
        final List<String> sug = AppPolicy.INSTANCE.getSuggested();
        final PackageManager fpm = pm;
        Collections.sort(ris, new Comparator<ResolveInfo>() {
            public int compare(ResolveInfo a, ResolveInfo c) {
                boolean sa = sug.contains(a.activityInfo.packageName);
                boolean sc = sug.contains(c.activityInfo.packageName);
                if (sa != sc) return sa ? -1 : 1;
                return a.loadLabel(fpm).toString().compareToIgnoreCase(c.loadLabel(fpm).toString());
            }
        });
        boolean sugHeader = false, restHeader = false;
        List<String> seen = new ArrayList<String>();
        for (ResolveInfo ri : ris) {
            final String pkg = ri.activityInfo.packageName;
            if (seen.contains(pkg) || pkg.equals(getPackageName())) continue;
            seen.add(pkg);
            boolean isSug = sug.contains(pkg);
            if (isSug && !sugHeader) { root.addView(note("مقترحة")); sugHeader = true; }
            if (!isSug && !restHeader) { root.addView(note("باقي التطبيقات")); restHeader = true; }
            Switch sw = new Switch(this);
            String label = ri.loadLabel(pm).toString();
            if (AppPolicy.INSTANCE.isSensitive(pkg)) { label = "⛔ " + label; sw.setEnabled(false); }
            sw.setText(label);
            sw.setChecked(allowed.contains(pkg));
            sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                public void onCheckedChanged(CompoundButton c, boolean on) {
                    allowed = AppPolicy.INSTANCE.toggle(allowed, pkg, on);
                    sp.edit().putString("allowed", AppPolicy.INSTANCE.serialize(allowed)).apply();
                }
            });
            root.addView(sw);
        }
    }

    private android.widget.EditText field(String hint, String value, boolean secret) {
        android.widget.EditText e = new android.widget.EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        if (value != null) e.setText(value);
        if (secret) e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    private void addModelAndProfiles(LinearLayout root) {
        final SharedPreferences mp = getSharedPreferences("nova_model", MODE_PRIVATE);
        root.addView(title("بيئات العمل"));
        root.addView(note("اختار بيئة: بتغيّر التطبيقات المسموحة والنموذج مرة واحدة."));
        for (final com.builder.htmlapp.engine.WorkProfile p : com.builder.htmlapp.engine.WorkProfiles.INSTANCE.getBuiltins()) {
            root.addView(button(p.getName() + " (" + p.getApps().size() + ")", new View.OnClickListener() {
                public void onClick(View v) {
                    NovaCommands.setProfile(NovaControlActivity.this, p.getId());
                    recreate();
                }
            }));
        }
        root.addView(title("النموذج"));
        root.addView(note("Ollama هو الأول. العنوان مثلاً http://192.168.1.20:11434 لو على الكمبيوتر. مفتاح Gemini بيتحفظ على الموبايل بس ومش بيتعرض تاني."));
        final android.widget.EditText url = field("عنوان Ollama", mp.getString("baseUrl", ""), false);
        final android.widget.EditText model = field("اسم نموذج Ollama", mp.getString("model", ""), false);
        final android.widget.EditText key = field(mp.getString("geminiKey", "").isEmpty() ? "مفتاح Gemini (اختياري)" : "مفتاح Gemini محفوظ، اكتب جديد للتغيير", "", true);
        root.addView(url);
        root.addView(model);
        root.addView(key);
        root.addView(button("حفظ إعدادات النموذج", new View.OnClickListener() {
            public void onClick(View v) {
                SharedPreferences.Editor ed = mp.edit();
                ed.putString("baseUrl", url.getText().toString().trim());
                ed.putString("model", model.getText().toString().trim());
                String k = key.getText().toString().trim();
                if (!k.isEmpty()) ed.putString("geminiKey", k);
                ed.apply();
                recreate();
            }
        }));
    }

    private TextView title(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(20);
        v.setPadding(0, 24, 0, 8);
        return v;
    }

    private TextView note(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setPadding(0, 8, 0, 8);
        return v;
    }

    private Button button(String t, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t);
        b.setOnClickListener(l);
        return b;
    }

    private Button settingsButton(String t, final String action, final String uri) {
        return button(t, new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    Intent i = new Intent(action);
                    if (uri != null) i.setData(Uri.parse(uri));
                    startActivity(i);
                } catch (Exception e) {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                }
            }
        });
    }

    private void requestRuntime() {
        List<String> p = new ArrayList<String>();
        p.add(Manifest.permission.RECORD_AUDIO);
        p.add(Manifest.permission.CAMERA);
        p.add(Manifest.permission.READ_CONTACTS);
        p.add(Manifest.permission.READ_CALENDAR);
        p.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33) {
            p.add(Manifest.permission.POST_NOTIFICATIONS);
            p.add(Manifest.permission.READ_MEDIA_IMAGES);
            p.add(Manifest.permission.READ_MEDIA_VIDEO);
            p.add(Manifest.permission.READ_MEDIA_AUDIO);
        }
        requestPermissions(p.toArray(new String[0]), 7);
    }
}
