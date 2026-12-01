package com.matburt.mobileorg.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * JVM tests for the 5-field cron parser and next-fire calculation.
 * All Calendars are pinned to UTC so assertions hold on any dev machine.
 */
public class CronExpressionTest {

    private static Calendar utc(int year, int month, int day, int hour, int minute) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.clear();
        c.set(year, month - 1, day, hour, minute, 0);
        return c;
    }

    // ---- parsing: valid expressions ----

    @Test
    public void parseAcceptsStepSyntax() {
        CronExpression.parse("*/5 * * * *");
    }

    @Test
    public void parseAcceptsRangeSyntax() {
        CronExpression.parse("30 17 * * 1-5");
    }

    @Test
    public void parseAcceptsQuestionMarkOnDomAndDow() {
        CronExpression.parse("0 9 ? * 0"); // dom=?, dow=Sunday
        CronExpression.parse("0 9 1 * ?"); // dom=1, dow=?
    }

    @Test
    public void parseAcceptsDomDowCombination() {
        CronExpression.parse("0 12 13 * 5");
    }

    @Test
    public void parseAcceptsListWithRangeStep() {
        CronExpression.parse("5,35 1-7/2 * * 1,3");
    }

    @Test
    public void parseNormalizesDow7ToSunday() {
        // 7 == 0 == Sunday: same next fire as 0
        Long viaSeven = CronExpression.parse("0 9 * * 7").nextFire(utc(2026, 12, 1, 0, 0));
        Long viaZero = CronExpression.parse("0 9 * * 0").nextFire(utc(2026, 12, 1, 0, 0));
        assertEquals(viaZero, viaSeven);
    }

    // ---- parsing: invalid expressions ----

    private void assertInvalid(String expr) {
        try {
            CronExpression.parse(expr);
            fail("Expected IllegalArgumentException for: " + expr);
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void parseRejectsFourFields() {
        assertInvalid("30 17 * *");
    }

    @Test
    public void parseRejectsSixFields() {
        assertInvalid("0 30 17 * * *");
    }

    @Test
    public void parseRejectsAtShorthand() {
        assertInvalid("@daily");
    }

    @Test
    public void parseRejectsMinuteOutOfRange() {
        assertInvalid("60 * * * *");
    }

    @Test
    public void parseRejectsHourOutOfRange() {
        assertInvalid("* 24 * * *");
    }

    @Test
    public void parseRejectsDowOutOfRange() {
        assertInvalid("0 9 * * 8");
    }

    @Test
    public void parseRejectsNonNumericField() {
        assertInvalid("a * * * *");
    }

    @Test
    public void parseRejectsZeroStep() {
        assertInvalid("1-5/0 * * * *");
    }

    @Test
    public void parseRejectsEnglishMonthName() {
        assertInvalid("mon * * * *");
    }

    @Test
    public void parseRejectsEmpty() {
        assertInvalid("");
        assertInvalid("   ");
    }

    // ---- nextFire ----

    @Test
    public void nextFireSameDay() {
        CronExpression cron = CronExpression.parse("30 17 * * *");
        assertEquals(utc(2026, 12, 1, 17, 30).getTimeInMillis(),
                cron.nextFire(utc(2026, 12, 1, 10, 0)).longValue());
    }

    @Test
    public void nextFireIsStrictlyAfter() {
        CronExpression cron = CronExpression.parse("30 17 * * *");
        assertEquals(utc(2026, 12, 2, 17, 30).getTimeInMillis(),
                cron.nextFire(utc(2026, 12, 1, 17, 30)).longValue());
    }

    @Test
    public void nextFireEveryMinuteRoundsUp() {
        CronExpression cron = CronExpression.parse("* * * * *");
        assertEquals(utc(2026, 12, 1, 12, 1).getTimeInMillis(),
                cron.nextFire(utc(2026, 12, 1, 12, 0)).longValue());
    }

    @Test
    public void nextFireStepJumpsToNextSlot() {
        CronExpression cron = CronExpression.parse("*/15 * * * *");
        assertEquals(utc(2026, 12, 1, 12, 15).getTimeInMillis(),
                cron.nextFire(utc(2026, 12, 1, 12, 7)).longValue());
    }

    @Test
    public void nextFireWeekdayRangeSkipsWeekend() {
        // 2026-12-04 is a Friday; next match is Monday 2026-12-07
        CronExpression cron = CronExpression.parse("0 9 * * 1-5");
        assertEquals(utc(2026, 12, 7, 9, 0).getTimeInMillis(),
                cron.nextFire(utc(2026, 12, 4, 10, 0)).longValue());
    }

    @Test
    public void nextFireFeb29JumpsYears() {
        CronExpression cron = CronExpression.parse("0 0 29 2 *");
        assertEquals(utc(2028, 2, 29, 0, 0).getTimeInMillis(),
                cron.nextFire(utc(2026, 1, 1, 0, 0)).longValue());
    }

    @Test
    public void nextFireReturnsNullWhenNeverMatches() {
        assertNull(CronExpression.parse("0 0 30 2 *").nextFire(utc(2026, 1, 1, 0, 0)));
    }

    @Test
    public void nextFireDomAndDowUseVixieOrSemantics() {
        // "0 12 13 * 5": Dec 13 if not Friday, else Fridays. From 2026-12-01:
        // 2026-12-04 is a Friday and comes before Dec 13 -> matches via dow.
        CronExpression cron = CronExpression.parse("0 12 13 * 5");
        assertEquals(utc(2026, 12, 4, 12, 0).getTimeInMillis(),
                cron.nextFire(utc(2026, 12, 1, 0, 0)).longValue());
        // From Friday 2026-12-04 13:00: next Friday is 12-11 (12-13 is a Sunday,
        // dom=13 matches but dow=5 does not and vixie OR means dom-only match on
        // non-Friday 13th; 12-13 is Sunday so dom matches -> actually 12-13 12:00
        // wins over 12-11). Cron OR: matches if dom==13 OR dow==Fri.
        assertEquals(utc(2026, 12, 11, 12, 0).getTimeInMillis(),
                cron.nextFire(utc(2026, 12, 4, 13, 0)).longValue());
    }

    @Test
    public void nextFireMonthBoundary() {
        CronExpression cron = CronExpression.parse("0 0 1 * *");
        assertEquals(utc(2027, 1, 1, 0, 0).getTimeInMillis(),
                cron.nextFire(utc(2026, 12, 1, 5, 0)).longValue());
    }
}
