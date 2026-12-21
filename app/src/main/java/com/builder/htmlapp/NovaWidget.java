package com.builder.htmlapp;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.widget.RemoteViews;

/**
 * The Nova button on the home screen (and on the lock screen), plus one line of state.
 *
 * The line is deliberately narrow: ready, thinking, or answered. The widget is visible on the lock
 * screen, so nothing a person wrote can appear on it - no message text, no question, no answer. The
 * line the live band shows is chosen by the page and may quote a message, so it never reaches here:
 * [com.builder.htmlapp.band.LiveBand] passes the fixed words below and nothing else, and
 * [allowed] refuses anything that is not one of them.
 */
public class NovaWidget extends AppWidgetProvider {

    public static final String STATE_READY = "جاهزة";
    public static final String STATE_THINKING = "بتفكر";
    public static final String STATE_ANSWERED = "خلصت";

    private static final String PREFS = "nova_widget";
    private static final String KEY_STATE = "state";
    private static final String TAG = "NovaWidget";

    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        String state = state(c);
        for (int id : ids) update(c, m, id, state);
    }

    /** Show one of the fixed states on every widget on this phone. */
    public static void push(Context c, String state) {
        String safe = allowed(state) ? state : STATE_READY;
        try {
            c.getSharedPreferences(PREFS, 0).edit().putString(KEY_STATE, safe).apply();
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            int[] ids = m.getAppWidgetIds(new ComponentName(c, NovaWidget.class));
            for (int id : ids) update(c, m, id, safe);
        } catch (Throwable t) {
            Log.w(TAG, "widget state not updated: " + t);
        }
    }

    /** The state the widgets show right now, and the one a new widget starts with. */
    public static String state(Context c) {
        try {
            String s = c.getSharedPreferences(PREFS, 0).getString(KEY_STATE, STATE_READY);
            return allowed(s) ? s : STATE_READY;
        } catch (Throwable t) {
            return STATE_READY;
        }
    }

    /**
     * Only these words may appear on the widget: the three states, and the thinking state with a
     * count of seconds. Anything else is replaced with "جاهزة" rather than drawn, so a message can
     * never reach the lock screen through this line.
     */
    static boolean allowed(String s) {
        if (s == null) return false;
        if (STATE_READY.equals(s) || STATE_THINKING.equals(s) || STATE_ANSWERED.equals(s)) return true;
        return s.matches("بتفكر \\d{1,4} ث");
    }

    private static void update(Context c, AppWidgetManager m, int id, String state) {
        try {
            RemoteViews rv = new RemoteViews(c.getPackageName(), c.getResources().getIdentifier("nova_widget", "layout", c.getPackageName()));
            Intent li = new Intent(c, MainActivity.class);
            li.putExtra("quicktalk", true);
            li.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent pi = PendingIntent.getActivity(c, 7005, li, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            int btn = c.getResources().getIdentifier("nova_widget_btn", "id", c.getPackageName());
            int line = c.getResources().getIdentifier("nova_widget_state", "id", c.getPackageName());
            rv.setOnClickPendingIntent(btn, pi);
            rv.setOnClickPendingIntent(line, pi);
            rv.setTextViewText(line, state);
            m.updateAppWidget(id, rv);
        } catch (Throwable t) {
            Log.w(TAG, "widget " + id + " not updated: " + t);
        }
    }
}
