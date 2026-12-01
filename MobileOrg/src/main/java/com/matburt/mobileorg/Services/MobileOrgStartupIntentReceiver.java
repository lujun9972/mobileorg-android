package com.matburt.mobileorg.Services;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.util.Log;

import com.matburt.mobileorg.util.ReminderScheduler;

public class MobileOrgStartupIntentReceiver extends BroadcastReceiver {

	private SharedPreferences appSettings;

	private boolean shouldStartService(Context context) {
		this.appSettings = PreferenceManager
				.getDefaultSharedPreferences(context.getApplicationContext());
		return this.appSettings.getBoolean("doAutoSync", false);
	}

	@Override
	public void onReceive(Context context, Intent intent) {
		if (this.shouldStartService(context)) {
			SyncService.startAlarm(context);
		}

		// Sync Schedule: unconditional — scheduleNext/catchUpIfMissed check
		// KEY_ENABLED themselves. Re-arm after boot since alarms don't survive.
		try {
			com.matburt.mobileorg.util.SyncSchedule.scheduleNext(context);
			com.matburt.mobileorg.util.SyncSchedule.catchUpIfMissed(context);
		} catch (Exception e) {
			Log.w("MobileOrg", "Failed to arm sync schedule on boot: " + e.getMessage());
		}

		Intent calIntent = new Intent(context, CalendarSyncService.class);
		calIntent.putExtra(CalendarSyncService.FILELIST, new String[] {});
		context.startService(calIntent);

		// Re-register reminder alarms after boot
		try {
			ContentResolver resolver = context.getContentResolver();
			ReminderScheduler.rescheduleAll(resolver, context);
			ReminderScheduler.scheduleDailyOverview(context);
		} catch (Exception e) {
			Log.w("MobileOrg", "Failed to re-register reminders on boot: " + e.getMessage());
		}
	}
}