package com.matburt.mobileorg.test.Gui.Settings;

import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.Espresso;
import androidx.test.espresso.action.ViewActions;
import androidx.test.espresso.assertion.ViewAssertions;
import androidx.test.espresso.matcher.RootMatchers;
import androidx.test.espresso.matcher.ViewMatchers;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.matburt.mobileorg.Gui.Settings.SyncScheduleActivity;
import com.matburt.mobileorg.R;

import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withId;

/**
 * Save-button enablement of the rule edit dialog must be mode-dependent:
 * in time-point mode it is enabled as soon as the dialog opens (weekday
 * validation happens on click); in cron mode it follows the expression's
 * validity. Regression for the bug where the dialog opened with Save
 * permanently grey because cron validation of the empty text ran in time
 * mode and picking a time touches no text.
 */
@RunWith(AndroidJUnit4.class)
public class SyncScheduleActivityTest {

	@Test
	public void addDialogSaveEnabledOnOpenInTimeMode() {
		try (ActivityScenario<SyncScheduleActivity> scenario =
				     ActivityScenario.launch(SyncScheduleActivity.class)) {
			Espresso.onView(withId(R.id.sync_schedule_add))
					.perform(ViewActions.click());
			Espresso.onView(withId(android.R.id.button1))
					.inRoot(RootMatchers.isDialog())
					.check(ViewAssertions.matches(isEnabled()));
		}
	}

	@Test
	public void cronModeSaveFollowsExpressionValidity() {
		try (ActivityScenario<SyncScheduleActivity> scenario =
				     ActivityScenario.launch(SyncScheduleActivity.class)) {
			Espresso.onView(withId(R.id.sync_schedule_add))
					.perform(ViewActions.click());
			// Switching to cron prefills the equivalent expression -> enabled.
			Espresso.onView(withId(R.id.mode_cron))
					.inRoot(RootMatchers.isDialog())
					.perform(ViewActions.click());
			Espresso.onView(withId(android.R.id.button1))
					.inRoot(RootMatchers.isDialog())
					.check(ViewAssertions.matches(isEnabled()));
			// Empty expression -> disabled; valid one -> enabled again.
			Espresso.onView(withId(R.id.cron_input))
					.inRoot(RootMatchers.isDialog())
					.perform(ViewActions.clearText());
			Espresso.onView(withId(android.R.id.button1))
					.inRoot(RootMatchers.isDialog())
					.check(ViewAssertions.matches(
							ViewMatchers.isNotEnabled()));
			Espresso.onView(withId(R.id.cron_input))
					.inRoot(RootMatchers.isDialog())
					.perform(ViewActions.typeText("30 17 * * 1-5"));
			Espresso.onView(withId(android.R.id.button1))
					.inRoot(RootMatchers.isDialog())
					.check(ViewAssertions.matches(isEnabled()));
		}
	}
}
