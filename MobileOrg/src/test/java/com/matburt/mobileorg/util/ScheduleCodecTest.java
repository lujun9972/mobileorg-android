package com.matburt.mobileorg.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** JVM tests for ScheduleCodec JSON round-trip and defensive parsing. */
public class ScheduleCodecTest {

    private static boolean[] weekdays(int... isoDays) {
        boolean[] w = new boolean[7]; // [0]=Sunday .. [6]=Saturday
        for (int d : isoDays) w[d % 7] = true; // 1=Mon..6=Sat, 7=Sunday -> w[0]
        return w;
    }

    @Test
    public void roundTripPreservesBothTracks() {
        List<ScheduleRule> rules = new ArrayList<ScheduleRule>();
        rules.add(ScheduleRule.structured("r1", true, 17, 30, weekdays(1, 2, 3, 4, 5)));
        rules.add(ScheduleRule.expression("r2", false, "0 9 29 2 *"));

        List<ScheduleRule> back = ScheduleCodec.fromJson(ScheduleCodec.toJson(rules));
        assertEquals(2, back.size());

        ScheduleRule a = back.get(0);
        assertEquals("r1", a.id);
        assertTrue(a.enabled);
        assertTrue(!a.expression);
        assertEquals(17, a.hour);
        assertEquals(30, a.minute);
        for (int i = 0; i < 7; i++) {
            boolean expect = i >= 1 && i <= 5; // Mon..Fri in 0-based (Sunday=0)
            assertEquals("weekday[" + i + "]", expect, a.weekdays[i]);
        }

        ScheduleRule b = back.get(1);
        assertEquals("r2", b.id);
        assertTrue(!b.enabled);
        assertTrue(b.expression);
        assertEquals("0 9 29 2 *", b.cronExpr);
    }

    @Test
    public void invalidJsonYieldsEmptyList() {
        assertTrue(ScheduleCodec.fromJson("not json").isEmpty());
    }

    @Test
    public void emptyStringYieldsEmptyList() {
        assertTrue(ScheduleCodec.fromJson("").isEmpty());
    }

    @Test
    public void badEntriesAreSkipped() {
        String json = "[{\"id\":\"good\",\"enabled\":true,\"expression\":false,"
                + "\"hour\":9,\"minute\":0,\"weekdays\":\"1,3,5\"},"
                + "{\"enabled\":true,\"expression\":false,\"hour\":8,\"minute\":0,\"weekdays\":\"1\"}," // no id
                + "{\"id\":\"badcron\",\"enabled\":true,\"expression\":true,\"cron\":\"@daily\"}]";     // invalid cron
        List<ScheduleRule> back = ScheduleCodec.fromJson(json);
        assertEquals(1, back.size());
        assertEquals("good", back.get(0).id);
    }

    @Test
    public void expressionTrackRoundTripsCronText() {
        List<ScheduleRule> rules = new ArrayList<ScheduleRule>();
        rules.add(ScheduleRule.expression("x", true, "*/5 * * * *"));
        List<ScheduleRule> back = ScheduleCodec.fromJson(ScheduleCodec.toJson(rules));
        assertEquals("*/5 * * * *", back.get(0).cronExpr);
    }
}
