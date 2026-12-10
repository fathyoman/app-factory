package com.builder.htmlapp;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import com.builder.htmlapp.engine.AgentLoop;

import java.util.List;
import java.util.Locale;

/** Connects the agent loop to the accessibility service. Reads and acts only through it. */
public class NovaUiController implements AgentLoop.UiController {
    private final Context ctx;

    public NovaUiController(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    private NovaAccessibilityService svc() { return NovaAccessibilityService.instance; }

    @Override public String screenText() {
        NovaAccessibilityService s = svc();
        return s == null ? "خدمة إمكانية الوصول مش شغالة" : s.screenText();
    }

    @Override public String screenshotBase64() { return null; }

    @Override public boolean tap(int index) { NovaAccessibilityService s = svc(); return s != null && s.tap(index); }

    @Override public long screenVersion() { NovaAccessibilityService s = svc(); return s == null ? 0L : s.screenVersion(); }

    @Override public boolean tap(int index, long version) {
        NovaAccessibilityService s = svc();
        return s != null && s.tap(index, version);
    }

    @Override public boolean type(String text) { NovaAccessibilityService s = svc(); return s != null && s.type(text); }

    @Override public boolean scroll() { NovaAccessibilityService s = svc(); return s != null && s.scroll(); }

    @Override public boolean back() { NovaAccessibilityService s = svc(); return s != null && s.back(); }

    @Override public boolean home() { NovaAccessibilityService s = svc(); return s != null && s.home(); }

    @Override public boolean openApp(String name) {
        PackageManager pm = ctx.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris = pm.queryIntentActivities(main, 0);
        String q = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return false;
        for (ResolveInfo ri : ris) {
            String label = ri.loadLabel(pm).toString().toLowerCase(Locale.ROOT);
            String pkg = ri.activityInfo.packageName;
            if (com.builder.htmlapp.engine.AppPolicy.INSTANCE.isSensitive(pkg)) continue;
            if (label.contains(q) || pkg.equals(q)) {
                Intent li = pm.getLaunchIntentForPackage(pkg);
                if (li == null) return false;
                li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(li);
                return true;
            }
        }
        return false;
    }
}
