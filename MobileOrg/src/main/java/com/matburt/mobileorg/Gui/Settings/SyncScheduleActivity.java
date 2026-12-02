package com.matburt.mobileorg.Gui.Settings;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.NumberPicker;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.textfield.TextInputEditText;
import com.matburt.mobileorg.R;
import com.matburt.mobileorg.util.CronExpression;
import com.matburt.mobileorg.util.OrgUtils;
import com.matburt.mobileorg.util.ScheduleRule;
import com.matburt.mobileorg.util.SyncSchedule;

import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * List of Sync Schedule rules (see ADR 0006) with an add/edit dialog.
 * Each rule is edited in one of two tracks: structured (time + weekdays)
 * or raw 5-field cron expression with live validation and next-fire
 * preview. Every change is persisted via {@link SyncSchedule#saveRules}.
 */
public class SyncScheduleActivity extends AppCompatActivity implements SyncScheduleAdapter.Callbacks {

    private static final int[] WEEKDAY_CHIP_IDS = {
            R.id.wd_0, R.id.wd_1, R.id.wd_2, R.id.wd_3, R.id.wd_4, R.id.wd_5, R.id.wd_6 };

    private List<ScheduleRule> rules;
    private SyncScheduleAdapter adapter;
    private final SimpleDateFormat fireFormat =
            new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        OrgUtils.setTheme(this);
        super.onCreate(savedInstanceState);
        OrgUtils.applyCustomThemeWindow(this);
        setContentView(R.layout.activity_sync_schedule);
        setTitle(R.string.sync_schedule_title);

        rules = SyncSchedule.loadRules(this);
        adapter = new SyncScheduleAdapter(rules, this, this);
        RecyclerView list = findViewById(R.id.sync_schedule_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        updateEmptyState();

        findViewById(R.id.sync_schedule_add).setOnClickListener(
                v -> showEditDialog(null));
    }

    @Override
    public void onRuleEnabledChanged(ScheduleRule updated) {
        replaceAndSave(updated);
    }

    @Override
    public void onRuleClicked(ScheduleRule rule) {
        showEditDialog(rule);
    }

    private void replaceAndSave(ScheduleRule updated) {
        boolean replaced = false;
        for (int i = 0; i < rules.size(); i++) {
            if (rules.get(i).id.equals(updated.id)) {
                rules.set(i, updated);
                replaced = true;
                break;
            }
        }
        if (!replaced) rules.add(updated);
        SyncSchedule.saveRules(this, rules);
        adapter.notifyDataSetChanged();
        updateEmptyState();
    }

    private void deleteRule(ScheduleRule rule) {
        for (int i = 0; i < rules.size(); i++) {
            if (rules.get(i).id.equals(rule.id)) {
                rules.remove(i);
                break;
            }
        }
        SyncSchedule.saveRules(this, rules);
        adapter.notifyDataSetChanged();
        updateEmptyState();
    }

    private void updateEmptyState() {
        boolean empty = rules.isEmpty();
        findViewById(R.id.sync_schedule_empty).setVisibility(
                empty ? View.VISIBLE : View.GONE);
        findViewById(R.id.sync_schedule_list).setVisibility(
                empty ? View.GONE : View.VISIBLE);
    }

    private void showEditDialog(final ScheduleRule existing) {
        final View view = getLayoutInflater().inflate(
                R.layout.dialog_sync_schedule_edit, null);

        final NumberPicker hourPicker = view.findViewById(R.id.time_hour);
        final NumberPicker minutePicker = view.findViewById(R.id.time_minute);
        hourPicker.setMinValue(0);
        hourPicker.setMaxValue(23);
        hourPicker.setWrapSelectorWheel(true);
        minutePicker.setMinValue(0);
        minutePicker.setMaxValue(59);
        minutePicker.setWrapSelectorWheel(true);

        final ChipGroup weekdayGroup = view.findViewById(R.id.weekday_group);
        String[] symbols = new DateFormatSymbols().getShortWeekdays();
        for (int i = 0; i < 7; i++) {
            ((Chip) view.findViewById(WEEKDAY_CHIP_IDS[i])).setText(symbols[i + 1]);
        }

        final TextInputEditText cronInput = view.findViewById(R.id.cron_input);
        final TextView cronPreview = view.findViewById(R.id.cron_preview);
        final RadioGroup modeGroup = view.findViewById(R.id.mode_group);
        final View timeSection = view.findViewById(R.id.time_section);
        final View cronSection = view.findViewById(R.id.cron_section);

        // Seed pickers/chips/mode from the rule being edited (or defaults).
        if (existing == null) {
            Calendar now = Calendar.getInstance();
            hourPicker.setValue(now.get(Calendar.HOUR_OF_DAY));
            minutePicker.setValue(now.get(Calendar.MINUTE));
            for (int chipId : WEEKDAY_CHIP_IDS) {
                ((Chip) view.findViewById(chipId)).setChecked(true);
            }
        } else if (existing.expression) {
            modeGroup.check(R.id.mode_cron);
            cronInput.setText(existing.cronExpr);
        } else {
            hourPicker.setValue(existing.hour);
            minutePicker.setValue(existing.minute);
            for (int i = 0; i < 7; i++) {
                ((Chip) view.findViewById(WEEKDAY_CHIP_IDS[i]))
                        .setChecked(existing.weekdays[i]);
            }
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(existing == null
                        ? R.string.sync_schedule_add
                        : R.string.sync_schedule_title)
                .setView(view)
                .setPositiveButton(R.string.sync_schedule_save, null)
                .setNegativeButton(R.string.sync_schedule_cancel, null);
        if (existing != null) {
            // Neutral stays bound to the open edit dialog: confirm stacks on
            // top, cancelling keeps the user's in-progress edits.
            builder.setNeutralButton(R.string.sync_schedule_delete,
                    (d, w) -> confirmDelete(existing));
        }
        final AlertDialog dialog = builder.create();
        dialog.show();

        final Button saveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        saveButton.setOnClickListener(v -> {
            if (trySave(existing, view)) dialog.dismiss();
        });

        cronInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                validateCron(s.toString(), cronPreview, saveButton);
            }
        });

        modeGroup.setOnCheckedChangeListener((group, checkedId) ->
                applyModeUi(checkedId == R.id.mode_cron, timeSection, cronSection,
                        cronInput, hourPicker, minutePicker, weekdayGroup, cronPreview, saveButton));

        // Apply visibility and Save-button state for the seeded mode.
        applyModeUi(modeGroup.getCheckedRadioButtonId() == R.id.mode_cron, timeSection,
                cronSection, cronInput, hourPicker, minutePicker, weekdayGroup, cronPreview,
                saveButton);
    }

    /**
     * Mode-dependent dialog state. In time mode Save stays enabled — the
     * weekday check happens on click (Toast, dialog stays open). In cron
     * mode Save follows the expression's validity. The Save button must
     * never be driven by cron validation while in time mode: that left it
     * permanently grey since picking a time touches no text.
     */
    private void applyModeUi(boolean cronMode, View timeSection, View cronSection,
            TextInputEditText cronInput, NumberPicker hourPicker, NumberPicker minutePicker,
            ChipGroup weekdayGroup, TextView cronPreview, Button saveButton) {
        timeSection.setVisibility(cronMode ? View.GONE : View.VISIBLE);
        cronSection.setVisibility(cronMode ? View.VISIBLE : View.GONE);
        if (!cronMode) {
            saveButton.setEnabled(true);
            return;
        }
        // Switching to the cron track starts from the equivalent expression
        // of the current structured state.
        if (cronInput.length() == 0) {
            cronInput.setText(buildEquivalentExpression(hourPicker, minutePicker, weekdayGroup));
        }
        validateCron(String.valueOf(cronInput.getText()), cronPreview, saveButton);
    }

    private void confirmDelete(ScheduleRule rule) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.sync_schedule_delete)
                .setMessage(R.string.sync_schedule_delete_confirm)
                .setPositiveButton(R.string.sync_schedule_delete, (d, w) -> {
                    d.dismiss();
                    deleteRule(rule);
                })
                .setNegativeButton(R.string.sync_schedule_cancel, null)
                .show();
    }

    private boolean trySave(ScheduleRule existing, View view) {
        boolean cronMode =
                ((RadioGroup) view.findViewById(R.id.mode_group))
                        .getCheckedRadioButtonId() == R.id.mode_cron;
        String id = existing == null ? UUID.randomUUID().toString() : existing.id;
        boolean enabled = existing != null && existing.enabled;

        if (cronMode) {
            TextInputEditText cronInput = view.findViewById(R.id.cron_input);
            String text = String.valueOf(cronInput.getText()).trim();
            try {
                CronExpression.parse(text);
            } catch (IllegalArgumentException e) {
                return false; // Save is already disabled; belt and braces.
            }
            replaceAndSave(ScheduleRule.expression(id, enabled, text));
            return true;
        }

        NumberPicker hourPicker = view.findViewById(R.id.time_hour);
        NumberPicker minutePicker = view.findViewById(R.id.time_minute);
        // Pitfall: NumberPicker.getValue() returns the initial value until
        // focus is cleared (docs/pitfalls.md).
        hourPicker.clearFocus();
        minutePicker.clearFocus();

        boolean[] weekdays = new boolean[7];
        int checked = 0;
        for (int i = 0; i < 7; i++) {
            boolean on = ((Chip) view.findViewById(WEEKDAY_CHIP_IDS[i])).isChecked();
            weekdays[i] = on;
            if (on) checked++;
        }
        if (checked == 0) {
            Toast.makeText(this, R.string.sync_schedule_no_weekday, Toast.LENGTH_SHORT).show();
            return false;
        }
        replaceAndSave(ScheduleRule.structured(
                id, enabled, hourPicker.getValue(), minutePicker.getValue(), weekdays));
        return true;
    }

    /** The cron expression equivalent to the current structured state. */
    private String buildEquivalentExpression(NumberPicker hourPicker, NumberPicker minutePicker,
            ChipGroup weekdayGroup) {
        hourPicker.clearFocus();
        minutePicker.clearFocus();
        StringBuilder dow = new StringBuilder();
        int checked = 0;
        for (int i = 0; i < 7; i++) {
            if (!((Chip) weekdayGroup.findViewById(WEEKDAY_CHIP_IDS[i])).isChecked()) continue;
            if (dow.length() > 0) dow.append(',');
            dow.append(i); // 0-based index == cron dow (Sunday=0)
            checked++;
        }
        String dowField = checked == 7 ? "*" : dow.toString();
        return minutePicker.getValue() + " " + hourPicker.getValue() + " * * " + dowField;
    }

    /** Live cron validation: preview the next fire, disable Save when invalid. */
    private void validateCron(String text, TextView preview, Button saveButton) {
        if (text.trim().isEmpty()) {
            preview.setText(R.string.sync_schedule_cron_hint);
            saveButton.setEnabled(false);
            return;
        }
        try {
            CronExpression cron = CronExpression.parse(text.trim());
            Long fire = cron.nextFire(Calendar.getInstance());
            preview.setText(fire == null
                    ? getString(R.string.sync_schedule_never)
                    : getString(R.string.sync_schedule_next_fire,
                            fireFormat.format(new Date(fire))));
            saveButton.setEnabled(true);
        } catch (IllegalArgumentException e) {
            preview.setText(getString(R.string.sync_schedule_invalid_cron, e.getMessage()));
            saveButton.setEnabled(false);
        }
    }
}
