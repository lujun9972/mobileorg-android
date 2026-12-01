package com.matburt.mobileorg.util;

import java.util.Calendar;
import java.util.TreeSet;

/**
 * Minimal standard 5-field cron expression (minute hour day-of-month month
 * day-of-week) with next-fire-time calculation.
 *
 * Dialect (deliberately locked down, see ADR 0006):
 * - Fields: {@code *}, {@code ?} (dom/dow only, treated like *), {@code *}{@code /n},
 *   {@code a}, {@code a-b}, {@code a-b/n}, comma lists.
 * - dow: 0-7 with both 0 and 7 meaning Sunday; English names rejected.
 * - No {@code @}shorthands, no seconds field.
 * - vixie-cron semantics: if both dom and dow are restricted, a day matches
 *   when EITHER matches; otherwise the unrestricted field matches every day.
 */
public class CronExpression {

    private static final int FIVE_YEAR_LIMIT = 5;

    private final TreeSet<Integer> minutes;
    private final TreeSet<Integer> hours;
    private final TreeSet<Integer> daysOfMonth;
    private final TreeSet<Integer> months;
    private final TreeSet<Integer> daysOfWeek;
    private final boolean domRestricted;
    private final boolean dowRestricted;

    private CronExpression(TreeSet<Integer> minutes, TreeSet<Integer> hours,
            TreeSet<Integer> daysOfMonth, TreeSet<Integer> months,
            TreeSet<Integer> daysOfWeek, boolean domRestricted, boolean dowRestricted) {
        this.minutes = minutes;
        this.hours = hours;
        this.daysOfMonth = daysOfMonth;
        this.months = months;
        this.daysOfWeek = daysOfWeek;
        this.domRestricted = domRestricted;
        this.dowRestricted = dowRestricted;
    }

    /** Parse a standard 5-field cron expression; throws IllegalArgumentException on any violation. */
    public static CronExpression parse(String expr) {
        if (expr == null) throw new IllegalArgumentException("expression is null");
        String trimmed = expr.trim();
        if (trimmed.isEmpty()) throw new IllegalArgumentException("expression is empty");
        if (trimmed.startsWith("@")) throw new IllegalArgumentException("@shorthands not supported");
        String[] fields = trimmed.split("\\s+");
        if (fields.length != 5) {
            throw new IllegalArgumentException("expected 5 fields, got " + fields.length);
        }
        TreeSet<Integer> minutes = parseField(fields[0], 0, 59, false, "minute");
        TreeSet<Integer> hours = parseField(fields[1], 0, 23, false, "hour");
        TreeSet<Integer> dom = parseField(fields[2], 1, 31, true, "day-of-month");
        TreeSet<Integer> months = parseField(fields[3], 1, 12, false, "month");
        TreeSet<Integer> dow = parseField(fields[4], 0, 7, true, "day-of-week");
        // Normalize 7 -> 0 (both mean Sunday).
        if (dow.contains(7)) {
            dow.remove(7);
            dow.add(0);
        }
        return new CronExpression(minutes, hours, dom, months, dow,
                !fields[2].equals("*") && !fields[2].equals("?"),
                !fields[4].equals("*") && !fields[4].equals("?"));
    }

    /** Parse one field into a sorted set of values. */
    private static TreeSet<Integer> parseField(String field, int min, int max,
            boolean allowQuestionMark, String name) {
        TreeSet<Integer> out = new TreeSet<Integer>();
        for (String part : field.split(",")) {
            if (part.isEmpty()) throw new IllegalArgumentException(name + ": empty list item");
            String rangePart = part;
            int step = 1;
            int slash = part.indexOf('/');
            if (slash >= 0) {
                rangePart = part.substring(0, slash);
                String stepPart = part.substring(slash + 1);
                step = parseValue(stepPart, name, 1, max - min + 1);
                if (step <= 0) throw new IllegalArgumentException(name + ": step must be >= 1");
            }
            int lo, hi;
            if (rangePart.equals("*") || (rangePart.equals("?") && allowQuestionMark)) {
                lo = min;
                hi = max;
            } else if (rangePart.equals("?")) {
                throw new IllegalArgumentException(name + ": '?' only allowed for day fields");
            } else {
                int dash = rangePart.indexOf('-');
                if (dash >= 0) {
                    lo = parseValue(rangePart.substring(0, dash), name, min, max);
                    hi = parseValue(rangePart.substring(dash + 1), name, min, max);
                } else {
                    lo = parseValue(rangePart, name, min, max);
                    hi = slash >= 0 ? max : lo; // "a/n" == "a-max/n"
                }
            }
            if (lo > hi) throw new IllegalArgumentException(name + ": range start > end");
            for (int v = lo; v <= hi; v += step) {
                out.add(v);
            }
        }
        if (out.isEmpty()) throw new IllegalArgumentException(name + ": no values");
        return out;
    }

    private static int parseValue(String s, String name, int min, int max) {
        int v;
        try {
            v = Integer.parseInt(s);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + ": '" + s + "' is not a number");
        }
        if (v < min || v > max) {
            throw new IllegalArgumentException(name + ": " + v + " out of range " + min + "-" + max);
        }
        return v;
    }

    /**
     * Next matching instant strictly after {@code after}, or null if no match
     * within the next 5 years (Calendar handles month/day rollovers, so the
     * day-walk loop terminates on impossible dates like Feb 30 by itself).
     */
    public Long nextFire(Calendar after) {
        Calendar cal = (Calendar) after.clone();
        cal.add(Calendar.MINUTE, 1);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        int limitYear = cal.get(Calendar.YEAR) + FIVE_YEAR_LIMIT;
        while (cal.get(Calendar.YEAR) <= limitYear) {
            if (!months.contains(cal.get(Calendar.MONTH) + 1)) {
                cal.add(Calendar.MONTH, 1);
                cal.set(Calendar.DAY_OF_MONTH, 1);
                cal.set(Calendar.HOUR_OF_DAY, 0);
                cal.set(Calendar.MINUTE, 0);
                continue;
            }
            if (!dayMatches(cal)) {
                cal.add(Calendar.DAY_OF_MONTH, 1);
                cal.set(Calendar.HOUR_OF_DAY, 0);
                cal.set(Calendar.MINUTE, 0);
                continue;
            }
            if (!hours.contains(cal.get(Calendar.HOUR_OF_DAY))) {
                cal.set(Calendar.MINUTE, 0);
                cal.add(Calendar.HOUR_OF_DAY, 1);
                continue;
            }
            if (!minutes.contains(cal.get(Calendar.MINUTE))) {
                cal.add(Calendar.MINUTE, 1);
                continue;
            }
            return cal.getTimeInMillis();
        }
        return null;
    }

    /**
     * vixie-cron day matching: with both dom and dow restricted, a day matches
     * when either matches; otherwise an unrestricted field is always true.
     */
    private boolean dayMatches(Calendar cal) {
        boolean domOk = !domRestricted || daysOfMonth.contains(cal.get(Calendar.DAY_OF_MONTH));
        boolean dowOk = !dowRestricted
                || daysOfWeek.contains(cal.get(Calendar.DAY_OF_WEEK) - 1); // Calendar: Sunday=1
        if (domRestricted && dowRestricted) return domOk || dowOk;
        return domOk && dowOk;
    }
}
