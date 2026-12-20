package com.beatsportable.beats;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

/*
 * Plays one music file by decoding it into an AudioTrack.
 *
 * Compared to MediaPlayer:
 * - the position comes from the audio output's own timestamps, so it says what is
 *   being heard now rather than what was handed to the player
 * - pausing stops the output in place and resuming continues from the same sample,
 *   with no seek (seeking in an MP3 is inexact and can shift the music)
 *
 * MusicService falls back to MediaPlayer when a file can't be played this way.
 */
class MusicTrackPlayer {
	
	private static final int PREPARE_TIMEOUT_MS = 3000;
	private static final int DEQUEUE_TIMEOUT_US = 5000;
	private static final int BUFFER_MS = 300;
	
	private final String path;
	private final CountDownLatch prepared = new CountDownLatch(1);
	private final AudioTimestamp timestamp = new AudioTimestamp();
	private Thread worker;
	
	private volatile AudioTrack track;
	private volatile boolean stopped = false;
	private volatile boolean failed = false;
	private volatile boolean decodeDone = false;
	private volatile long contentBytes = 0;
	private volatile long firstSampleUs = -1;
	private int rate;
	private int frameSize;
	private int bufferBytes;
	
	private boolean playing = false;
	private long playStartNano = 0;
	private long frozenFrames = 0; // position while paused
	// Frames between what the mixer has taken and what is heard. Only used for the short
	// time after play() in which the output has no timestamp yet.
	private long latencyFrames = -1;
	private static volatile int lastLatencyMs = 60;
	
	MusicTrackPlayer(String path) {
		this.path = path;
	}
	
	// Opens the file and fills the output buffer. False if this file can't be played here.
	boolean prepare() {
		worker = new Thread("MusicTrackPlayer") {
			public void run() {
				android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
				decode();
			}
		};
		worker.start();
		try {
			if (!prepared.await(PREPARE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) failed = true;
		} catch (InterruptedException e) {
			failed = true;
		}
		return !failed && track != null;
	}
	
	synchronized void start() {
		if (track == null || playing) return;
		playStartNano = System.nanoTime();
		track.play();
		playing = true;
	}
	
	synchronized void pause() {
		if (track == null || !playing) return;
		frozenFrames = currentFrames();
		track.pause();
		playing = false;
	}
	
	synchronized boolean isPlaying() {
		return track != null && playing && !(decodeDone && currentFrames() >= contentFrames());
	}
	
	// What is being heard now, in ms from the start of the file
	synchronized int getCurrentPosition() {
		if (track == null) return 0;
		long frames = playing ? currentFrames() : frozenFrames;
		long startUs = Math.max(0, firstSampleUs);
		return (int)((startUs + frames * 1000000L / rate) / 1000L);
	}
	
	private long contentFrames() {
		return contentBytes / frameSize;
	}
	
	private long currentFrames() {
		long now = System.nanoTime();
		long head = track.getPlaybackHeadPosition() & 0xffffffffL;
		long frames;
		// A timestamp taken before the last play() would count the pause as playing time
		if (track.getTimestamp(timestamp) && timestamp.framePosition > 0 && timestamp.nanoTime > playStartNano) {
			frames = timestamp.framePosition + (now - timestamp.nanoTime) * rate / 1000000000L;
			latencyFrames = Math.max(0, head - frames);
			lastLatencyMs = (int)(latencyFrames * 1000 / rate);
		} else {
			long latency = latencyFrames >= 0 ? latencyFrames : (long)lastLatencyMs * rate / 1000;
			frames = Math.max(frozenFrames, head - latency);
		}
		return Math.max(0, Math.min(frames, contentFrames()));
	}
	
	void release() {
		stopped = true;
		if (worker != null) {
			try {
				worker.join(1000);
			} catch (InterruptedException e) {}
		}
		synchronized (this) {
			playing = false;
			if (track != null) {
				track.release();
				track = null;
			}
		}
	}
	
	private void createTrack(MediaFormat format) throws Exception {
		rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
		int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
		if (channels < 1 || channels > 2) throw new Exception("Unsupported channel count " + channels);
		if (format.containsKey("pcm-encoding") &&
			format.getInteger("pcm-encoding") != AudioFormat.ENCODING_PCM_16BIT) {
			throw new Exception("Unsupported sample format");
		}
		int mask = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
		frameSize = channels * 2;
		int min = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT);
		if (min <= 0) throw new Exception("Unsupported sample rate " + rate);
		bufferBytes = Math.max(min * 2, rate * BUFFER_MS / 1000 * frameSize);
		AudioTrack t = new AudioTrack(
				new AudioAttributes.Builder()
					.setUsage(AudioAttributes.USAGE_GAME)
					.setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
					.build(),
				new AudioFormat.Builder()
					.setSampleRate(rate)
					.setChannelMask(mask)
					.setEncoding(AudioFormat.ENCODING_PCM_16BIT)
					.build(),
				bufferBytes, AudioTrack.MODE_STREAM, android.media.AudioManager.AUDIO_SESSION_ID_GENERATE);
		if (t.getState() != AudioTrack.STATE_INITIALIZED) {
			t.release();
			throw new Exception("AudioTrack not initialized");
		}
		track = t;
	}
	
