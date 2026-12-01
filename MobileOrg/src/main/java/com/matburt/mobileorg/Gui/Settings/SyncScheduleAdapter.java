package com.matburt.mobileorg.Gui.Settings;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.SwitchCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.matburt.mobileorg.R;
import com.matburt.mobileorg.util.ScheduleRule;

import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Adapter for the Sync Schedule rule list: enable switch, one-line rule
 * description, and the next fire time as subtitle.
 */
public class SyncScheduleAdapter extends RecyclerView.Adapter<SyncScheduleAdapter.VH> {

    interface Callbacks {
        void onRuleEnabledChanged(ScheduleRule updated);

        void onRuleClicked(ScheduleRule rule);
    }

    private final List<ScheduleRule> rules;
    private final Callbacks callbacks;
    private final Context context;
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat fireFormat = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
    private final String[] shortWeekdays;
    private final String everyDayLabel;

    SyncScheduleAdapter(List<ScheduleRule> rules, Callbacks callbacks, Context context) {
        this.rules = rules;
        this.callbacks = callbacks;
        this.context = context;
        // getShortWeekdays() is 1-based (index 0 empty, 1=Sunday .. 7=Saturday);
        // shift down to match ScheduleRule's 0-based weekdays ([0]=Sunday).
        String[] symbols = new DateFormatSymbols().getShortWeekdays();
        shortWeekdays = new String[7];
        for (int i = 0; i < 7; i++) shortWeekdays[i] = symbols[i + 1];
        everyDayLabel = context.getString(R.string.sync_schedule_every_day);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_sync_schedule, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        final ScheduleRule rule = rules.get(position);

        holder.title.setText(describe(rule));
        holder.subtitle.setText(describeNextFire(rule));
        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                callbacks.onRuleClicked(rule);
            }
        });
        // Clear the listener before setChecked so recycling doesn't fire stale callbacks.
        holder.enabled.setOnCheckedChangeListener(null);
        holder.enabled.setChecked(rule.enabled);
        holder.enabled.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                callbacks.onRuleEnabledChanged(cloneWithEnabled(rule, isChecked));
            }
        });
    }

    private ScheduleRule cloneWithEnabled(ScheduleRule rule, boolean enabled) {
        if (rule.expression) {
            return ScheduleRule.expression(rule.id, enabled, rule.cronExpr);
        }
        return ScheduleRule.structured(rule.id, enabled, rule.hour, rule.minute, rule.weekdays);
    }

    private String describe(ScheduleRule rule) {
        if (rule.expression) return rule.cronExpr;
        StringBuilder weekdays = new StringBuilder();
        int checked = 0;
        for (int i = 0; i < 7; i++) {
            if (!rule.weekdays[i]) continue;
            checked++;
            if (weekdays.length() > 0) weekdays.append(' ');
            weekdays.append(shortWeekdays[i]);
        }
        Calendar cal = Calendar.getInstance();
        cal.clear();
        cal.set(Calendar.HOUR_OF_DAY, rule.hour);
        cal.set(Calendar.MINUTE, rule.minute);
        String time = timeFormat.format(cal.getTime());
        if (checked == 0) return time;
        if (checked == 7) return time + " · " + everyDayLabel;
        return time + " · " + weekdays;
    }

    private String describeNextFire(ScheduleRule rule) {
        Long fire = rule.nextFire(Calendar.getInstance());
        if (fire == null) return context.getString(R.string.sync_schedule_never);
        return context.getString(R.string.sync_schedule_next_fire, fireFormat.format(new Date(fire)));
    }

    @Override
    public int getItemCount() {
        return rules.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final SwitchCompat enabled;
        final TextView title;
        final TextView subtitle;

        VH(@NonNull View itemView) {
            super(itemView);
            enabled = itemView.findViewById(R.id.item_enabled);
            title = itemView.findViewById(R.id.item_title);
            subtitle = itemView.findViewById(R.id.item_subtitle);
        }
    }
}
