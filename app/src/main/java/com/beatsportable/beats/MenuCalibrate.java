package com.beatsportable.beats;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;

import android.app.Activity;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

/*
 * Sets "Music Offset" by tapping along to a click track.
 * The clicks go through MusicService like any song, so whatever delay the phone, speaker
 * or Bluetooth headphones add here is the same delay songs have.
 */
public class MenuCalibrate extends Activity {

	private static final int SAMPLE_RATE = 22050;
	private static final int BEAT_MS = 800;
	private static final int BEATS = 50;
	private static final int IGNORED_TAPS = 3; // finding the rhythm
	private static final int NEEDED_TAPS = 16;
	// A tap this long before a click still belongs to it; anything earlier belongs to the
	// click before. Delays are mostly positive, so leave more room on that side.
	private static final int EARLIEST_MS = -200;
	private static final int UNEVEN_MS = 35;

	private MusicService mp;
	private final ArrayList<Integer> taps = new ArrayList<Integer>();
	private int tapCount;
	private boolean running = false;
	private int result;
	private boolean hasResult = false;
	private long lastTap = 0;

	private TextView tapArea, status;
	private Button save, reset;
	private final Handler handler = new Handler();
	private final Runnable checkEnd = new Runnable() {
		public void run() {
			if (!running) return;
			if (mp.isPlaying()) {
				handler.postDelayed(this, 300);
			} else {
				stop();
				status.setText(R.string.Port_delay_too_few);
			}
		}
	};

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Tools.setContext(this);
		setVolumeControlStream(AudioManager.STREAM_MUSIC);
		getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		setTitle(R.string.Port_delay_title);
		setContentView(R.layout.calibrate);
		Tools.applyInsets(this);

		tapArea = (TextView) findViewById(R.id.delay_tap);
		status = (TextView) findViewById(R.id.delay_status);
		save = (Button) findViewById(R.id.delay_save);
		reset = (Button) findViewById(R.id.delay_reset);

