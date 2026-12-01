package com.matburt.mobileorg.util;

import java.util.Calendar;

/**
 * One Sync Schedule rule (see ADR 0006). Two forms:
 * - Structured: one time of day plus the weekdays it applies to.
 * - Expression: a raw standard 5-field cron expression.
 *
 * Both tracks normalize to a {@link CronExpression} so the next-fire
 * calculation lives in exactly one place.
 */
public class ScheduleRule {

    public final String id;
    public final boolean enabled;
    /** true = cron expression track; false = structured track. */
    public final boolean expression;
    /** Structured track: hour 0-23. */
    public final int hour;
    /** Structured track: minute 0-59. */
    public final int minute;
    /** Structured track: length 7, [0]=Sunday .. [6]=Saturday. */
    public final boolean[] weekdays;
    /** Expression track: raw 5-field cron text. */
    public final String cronExpr;

    private final CronExpression cron;

    private ScheduleRule(String id, boolean enabled, boolean expression,
            int hour, int minute, boolean[] weekdays, String cronExpr, CronExpression cron) {
        this.id = id;
        this.enabled = enabled;
        this.expression = expression;
        this.hour = hour;
        this.minute = minute;
        this.weekdays = weekdays;
        this.cronExpr = cronExpr;
        this.cron = cron;
    }

    public static ScheduleRule structured(String id, boolean enabled,
            int hour, int minute, boolean[] weekdays) {
        boolean[] w = new boolean[7];
        if (weekdays != null) {
            System.arraycopy(weekdays, 0, w, 0, Math.min(7, weekdays.length));
        }
        return new ScheduleRule(id, enabled, false, hour, minute, w, null, buildCron(false, hour, minute, w, null));
    }

    public static ScheduleRule expression(String id, boolean enabled, String cronExpr) {
        return new ScheduleRule(id, enabled, true, 0, 0, new boolean[7], cronExpr, buildCron(true, 0, 0, null, cronExpr));
    }

    /** Build (and cache) the normalized CronExpression; null when invalid. */
    private static CronExpression buildCron(boolean isExpression, int hour, int minute,
            boolean[] weekdays, String cronExpr) {
        try {
            if (isExpression) {
                return CronExpression.parse(cronExpr);
            }
            StringBuilder dow = new StringBuilder();
            boolean all = true;
            for (int i = 0; i < 7; i++) {
                if (!weekdays[i]) { all = false; continue; }
                if (dow.length() > 0) dow.append(',');
                dow.append(i); // 0-based index == cron dow (Sunday=0)
            }
            String dowField = all ? "*" : dow.toString();
            return CronExpression.parse(minute + " " + hour + " * * " + dowField);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Next fire strictly after {@code after}, or null when disabled, no
     * weekday selected, the expression is invalid, or nothing matches in time.
     */
    public Long nextFire(Calendar after) {
        if (!enabled || cron == null) return null;
        return cron.nextFire(after);
    }
}
