package com.matburt.mobileorg.util;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * JSON codec for the Sync Schedule rule list stored in SharedPreferences
 * (key {@code syncScheduleRules}) and carried inside SyncConfigHelper exports.
 *
 * Defensive by design: a corrupt or hand-edited file must never crash the
 * app — invalid entries are skipped, a broken payload yields an empty list.
 */
public class ScheduleCodec {

    private ScheduleCodec() {
    }

    public static String toJson(List<ScheduleRule> rules) {
        JSONArray array = new JSONArray();
        if (rules == null) return array.toString();
        for (ScheduleRule r : rules) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", r.id);
                o.put("enabled", r.enabled);
                o.put("expression", r.expression);
                if (r.expression) {
                    o.put("cron", r.cronExpr);
                } else {
                    o.put("hour", r.hour);
                    o.put("minute", r.minute);
                    StringBuilder weekdays = new StringBuilder();
                    for (int i = 0; i < 7; i++) {
                        if (!r.weekdays[i]) continue;
                        if (weekdays.length() > 0) weekdays.append(',');
                        weekdays.append(i); // 0-based, Sunday=0 (matches cron dow)
                    }
                    o.put("weekdays", weekdays.toString());
                }
                array.put(o);
            } catch (JSONException ignored) {
                // Individual entry failure must not break the whole list.
            }
        }
        return array.toString();
    }

    public static List<ScheduleRule> fromJson(String json) {
        List<ScheduleRule> out = new ArrayList<ScheduleRule>();
        if (json == null || json.trim().isEmpty()) return out;
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                try {
                    ScheduleRule r = parseOne(array.getJSONObject(i));
                    if (r != null) out.add(r);
                } catch (JSONException ignored) {
                    // Skip corrupt entry.
                }
            }
        } catch (JSONException ignored) {
            return out; // Broken payload -> whatever parsed so far (usually empty).
        }
        return out;
    }

    /** Returns null when the entry is missing required fields or invalid. */
    private static ScheduleRule parseOne(JSONObject o) throws JSONException {
        String id = o.optString("id", null);
        if (id == null || id.isEmpty()) return null;
        boolean enabled = o.optBoolean("enabled", false);
        if (o.optBoolean("expression", false)) {
            String cron = o.optString("cron", null);
            if (cron == null || cron.isEmpty()) return null;
            try {
                CronExpression.parse(cron); // Validate before accepting.
            } catch (IllegalArgumentException e) {
                return null;
            }
            return ScheduleRule.expression(id, enabled, cron);
        }
        if (!o.has("hour") || !o.has("minute") || !o.has("weekdays")) return null;
        int hour = o.getInt("hour");
        int minute = o.getInt("minute");
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) return null;
        boolean[] weekdays = new boolean[7];
        for (String s : o.getString("weekdays").split(",")) {
            try {
                int dow = Integer.parseInt(s.trim());
                if (dow < 0 || dow > 6) return null;
                weekdays[dow] = true;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return ScheduleRule.structured(id, enabled, hour, minute, weekdays);
    }
}