		tapArea.setOnTouchListener(new View.OnTouchListener() {
			private boolean tapping = false; // this touch began as a tap on the beat
			public boolean onTouch(View v, MotionEvent e) {
				int action = e.getActionMasked();
				if (action == MotionEvent.ACTION_DOWN) {
					tapping = running;
					if (tapping) {
						v.setPressed(true);
						tap(); // on touch, not on release
					}
					return tapping;
				}
				if (tapping && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
					v.setPressed(false);
				}
				return tapping;
			}
		});
		tapArea.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				if (running) tap(); // keyboard or remote
				else if (SystemClock.elapsedRealtime() - lastTap > 1200) start();
				else lastTap = SystemClock.elapsedRealtime(); // still tapping along, keep the result
			}
		});
		save.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				Tools.putSetting(R.string.manualOffset, Integer.toString(result));
				Tools.toast(getString(R.string.Port_delay_saved, result));
				finish();
			}
		});
		reset.setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				hasResult = false;
				stop();
				Tools.putSetting(R.string.manualOffset, "0");
				showIdle();
			}
		});
		showIdle();
	}

	private int savedOffset() {
		return Integer.valueOf(Tools.getSetting(R.string.manualOffset, R.string.manualOffsetDefault));
	}

	private void showIdle() {
		tapArea.setText(R.string.Port_delay_start);
		status.setText(getString(R.string.Port_delay_current, savedOffset()));
		save.setEnabled(false);
	}

	private void start() {
		AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
		if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
			status.setText(R.string.Port_delay_volume);
			return;
		}
		File clicks = new File(getCacheDir(), "clicks.wav");
		try {
			writeClicks(clicks);
		} catch (Exception e) {
			ToolsTracker.error("MenuCalibrate.start", e, clicks.getPath());
			status.setText(e.getMessage());
			return;
		}
		taps.clear();
		tapCount = 0;
		hasResult = false;
		save.setEnabled(false);
		mp = new MusicService(clicks.getPath());
		mp.startPlaying();
		running = true;
		tapArea.setText(R.string.Port_delay_tap);
		status.setText(getString(R.string.Port_delay_progress, 0, NEEDED_TAPS));
		handler.postDelayed(checkEnd, 1500);
	}

	private void stop() {
		running = false;
		handler.removeCallbacks(checkEnd);
		if (mp != null) {
			mp.onDestroy();
			mp = null;
		}
		tapArea.setText(hasResult ? R.string.Port_delay_again : R.string.Port_delay_start);
	}

	// How far after its click a tap at this music position came
	private static int tapDelay(int position) {
		int d = position % BEAT_MS;
		return (d >= BEAT_MS + EARLIEST_MS) ? d - BEAT_MS : d;
	}

	private static int median(ArrayList<Integer> values) {
		ArrayList<Integer> sorted = new ArrayList<Integer>(values);
		Collections.sort(sorted);
		int n = sorted.size();
		return (n % 2 == 1) ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2;
	}

	private void tap() {
		int position = mp.getCurrentPosition();
		tapCount++;
		if (tapCount <= IGNORED_TAPS) return;
		taps.add(tapDelay(position));
		if (taps.size() < NEEDED_TAPS) {
			status.setText(getString(R.string.Port_delay_progress, taps.size(), NEEDED_TAPS));
			return;
		}
		int delay = median(taps);
		ArrayList<Integer> distances = new ArrayList<Integer>();
		for (int t : taps) distances.add(Math.abs(t - delay));
		boolean uneven = median(distances) > UNEVEN_MS;
		result = -delay;
		hasResult = true;
		lastTap = SystemClock.elapsedRealtime();
		stop();
		save.setEnabled(true);
		ToolsTracker.info("Sound delay measured: " + delay + "ms from " + taps);
		status.setText(getString(
				uneven ? R.string.Port_delay_uneven : R.string.Port_delay_result,
				delay, result, savedOffset()));
	}

	@Override
	protected void onPause() {
		super.onPause();
		if (running) {
			stop();
			showIdle();
		}
	}

	// 16 bit mono WAV with a short click on every beat, the first one after one beat of silence
	private static void writeClicks(File file) throws Exception {
		short[] pcm = new short[(int)((long)SAMPLE_RATE * BEAT_MS * (BEATS + 1) / 1000)];
		int clickLength = SAMPLE_RATE * 25 / 1000;
		for (int beat = 1; beat <= BEATS; beat++) {
			int start = (int)((long)SAMPLE_RATE * BEAT_MS * beat / 1000);
			double frequency = (beat % 4 == 1) ? 1600 : 1100;
			for (int i = 0; i < clickLength && start + i < pcm.length; i++) {
				double fade = Math.exp(-5.0 * i / clickLength);
				pcm[start + i] = (short)(26000 * fade * Math.sin(2 * Math.PI * frequency * i / SAMPLE_RATE));
			}
		}
		int dataSize = pcm.length * 2;
		byte[] b = new byte[44 + dataSize];
		put(b, 0, "RIFF");
		put(b, 4, 36 + dataSize, 4);
		put(b, 8, "WAVEfmt ");
		put(b, 16, 16, 4); // format chunk size
		put(b, 20, 1, 2); // PCM
		put(b, 22, 1, 2); // mono
		put(b, 24, SAMPLE_RATE, 4);
		put(b, 28, SAMPLE_RATE * 2, 4); // bytes per second
		put(b, 32, 2, 2); // bytes per sample
		put(b, 34, 16, 2); // bits per sample
		put(b, 36, "data");
		put(b, 40, dataSize, 4);
		for (int i = 0; i < pcm.length; i++) put(b, 44 + i * 2, pcm[i], 2);
		OutputStream out = new FileOutputStream(file);
		try {
			out.write(b);
		} finally {
			out.close();
		}
	}

	private static void put(byte[] b, int at, String s) {
		for (int i = 0; i < s.length(); i++) b[at + i] = (byte)s.charAt(i);
	}

	private static void put(byte[] b, int at, int value, int bytes) {
		for (int i = 0; i < bytes; i++) b[at + i] = (byte)(value >> (8 * i));
	}
}
