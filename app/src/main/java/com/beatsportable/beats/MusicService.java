package com.beatsportable.beats;

import android.media.MediaPlayer;

public class MusicService {
	
	// Port: the normal player. p is the original one, used when t can't play a file or is turned off
	private MusicTrackPlayer t;
	private MediaPlayer p;
	private String musicFilePath;
	
	private int pauseTime;
	private boolean isStarted;
	
	private void setupMusicPlayer() {
		try {
			if (musicFilePath != null && musicFilePath.length() < 2) {
				throw new Exception(
						Tools.getString(R.string.MusicService_invalid_path) + 
						musicFilePath
						);
			}
			if (p == null && Tools.getBooleanSetting(R.string.preciseMusic, R.string.preciseMusicDefault)) {
				t = new MusicTrackPlayer(musicFilePath);
				if (t.prepare()) return;
				t.release();
				t = null;
			}
			if (p == null)
				p = new MediaPlayer();
			p.setDataSource(musicFilePath);
			p.setLooping(false);
			p.prepare();
		} catch (Exception e) {
			ToolsTracker.error("MusicService.setupMusicPlayer", e, musicFilePath);
			Tools.toast(
					Tools.getString(R.string.MusicService_unable_create_service) +
					Tools.getString(R.string.Tools_error_msg) +
					e.getMessage() + 
					Tools.getString(R.string.Tools_notify_msg)
					);
			p = null;
		} 
	}
	
	public MusicService(String musicFilePath) {
		this.musicFilePath = musicFilePath;
		this.isStarted = false;
		setupMusicPlayer();
	}
	
	public int getCurrentPosition() {
		if (t != null) return t.getCurrentPosition();
		if (p != null) {
			return p.getCurrentPosition();
		} else {
			return 0;
		}
	}
	
	public boolean isPlaying() {
		if (t != null) return t.isPlaying();
		return p != null && p.isPlaying();
	}
	
	public boolean isStarted() {
		return (t != null || p != null) && isStarted;
	}
	
	private void startPlaying(boolean firstAttempt) {
		if (t != null) {
			t.start();
			isStarted = true;
			return;
		}
		try {
			if (p == null)
				throw new IllegalStateException(
						Tools.getString(R.string.MusicService_not_initialized)
						);
			p.seekTo(0);
			p.start();
			isStarted = true;
		} catch (IllegalStateException e) {
			ToolsTracker.error("MusicService.startPlaying", e, musicFilePath);
			Tools.toast(
					Tools.getString(R.string.MusicService_unable_start_playback) +
					Tools.getString(R.string.Tools_error_msg) +
					e.getMessage() + 
					Tools.getString(R.string.Tools_notify_msg)
					);
			setupMusicPlayer();
			if (firstAttempt)
				startPlaying(false); // Try max twice
		}
	}
	public void startPlaying() {
		startPlaying(true);
	}
	
	public void pausePlaying() {
		if (t != null) {
			t.pause();
			return;
		}
		try {
			if (p == null)
				throw new IllegalStateException(
						Tools.getString(R.string.MusicService_not_initialized)
						);
			if (p.isPlaying()) {
				p.pause();
				pauseTime = p.getCurrentPosition();
			}
		} catch (IllegalStateException e) {
			ToolsTracker.error("MusicService.pausePlaying", e, musicFilePath);
			Tools.toast(
					Tools.getString(R.string.MusicService_unable_pause_playback) +
					Tools.getString(R.string.Tools_error_msg) +
					e.getMessage() + 
					Tools.getString(R.string.Tools_notify_msg)
					);
		}
	}
	
	public void resumePlaying() {
		if (t != null) {
			if (isStarted) t.start();
			return;
		}
		try {
			if (p == null)
				throw new IllegalStateException(
						Tools.getString(R.string.MusicService_not_initialized)
						);
			if (this.isStarted) {
				if (pauseTime > 20) // Delay 20ms
					p.seekTo(pauseTime - 20);
				p.start();
			}
		} catch (IllegalStateException e) {
			ToolsTracker.error("MusicService.resumePlaying", e, musicFilePath);
			Tools.toast(
					Tools.getString(R.string.MusicService_unable_resume_playback) +
					Tools.getString(R.string.Tools_error_msg) +
					e.getMessage() + 
					Tools.getString(R.string.Tools_notify_msg)
					);
		}
	}
	
	public void onDestroy() {
		if (t != null) {
			t.release();
			t = null;
		}
		if (p != null) {
			try {
				p.stop();
				p.release();
				p = null;
			} catch (IllegalStateException e) {
				ToolsTracker.error("MusicService.onDestroy", e, musicFilePath);
				Tools.toast(
						Tools.getString(R.string.MusicService_unable_stop_playback) +
						Tools.getString(R.string.Tools_error_msg) +
						e.getMessage() + 
						Tools.getString(R.string.Tools_notify_msg)
						);
			}
		}
	}
	
}
