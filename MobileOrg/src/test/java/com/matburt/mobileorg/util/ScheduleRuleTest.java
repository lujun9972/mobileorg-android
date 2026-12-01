package com.matburt.mobileorg.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Calendar;
import java.util.TimeZone;

/** JVM tests for ScheduleRule: structured rules normalize to cron, nextFire delegates. */
public class ScheduleRuleTest {

    private static Calendar utc(int year, int month, int day, int hour, int minute) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.clear();
        c.set(year, month - 1, day, hour, minute, 0);
        return c;
    }

    private static boolean[] weekdays(int... isoDays) {
        boolean[] w = new boolean[7]; // [0]=Sunday .. [6]=Saturday
        for (int d : isoDays) w[d % 7] = true; // 1=Mon..6=Sat, 7=Sunday -> w[0]
        return w;
    }

    @Test
    public void structuredRuleNormalizesToEquivalentCron() {
        // Mon-Fri 17:30; 2026-12-01 is a Tuesday, inside the set -> same day 17:30
        ScheduleRule rule = ScheduleRule.structured("r1", true, 17, 30, weekdays(1, 2, 3, 4, 5));
        assertEquals(utc(2026, 12, 1, 17, 30).getTimeInMillis(),
                rule.nextFire(utc(2026, 12, 1, 10, 0)).longValue());
    }

    @Test
    public void structuredRuleSkipsWeekend() {
        // From Friday 2026-12-04 18:00 -> Monday 2026-12-07 09:00
        ScheduleRule rule = ScheduleRule.structured("r1", true, 9, 0, weekdays(1, 2, 3, 4, 5));
        assertEquals(utc(2026, 12, 7, 9, 0).getTimeInMillis(),
                rule.nextFire(utc(2026, 12, 4, 18, 0)).longValue());
    }

    @Test
    public void expressionRuleDelegatesToCron() {
        ScheduleRule rule = ScheduleRule.expression("r2", true, "30 17 * * *");
        assertEquals(utc(2026, 12, 1, 17, 30).getTimeInMillis(),
                rule.nextFire(utc(2026, 12, 1, 10, 0)).longValue());
    }

    @Test
    public void allWeekdaysClearedYieldsNull() {
        ScheduleRule rule = ScheduleRule.structured("r3", true, 9, 0, new boolean[7]);
        assertNull(rule.nextFire(utc(2026, 12, 1, 10, 0)));
    }

    @Test
    public void invalidExpressionYieldsNullNotThrow() {
        ScheduleRule rule = ScheduleRule.expression("r4", true, "@daily");
        assertNull(rule.nextFire(utc(2026, 12, 1, 10, 0)));
    }

    @Test
    public void disabledRuleYieldsNull() {
        ScheduleRule rule = ScheduleRule.structured("r5", false, 9, 0, weekdays(1));
        assertNull(rule.nextFire(utc(2026, 12, 1, 10, 0)));
    }
}
