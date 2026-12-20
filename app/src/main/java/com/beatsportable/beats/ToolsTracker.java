package com.beatsportable.beats;

import java.util.HashMap;

import android.util.Log;

/*
 * The original build reported usage events to Localytics.
 * The Android 14 port removes all analytics; these calls now only write to logcat.
 */
public class ToolsTracker {
	private static final String TAG = "Beats";
	
	// Called by Tools.setContext
	public static void setupTracker() {}
	
	// Called by MenuHome.onDestroy
	public static void stopTracking() {}
	
	public static void info(String event) {
		Log.i(TAG, "Info: " + event);
	}
	
	public static void error(String event, Throwable e, String value) {
		Log.e(TAG, "Error: " + event + " / " + (e == null ? "" : e.getMessage()) + " / " + value, e);
	}
	
	public static void data(String event, String attribute, String value) {
		Log.i(TAG, "Data: " + event + " / " + attribute + "=" + value);
	}
	
	public static void data(String event, HashMap<String,String> attributes) {
		Log.i(TAG, "Data: " + event + " / " + attributes);
	}
}
