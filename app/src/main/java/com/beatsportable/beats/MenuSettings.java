package com.beatsportable.beats;

import android.os.Bundle;
import android.preference.*;
	
public class MenuSettings extends PreferenceActivity {
	@SuppressWarnings("deprecation")
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Tools.setContext(this);
		ToolsTracker.info("Opened settings");
		addPreferencesFromResource(R.xml.settings);
		Tools.applyInsets(this);
		this.setTitle(Tools.getString(R.string.MenuSettings_title));
	}

	@SuppressWarnings("deprecation")
	@Override
	protected void onResume() {
		super.onResume();
		Tools.setContext(this);
		// The sound delay screen changes this setting without this list knowing
		ListPreference offset = (ListPreference) findPreference(getString(R.string.manualOffset));
		if (offset != null) {
			offset.setValue(Tools.getSetting(R.string.manualOffset, R.string.manualOffsetDefault));
		}
	}
}