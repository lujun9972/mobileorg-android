package com.matburt.mobileorg.Settings;

import android.app.AlarmManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.content.pm.PackageItemInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Bundle;
import android.preference.ListPreference;
import android.preference.Preference;
import android.text.TextUtils;
import android.widget.Toast;

import android.preference.PreferenceActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.os.LocaleListCompat;

import com.matburt.mobileorg.OrgData.OrgNodeRepository;
import com.matburt.mobileorg.OrgData.OrgFileRepository;
import com.matburt.mobileorg.R;
import com.matburt.mobileorg.Services.CalendarSyncService;
import com.matburt.mobileorg.Services.CalendarWrapper;
import com.matburt.mobileorg.Synchronizers.Synchronizer;
import com.matburt.mobileorg.Settings.Synchronizers.SDCardSettingsActivity;
import com.matburt.mobileorg.Settings.Synchronizers.ScpSettingsActivity;
import com.matburt.mobileorg.Settings.Synchronizers.WebDAVSettingsActivity;
import com.matburt.mobileorg.util.OrgUtils;
import com.matburt.mobileorg.util.SyncConfigHelper;
import com.matburt.mobileorg.util.SyncSchedule;

import java.util.ArrayList;
import java.util.List;

@SuppressWarnings("deprecation")
public class SettingsActivity extends PreferenceActivity implements
		SharedPreferences.OnSharedPreferenceChangeListener {
	public static final String KEY_SYNC_SOURCE = "syncSource";
	public static final String KEY_APP_LANGUAGE = "app_language";

	private String KEY_AUTO_SYNC_INTERVAL;
	private String KEY_VIEW_RECURSION_MAX;
	private String KEY_DEFAULT_TODO;
	private String KEY_CALENDAR_NAME;
	private String KEY_CALENDAR_REMINDER_INTERVAL;
	private String KEY_THEME;
	private String KEY_FONT_SIZE;
	private String KEY_QUICK_TODOS;
	private String KEY_SCHEDULE_ENABLED;
	private String KEY_SCHEDULE_EXACT;
	private String KEY_SCHEDULE_CATCHUP;
	private String KEY_SCHEDULE_RULES;


	private SharedPreferences appSettings;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		OrgUtils.setTheme(this);
		super.onCreate(savedInstanceState);

		addPreferencesFromResource(R.xml.preferences);
		OrgUtils.applyCustomThemeWindow(this);

		init();
		syncLanguagePreference();
		populateSyncSources();
		populateTodoKeywords();
		populateCalendarNames();
		populateVersionName();
		findPreference("clearDB").setOnPreferenceClickListener(onClearDBClick);
		findPreference("exportSyncConfig").setOnPreferenceClickListener(onExportSyncConfigClick);
		findPreference("importSyncConfig").setOnPreferenceClickListener(onImportSyncConfigClick);
	}

	private void init() {
		this.appSettings = getPreferenceScreen().getSharedPreferences();

		this.KEY_AUTO_SYNC_INTERVAL = getString(R.string.key_autoSyncInterval);
		this.KEY_VIEW_RECURSION_MAX = getString(R.string.key_viewRecursionMax);
		this.KEY_DEFAULT_TODO = getString(R.string.key_defaultTodo);
		this.KEY_CALENDAR_NAME = getString(R.string.key_calendarName);
		this.KEY_CALENDAR_REMINDER_INTERVAL = getString(R.string.key_calendarReminderInterval);
		this.KEY_THEME = getString(R.string.key_theme);
		this.KEY_FONT_SIZE = getString(R.string.key_fontSize);
		this.KEY_QUICK_TODOS = getString(R.string.key_quick_todos);
		this.KEY_SCHEDULE_ENABLED = getString(R.string.key_syncScheduleEnabled);
		this.KEY_SCHEDULE_EXACT = getString(R.string.key_syncScheduleExact);
		this.KEY_SCHEDULE_CATCHUP = getString(R.string.key_syncScheduleCatchUpWindow);
		this.KEY_SCHEDULE_RULES = getString(R.string.key_syncScheduleRules);

		initSettings();
	}

	private void initSettings() {
		updatePreferenceSummary(KEY_SYNC_SOURCE);
		updatePreferenceSummary(KEY_AUTO_SYNC_INTERVAL);
		updatePreferenceSummary(KEY_VIEW_RECURSION_MAX);
		updatePreferenceSummary(KEY_DEFAULT_TODO);
		updatePreferenceSummary(KEY_CALENDAR_NAME);
		updatePreferenceSummary(KEY_CALENDAR_REMINDER_INTERVAL);
		updatePreferenceSummary(KEY_THEME);
		updatePreferenceSummary(KEY_FONT_SIZE);
		updatePreferenceSummary(KEY_QUICK_TODOS);
		updatePreferenceSummary(KEY_SCHEDULE_CATCHUP);
	}


	@Override
	public void onSharedPreferenceChanged(SharedPreferences sharedPreferences,
			String key) {
		if (key.equals(KEY_APP_LANGUAGE)) {
			applyAppLanguage(appSettings.getString(key, "system"));
			return; // 语言切换触发 recreate，无需更新 summary
		}
		updatePreferenceSummary(key);

		// Sync Schedule: re-arm the alarm chain on any schedule change, and
		// guide to the exact-alarm permission when "Exact timing" is enabled.
		if (key.equals(KEY_SCHEDULE_ENABLED) || key.equals(KEY_SCHEDULE_EXACT)
				|| key.equals(KEY_SCHEDULE_CATCHUP) || key.equals(KEY_SCHEDULE_RULES)) {
			SyncSchedule.scheduleNext(this);
			if (key.equals(KEY_SCHEDULE_EXACT)
					&& appSettings.getBoolean(KEY_SCHEDULE_EXACT, false)
					&& Build.VERSION.SDK_INT >= 31) {
				// canScheduleExactAlarms() needs the API 31 guard first.
				AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
				if (am != null && !am.canScheduleExactAlarms()) {
					Toast.makeText(this,
							R.string.preference_syncSchedule_exact_summary,
							Toast.LENGTH_LONG).show();
					startActivity(new Intent(
							android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
							Uri.parse("package:" + getPackageName())));
				}
			}
		}
	}

	@Override
	public void onResume() {
		super.onResume();
		this.appSettings.registerOnSharedPreferenceChangeListener(this);
	}

	@Override
	public void onPause() {
		this.appSettings.unregisterOnSharedPreferenceChangeListener(this);
		super.onPause();
	}

	private void syncLanguagePreference() {
		ListPreference langPref = (ListPreference) findPreference(KEY_APP_LANGUAGE);
		if (langPref == null) return;
		LocaleListCompat current = AppCompatDelegate.getApplicationLocales();
		String value = "system";
		if (!current.isEmpty()) {
			String tag = current.toLanguageTags();
			if (tag.startsWith("zh")) value = "zh";
			else if (tag.startsWith("en")) value = "en";
		}
		langPref.setValue(value);
	}

	private void applyAppLanguage(String value) {
		LocaleListCompat locales;
		if ("zh".equals(value))
			locales = LocaleListCompat.forLanguageTags("zh");
		else if ("en".equals(value))
			locales = LocaleListCompat.forLanguageTags("en");
		else
			locales = LocaleListCompat.getEmptyLocaleList();
		AppCompatDelegate.setApplicationLocales(locales);
		// AppCompat only auto-recreates AppCompatActivity; this activity is a
		// framework PreferenceActivity, so recreate it ourselves on API < 33.
		// On API 33+ the framework recreates every activity and our manual
		// call is a harmless no-op after that.
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU)
			recreate();
	}

	@Override
	protected void attachBaseContext(Context newBase) {
		super.attachBaseContext(OrgUtils.wrapForAppLocales(newBase));
	}


	private void updatePreferenceSummary(String key) {
		if (key == null)
			return;

		Preference pref = findPreference(key);
		if (pref == null)
			return;

		String summary = null;

		if (key.equals(KEY_SYNC_SOURCE)) {
			String value = appSettings.getString(key, "");
			summary = OrgUtils.lookUpValueFromArray(this, R.array.fileSources,
					R.array.fileSourcesVals, value);
		} else if (key.equals(KEY_AUTO_SYNC_INTERVAL)) {
			String value = appSettings.getString(key, "");
			summary = OrgUtils.lookUpValueFromArray(this,
					R.array.syncIntervals, R.array.syncIntervalsVals, value);
		} else if (key.equals(KEY_VIEW_RECURSION_MAX)) {
			String value = appSettings.getString(key, "");
			summary = OrgUtils.lookUpValueFromArray(this,
					R.array.viewRecursionLevels,
					R.array.viewRecursionLevelsVals, value);
		} else if (key.equals(KEY_DEFAULT_TODO)) {
			summary = appSettings.getString(key, "");
		} else if (key.equals(KEY_CALENDAR_NAME)) {
			summary = appSettings.getString(key, "");
		} else if (key.equals(KEY_CALENDAR_REMINDER_INTERVAL)) {
			summary = appSettings.getString(key, "");
		} else if (key.equals(KEY_THEME)) {
			String value = appSettings.getString(key, "");
			summary = OrgUtils.lookUpValueFromArray(this, R.array.themesEntries,
					R.array.themes, value);
		} else if (key.equals(KEY_FONT_SIZE)) {
			summary = appSettings.getString(key, "");
		} else if (key.equals(KEY_QUICK_TODOS)) {
			summary = appSettings.getString(key, "");
		} else if (key.equals(KEY_SCHEDULE_CATCHUP)) {
			String value = appSettings.getString(key, "");
			summary = OrgUtils.lookUpValueFromArray(this,
					R.array.syncScheduleCatchUpWindows,
					R.array.syncScheduleCatchUpWindowsVals, value);
		}

		if (!TextUtils.isEmpty(summary))
			pref.setSummary(summary);
	}

	private void populateVersionName() {
		Preference version = findPreference(getResources().getString(R.string.key_version));
		try {
			String versionName = getPackageManager().getPackageInfo(getPackageName(),0).versionName;
			version.setSummary(versionName);
		} catch (PackageManager.NameNotFoundException e) {
		}
	}

	private static final int REQUEST_EXPORT_CONFIG = 2001;
	private static final int REQUEST_IMPORT_CONFIG = 2002;

	private static final int REQUEST_CALENDAR_PERMISSION = 1001;

	private void populateCalendarNames() {
		// Only touch calendar lists when the user actually enabled calendar
		// sync — never prompt the whole settings page for an unused feature.
		if (!appSettings.getBoolean("calendarEnabled", false))
			return;
		// Check calendar permission first
		if (ContextCompat.checkSelfPermission(this, "android.permission.READ_CALENDAR")
				!= PackageManager.PERMISSION_GRANTED) {
			// Ask at most once per install. Without this memory every settings
			// rebuild (re-entry, language-switch recreate) would re-prompt a
			// user who already declined.
			if (appSettings.getBoolean("calendarPermissionPromptShown", false))
				return;
			appSettings.edit().putBoolean("calendarPermissionPromptShown", true).apply();
			ActivityCompat.requestPermissions(this,
					new String[]{"android.permission.READ_CALENDAR", "android.permission.WRITE_CALENDAR"},
					REQUEST_CALENDAR_PERMISSION);
			return;
		}
		// Permission already granted — forget the "prompt shown" memory, so
		// that if the permission is ever revoked later, asking again is
		// legitimate instead of silently suppressed by the stale flag.
		appSettings.edit().remove("calendarPermissionPromptShown").apply();
		try {
			ListPreference calendarName = (ListPreference) findPreference(KEY_CALENDAR_NAME);
			if (calendarName == null) return;

			CharSequence[] calendars = CalendarWrapper
					.getCalendars(getApplicationContext());

			calendarName.setEntries(calendars);
			calendarName.setEntryValues(calendars);
		} catch (Exception e) {
			// Don't crash because of anything in calendar
		}
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
		if (requestCode == REQUEST_CALENDAR_PERMISSION) {
			if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
				populateCalendarNames();
			}
		}
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		if (resultCode != RESULT_OK || data == null) return;

		Uri uri = data.getData();
		if (uri == null) return;

		if (requestCode == REQUEST_EXPORT_CONFIG) {
			String error = SyncConfigHelper.exportConfig(this, uri);
			if (error != null) {
				Toast.makeText(this,
						getString(R.string.sync_config_export_failed, error),
						Toast.LENGTH_LONG).show();
			} else {
				Toast.makeText(this,
						R.string.sync_config_export_success,
						Toast.LENGTH_LONG).show();
			}
		} else if (requestCode == REQUEST_IMPORT_CONFIG) {
			String error = SyncConfigHelper.importConfig(this, uri);
			if (error != null) {
				Toast.makeText(this,
						getString(R.string.sync_config_import_failed, error),
						Toast.LENGTH_LONG).show();
			} else {
				Toast.makeText(this,
						R.string.sync_config_import_success,
						Toast.LENGTH_LONG).show();
				// Refresh summaries to reflect imported values
				initSettings();
				// Imported config may change the schedule; re-arm as fallback
				// (changing a preference in-app would also do this).
				SyncSchedule.scheduleNext(this);
			}
		}
	}

	private void populateTodoKeywords() {
		ListPreference defaultTodo = (ListPreference) findPreference(KEY_DEFAULT_TODO);
		if (defaultTodo == null) return;

		ArrayList<String> todoList = new OrgFileRepository(getContentResolver()).getTodos();;

		CharSequence[] todos = new CharSequence[todoList.size() + 1];
		int i = 0;
		for (String todo : todoList) {
			todos[i] = todo;
			i++;
		}

		todos[i] = "";

		defaultTodo.setEntries(todos);
		defaultTodo.setEntryValues(todos);
	}

	private void populateSyncSources() {
		List<PackageItemInfo> synchronizers = getSynchronizerPlugins(this);

		ListPreference syncSource = (ListPreference) findPreference(KEY_SYNC_SOURCE);

		// save the items for built-in synchronizer originally
		// retrieved from xml resources
		CharSequence[] entries = new CharSequence[synchronizers.size()
		                                          + syncSource.getEntries().length];
		CharSequence[] values = new CharSequence[synchronizers.size()
		                                         + syncSource.getEntryValues().length];
		System.arraycopy(syncSource.getEntries(), 0, entries, 0,
				syncSource.getEntries().length);
		System.arraycopy(syncSource.getEntryValues(), 0, values, 0,
				syncSource.getEntryValues().length);

		// populate the sync source list and prepare Intents for
		// discovered synchronizers
		int offset = syncSource.getEntries().length;
		for (PackageItemInfo info : synchronizers) {
			entries[offset] = info.nonLocalizedLabel;
			values[offset] = info.packageName;
			Intent syncIntent = new Intent(this, SettingsActivity.class);
			SynchronizerPreferences.syncIntents.put(info.packageName,
					syncIntent);
			offset++;
		}

		// fill in the Intents for built-in synchronizers
		Intent synchroIntent = new Intent(getApplicationContext(),
				WebDAVSettingsActivity.class);
		SynchronizerPreferences.syncIntents.put("webdav", synchroIntent);

		synchroIntent = new Intent(getApplicationContext(),
				SDCardSettingsActivity.class);
		SynchronizerPreferences.syncIntents.put("sdcard", synchroIntent);

		synchroIntent = new Intent(getApplicationContext(),
				ScpSettingsActivity.class);
		SynchronizerPreferences.syncIntents.put("scp", synchroIntent);

		// populate the sync source list with updated data
		syncSource.setEntries(entries);
		syncSource.setEntryValues(values);
	}

	private static final String SYNCHRONIZER_PLUGIN_ACTION = "com.matburt.mobileorg.SYNCHRONIZE";
	public static final int SYNCHRONIZER_PREFERENCES = 10;

	private static List<PackageItemInfo> getSynchronizerPlugins(Context context) {
		Intent discoverSynchro = new Intent(SYNCHRONIZER_PLUGIN_ACTION);
		List<ResolveInfo> packages = context.getPackageManager()
				.queryIntentActivities(discoverSynchro, 0);

		ArrayList<PackageItemInfo> out = new ArrayList<PackageItemInfo>();

		for (ResolveInfo info : packages)
			out.add(info.activityInfo);

		return out;
	}


	private Preference.OnPreferenceClickListener onClearDBClick = new Preference.OnPreferenceClickListener() {
		@Override
		public boolean onPreferenceClick(Preference preference) {
			new AlertDialog.Builder(SettingsActivity.this)
					.setIcon(android.R.drawable.ic_dialog_alert)
					.setTitle(R.string.preference_clear_db_dialog_title)
					.setMessage(R.string.preference_clear_db_dialog_message)
					.setPositiveButton(R.string.yes,
							new DialogInterface.OnClickListener() {

								@Override
								public void onClick(DialogInterface dialog,
										int which) {
									new OrgNodeRepository(getContentResolver())
											.clearDB();
									Synchronizer.announceSyncDone(getApplicationContext());

									Intent clearCalDBIntent = new Intent(getBaseContext(), CalendarSyncService.class);
									clearCalDBIntent.putExtra(CalendarSyncService.CLEARDB, true);
									startService(clearCalDBIntent);
								}

							}).setNegativeButton(R.string.no, null).show();
			return false;
		}
	};

	private Preference.OnPreferenceClickListener onExportSyncConfigClick = new Preference.OnPreferenceClickListener() {
		@Override
		public boolean onPreferenceClick(Preference preference) {
			Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
			intent.addCategory(Intent.CATEGORY_OPENABLE);
			intent.setType(SyncConfigHelper.EXPORT_MIME);
			intent.putExtra(Intent.EXTRA_TITLE, SyncConfigHelper.DEFAULT_FILENAME);
			startActivityForResult(intent, REQUEST_EXPORT_CONFIG);
			return false;
		}
	};

	private Preference.OnPreferenceClickListener onImportSyncConfigClick = new Preference.OnPreferenceClickListener() {
		@Override
		public boolean onPreferenceClick(Preference preference) {
			Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
			intent.addCategory(Intent.CATEGORY_OPENABLE);
			// Older Android MimeTypeMap doesn't map ".json" → file MIME unknown
			// → greyed out in SAF picker. Accept any file; wrong picks fail
			// JSON parsing with an error toast in importConfig().
			intent.setType("*/*");
			startActivityForResult(intent, REQUEST_IMPORT_CONFIG);
			return false;
		}
	};
}
