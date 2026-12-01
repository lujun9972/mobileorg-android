package com.matburt.mobileorg.util;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.preference.PreferenceManager;

import com.matburt.mobileorg.Services.SyncService;

import java.util.Calendar;
import java.util.List;

/**
 * Sync Schedule: fires a sync at predefined time points (ADR 0006).
 *
 * One-shot alarm chain: a single alarm holds the nearest matching point of all
 * enabled rules; after each fire the next point is recomputed (SyncService's
 * SYNC_SCHEDULE branch). Independent of the Interval Sync repeating alarm —
 * its PendingIntent uses a real action so {@code filterEquals} differs (that
 * test ignores extras; sharing a request code + component would collide).
 */
public class SyncSchedule {

    /** Real Intent action for the schedule alarm (NOT an extra — see class doc). */
    public static final String ACTION_SYNC_SCHEDULE = "com.matburt.mobileorg.action.SYNC_SCHEDULE";

    public static final String KEY_ENABLED = "syncScheduleEnabled";
    public static final String KEY_EXACT = "syncScheduleExact";
    public static final String KEY_CATCHUP_WINDOW = "syncScheduleCatchUpWindow";
    public static final String KEY_RULES = "syncScheduleRules";

    private static final String DEFAULT_CATCHUP_WINDOW = "7200000"; // 2h
    private static final long MINUTE_MS = 60_000L;

    private SyncSchedule() {
    }

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext());
    }

    public static List<ScheduleRule> loadRules(Context context) {
        return ScheduleCodec.fromJson(prefs(context).getString(KEY_RULES, "[]"));
    }

    /** Persist rules and reschedule the alarm chain (used by UI and config import). */
    public static void saveRules(Context context, List<ScheduleRule> rules) {
        prefs(context).edit().putString(KEY_RULES, ScheduleCodec.toJson(rules)).apply();
        scheduleNext(context);
    }

    /** Cancel, then — if enabled and a match exists — arm one alarm at the nearest point. */
    public static void scheduleNext(Context context) {
        cancel(context);
        if (!prefs(context).getBoolean(KEY_ENABLED, false)) return;
        Long next = nextFireMillis(context);
        if (next == null) return;

        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = alarmPendingIntent(context);
        if (prefs(context).getBoolean(KEY_EXACT, false)) {
            // Exact track: reuse ReminderScheduler's tiered fallback
            // (API 31+ without SCHEDULE_EXACT_ALARM -> setWindow automatically).
            ReminderScheduler.applyStrategy(am,
                    ReminderScheduler.chooseAlarmStrategy(Build.VERSION.SDK_INT,
                            ReminderScheduler.canExactAlarms(am)),
                    AlarmManager.RTC_WAKEUP, next, pi);
        } else if (Build.VERSION.SDK_INT >= 23) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
        } else {
            am.set(AlarmManager.RTC_WAKEUP, next, pi);
        }
    }

    public static void cancel(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(alarmPendingIntent(context));
    }

    /** Nearest upcoming fire across enabled rules; null when off / no rules / no match. */
    public static Long nextFireMillis(Context context) {
        if (!prefs(context).getBoolean(KEY_ENABLED, false)) return null;
        Calendar now = Calendar.getInstance();
        Long best = null;
        for (ScheduleRule rule : loadRules(context)) {
            Long fire = rule.nextFire(now);
            if (fire != null && (best == null || fire < best)) best = fire;
        }
        return best;
    }

    /**
     * Catch-up on boot / app start: if any enabled rule was due within the
     * catch-up window (missed while the device was off/asleep), run one sync
     * now. Network failures at fire time are NOT catch-up eligible — they just
     * wait for the next matching point, so this only inspects rule times.
     *
     * @return true when a catch-up sync was started.
     */
    public static boolean catchUpIfMissed(Context context) {
        if (!prefs(context).getBoolean(KEY_ENABLED, false)) return false;
        long window;
        try {
            window = Long.parseLong(prefs(context).getString(KEY_CATCHUP_WINDOW, DEFAULT_CATCHUP_WINDOW));
        } catch (NumberFormatException e) {
            window = Long.parseLong(DEFAULT_CATCHUP_WINDOW);
        }
        if (window <= 0) return false;

        long now = System.currentTimeMillis();
        Calendar search = Calendar.getInstance();
        search.setTimeInMillis(now - window - MINUTE_MS); // back off 1 min: nextFire is strictly after
        for (ScheduleRule rule : loadRules(context)) {
            Long missed = rule.nextFire(search);
            if (missed != null && missed <= now) {
                Compat.startService(context, new Intent(context, SyncService.class));
                return true;
            }
        }
        return false;
    }

    private static PendingIntent alarmPendingIntent(Context context) {
        Intent intent = new Intent(context, SyncService.class);
        intent.setAction(ACTION_SYNC_SCHEDULE); // real action: keeps filterEquals apart from Interval Sync's alarm
        return Compat.getServicePendingIntent(context, 0, intent, Compat.FLAG_IMMUTABLE);
    }
}