	// Non-blocking, so that a paused track never keeps this thread from being stopped
	private void write(ByteBuffer data, boolean content) throws Exception {
		while (data.hasRemaining() && !stopped) {
			int n = track.write(data, data.remaining(), AudioTrack.WRITE_NON_BLOCKING);
			if (n < 0) throw new Exception("AudioTrack.write error " + n);
			if (content) contentBytes += n;
			if (n == 0) {
				prepared.countDown(); // buffer is full, ready to play
				Thread.sleep(5);
			}
		}
	}
	
	private void decode() {
		MediaExtractor extractor = new MediaExtractor();
		MediaCodec codec = null;
		try {
			extractor.setDataSource(path);
			MediaFormat format = null;
			for (int i = 0; i < extractor.getTrackCount(); i++) {
				MediaFormat f = extractor.getTrackFormat(i);
				String mime = f.getString(MediaFormat.KEY_MIME);
				if (mime != null && mime.startsWith("audio/")) {
					extractor.selectTrack(i);
					format = f;
					break;
				}
			}
			if (format == null) throw new Exception("No audio track");
			codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
			codec.configure(format, null, null, 0);
			codec.start();
			
			MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
			boolean inputDone = false;
			boolean outputDone = false;
			while (!outputDone && !stopped) {
				if (!inputDone) {
					int in = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US);
					if (in >= 0) {
						int size = extractor.readSampleData(codec.getInputBuffer(in), 0);
						if (size < 0) {
							codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
							inputDone = true;
						} else {
							codec.queueInputBuffer(in, 0, size, extractor.getSampleTime(), 0);
							extractor.advance();
						}
					}
				}
				int out = codec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US);
				if (out >= 0) {
					if (info.size > 0) {
						if (track == null) createTrack(codec.getOutputFormat());
						if (firstSampleUs < 0) firstSampleUs = Math.max(0, info.presentationTimeUs);
						ByteBuffer data = codec.getOutputBuffer(out);
						data.position(info.offset);
						data.limit(info.offset + info.size);
						write(data, true);
					}
					codec.releaseOutputBuffer(out, false);
					outputDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
				}
			}
			if (track == null && !stopped) throw new Exception("No audio decoded");
			decodeDone = true;
			if (!stopped) {
				// Silence behind the music: very short files would otherwise never fill
				// the buffer enough to start, and the last notes would be cut
				write(ByteBuffer.allocateDirect(bufferBytes).order(ByteOrder.nativeOrder()), false);
			}
		} catch (Exception e) {
			if (!stopped) ToolsTracker.error("MusicTrackPlayer.decode", e, path);
			if (prepared.getCount() > 0) failed = true;
			decodeDone = true;
		} finally {
			prepared.countDown();
			if (codec != null) {
				try { codec.stop(); } catch (Exception e) {}
				codec.release();
			}
			extractor.release();
		}
	}
}
