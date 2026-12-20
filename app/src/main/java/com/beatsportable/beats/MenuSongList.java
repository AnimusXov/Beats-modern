package com.beatsportable.beats;

import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.JSONArray;
import org.json.JSONObject;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.view.*;
import android.widget.*;

/*
 * Song list with pictures, search and best scores.
 * The original folder browser is still there behind the "Folders" button.
 */
public class MenuSongList extends Activity {
	
	private static final int BROWSE_FOLDERS = 1;
	private static final int MAX_DEPTH = 6;
	private static final int INDEX_VERSION = 1;
	
	private static class Song {
		String path, stamp, md5, title, artist, pack, image;
		int[] difficulties = new int[0]; // sorted by meter, like DataFile.notesData
		int[] meters = new int[0];
		String search;
		
		void updateSearch() {
			search = (title + " " + artist + " " + pack).toLowerCase(Locale.getDefault());
		}
		
		// The chart MenuStartGame would pick for this difficulty setting
		int chartFor(int difficulty) {
			for (int i = difficulties.length - 1; i >= 0; i--) {
				if (difficulties[i] <= difficulty) return i;
			}
			return 0;
		}
	}
	
	private final ArrayList<Song> songs = new ArrayList<Song>();
	private final ArrayList<Song> shown = new ArrayList<Song>();
	private Map<String, Integer> scores = new HashMap<String, Integer>();
	private int difficulty;
	private SongAdapter adapter;
	private ListView list;
	private TextView empty;
	private EditText search;
	private boolean positioned = false;
	private volatile int scanId = 0; // a newer scan or leaving the screen stops older ones
	
	private ExecutorService imageLoader;
	private final LruCache<String, Bitmap> images = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
		@Override
		protected int sizeOf(String key, Bitmap b) {
			return b.getByteCount();
		}
	};
	
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Tools.setContext(this);
		setTitle(R.string.Port_songs_title);
		setContentView(R.layout.song_list);
		Tools.applyInsets(this, true);
		imageLoader = Executors.newFixedThreadPool(2);
		
		list = (ListView) findViewById(R.id.songs_list);
		empty = (TextView) findViewById(R.id.songs_empty);
		search = (EditText) findViewById(R.id.songs_search);
		adapter = new SongAdapter();
		list.setAdapter(adapter);
		list.setEmptyView(empty);
		list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
			public void onItemClick(AdapterView<?> parent, View v, int position, long id) {
				select(shown.get(position));
			}
		});
		search.addTextChangedListener(new TextWatcher() {
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
			public void onTextChanged(CharSequence s, int start, int before, int count) {}
			public void afterTextChanged(Editable s) {
				filter();
				list.setSelection(0);
			}
		});
		findViewById(R.id.songs_folders).setOnClickListener(new View.OnClickListener() {
			public void onClick(View v) {
				startActivityForResult(new Intent(MenuSongList.this, MenuFileChooser.class), BROWSE_FOLDERS);
			}
		});
		
		difficulty = Integer.valueOf(
				Tools.getSetting(R.string.difficultyLevel, R.string.difficultyLevelDefault));
		scores = Scoreboard.getAllScores();
		scan();
	}
	
	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		if (requestCode != BROWSE_FOLDERS) return;
		if (resultCode == RESULT_OK) { // a song was picked there
			setResult(RESULT_OK);
			finish();
		} else {
			scan(); // songs may have been added or deleted
		}
	}
	
	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		if (hasFocus) Tools.setContext(this);
	}
	
	@Override
	protected void onDestroy() {
		scanId++;
		imageLoader.shutdownNow();
		super.onDestroy();
	}
	
	private void select(Song song) {
		Tools.putSetting(R.string.smFilePath, song.path);
		Tools.putSetting(R.string.lastDir, new File(song.path).getParent());
		if (!Tools.getBooleanSetting(R.string.autoStart, R.string.autoStartDefault)) {
			Tools.toast(
					Tools.getString(R.string.MenuFilechooser_selected_stepfile) +
					new File(song.path).getName() +
					Tools.getString(R.string.MenuFilechooser_start_info));
		}
		setResult(RESULT_OK);
		finish();
	}
	
	private void filter() {
		String[] words = search.getText().toString().trim().toLowerCase(Locale.getDefault()).split("\\s+");
		shown.clear();
		for (Song s : songs) {
			boolean match = true;
			for (String word : words) {
				if (!s.search.contains(word)) {
					match = false;
					break;
				}
			}
			if (match) shown.add(s);
		}
		adapter.notifyDataSetChanged();
	}
	
	// Finding songs
	
	private void scan() {
		final int id = ++scanId;
		final String root = Tools.getSongsDir();
		empty.setText(R.string.Port_songs_loading);
		new Thread("SongScan") {
			public void run() {
				ArrayList<Song> found = new ArrayList<Song>();
				if (root != null) {
					findSongs(new File(root), new File(root), 0, readIndex(), found, id);
				}
				if (id != scanId) return;
				writeIndex(found);
				publish(found, id, true);
			}
		}.start();
	}
	
	private void publish(ArrayList<Song> found, final int id, final boolean done) {
		final ArrayList<Song> sorted = new ArrayList<Song>(found);
		Collections.sort(sorted, new Comparator<Song>() {
			public int compare(Song a, Song b) {
				int c = a.title.compareToIgnoreCase(b.title);
				return c != 0 ? c : a.path.compareTo(b.path);
			}
		});
		runOnUiThread(new Runnable() {
			public void run() {
				if (id != scanId) return;
				songs.clear();
				songs.addAll(sorted);
				filter();
				if (!done) return;
				empty.setText(songs.isEmpty() ? R.string.Port_songs_none : R.string.Port_songs_no_match);
				search.setHint(getString(R.string.Port_songs_search, songs.size()));
				if (!positioned) {
					positioned = true;
					scrollToLastPlayed();
				}
			}
		});
	}
	
	private void scrollToLastPlayed() {
		String last = Tools.getSetting(R.string.smFilePath, R.string.smFilePathDefault);
		for (int i = 0; i < shown.size(); i++) {
			if (shown.get(i).path.equals(last)) {
				list.setSelection(Math.max(0, i - 1));
				return;
			}
		}
	}
	
	private void findSongs(File root, File dir, int depth, Map<String, Song> index,
			ArrayList<Song> found, int id) {
		if (id != scanId || depth > MAX_DEPTH) return;
		File[] files = dir.listFiles();
		if (files == null) return;
		String stepfile = Tools.checkStepfileDir(dir);
		if (stepfile != null) {
			File f = new File(stepfile);
			String stamp = f.length() + "/" + f.lastModified() + "/" + dir.lastModified();
			Song song = index.get(stepfile);
			if (song == null || !stamp.equals(song.stamp)) {
				song = read(root, f, stamp);
				if (found.size() % 20 == 19) publish(found, id, false); // the first scan can take a while
			}
			found.add(song);
		}
		for (File f : files) {
			if (f.isDirectory() && !f.getName().startsWith(".")) {
				findSongs(root, f, depth + 1, index, found, id);
			}
		}
	}
	
	private static String orElse(String s, String other) {
		return (s == null || s.trim().length() == 0) ? other : s.trim();
	}
	
	private static Song read(File root, File f, String stamp) {
		File dir = f.getParentFile();
		Song song = new Song();
		song.path = f.getPath();
		song.stamp = stamp;
		song.md5 = "";
		song.title = dir.getName();
		song.artist = "";
		song.pack = (dir.equals(root) || root.equals(dir.getParentFile())) ? "" : dir.getParentFile().getName();
		song.image = "";
		try {
			// Not through DataParser: it keeps a static osu! flag that belongs to the song being played
			DataFile df = new DataFile(f.getPath());
			song.md5 = orElse(df.md5hash, "");
			if (Tools.isSMFile(f.getPath())) {
				DataParserSM.parse(df);
			} else if (Tools.isDWIFile(f.getPath())) {
				DataParserDWI.parse(df);
			} else {
				for (File other : dir.listFiles()) {
					if (Tools.isOSUFile(other.getPath())) DataParserOSU.parse(df, other.getPath());
				}
			}
			// Same choice as the title bar in the game
			String title = df.getTitle().length() <= 1 ? df.getTitleTranslit() : df.getTitle();
			song.title = orElse(title, orElse(df.getTitle(), song.title));
			if (df.getSubTitle().trim().length() > 0) song.title += " " + df.getSubTitle().trim();
			song.artist = orElse(df.getArtist(), df.getArtistTranslit());
			File image = df.getBanner();
			if (image == null || !image.isFile()) image = df.getBackground();
			if (image != null && image.isFile()) song.image = image.getPath();
			int n = df.notesData.size();
			song.difficulties = new int[n];
			song.meters = new int[n];
			for (int i = 0; i < n; i++) {
				song.difficulties[i] = df.notesData.get(i).getDifficulty().ordinal();
				song.meters[i] = df.notesData.get(i).getDifficultyMeter();
			}
		} catch (Throwable t) {
			// Still listed; starting it shows what is wrong with it
			ToolsTracker.error("MenuSongList.read", t, f.getPath());
		}
		song.updateSearch();
		return song;
	}
	
	// Index of songs already read, so only new or changed ones are read again
	
	private File indexFile() {
		return new File(getCacheDir(), "songs.json");
	}
	
	private static int[] toInts(JSONArray a) throws Exception {
		int[] result = new int[a.length()];
		for (int i = 0; i < result.length; i++) result[i] = a.getInt(i);
		return result;
	}
	
	private static JSONArray toJson(int[] values) {
		JSONArray a = new JSONArray();
		for (int v : values) a.put(v);
		return a;
	}
	
	private Map<String, Song> readIndex() {
		Map<String, Song> index = new HashMap<String, Song>();
		File file = indexFile();
		if (!file.exists()) return index;
		try {
			byte[] b = new byte[(int)file.length()];
			DataInputStream in = new DataInputStream(new FileInputStream(file));
			try {
				in.readFully(b);
			} finally {
				in.close();
			}
			JSONObject json = new JSONObject(new String(b, "UTF-8"));
			if (json.getInt("version") != INDEX_VERSION) return index;
			JSONArray array = json.getJSONArray("songs");
			for (int i = 0; i < array.length(); i++) {
				JSONObject o = array.getJSONObject(i);
				Song s = new Song();
				s.path = o.getString("path");
				s.stamp = o.getString("stamp");
				s.md5 = o.getString("md5");
				s.title = o.getString("title");
				s.artist = o.getString("artist");
				s.pack = o.getString("pack");
				s.image = o.getString("image");
				s.difficulties = toInts(o.getJSONArray("difficulties"));
				s.meters = toInts(o.getJSONArray("meters"));
				s.updateSearch();
				index.put(s.path, s);
			}
		} catch (Exception e) {
			ToolsTracker.error("MenuSongList.readIndex", e, file.getPath());
			index.clear();
		}
		return index;
	}
	
	private void writeIndex(ArrayList<Song> found) {
		File file = indexFile();
		try {
			JSONArray array = new JSONArray();
			for (Song s : found) {
				array.put(new JSONObject()
					.put("path", s.path).put("stamp", s.stamp).put("md5", s.md5)
					.put("title", s.title).put("artist", s.artist).put("pack", s.pack)
					.put("image", s.image)
					.put("difficulties", toJson(s.difficulties)).put("meters", toJson(s.meters)));
			}
			byte[] b = new JSONObject().put("version", INDEX_VERSION).put("songs", array)
				.toString().getBytes("UTF-8");
			File temp = new File(file.getPath() + ".tmp");
			FileOutputStream out = new FileOutputStream(temp);
			try {
				out.write(b);
			} finally {
				out.close();
			}
			temp.renameTo(file);
		} catch (Exception e) {
			ToolsTracker.error("MenuSongList.writeIndex", e, file.getPath());
		}
	}
	
	// Pictures
	
	private static Bitmap loadImage(String path, int width, int height) {
		BitmapFactory.Options o = new BitmapFactory.Options();
		o.inJustDecodeBounds = true;
		BitmapFactory.decodeFile(path, o);
		int sample = 1;
		while (o.outWidth / (sample * 2) >= width && o.outHeight / (sample * 2) >= height) sample *= 2;
		o.inJustDecodeBounds = false;
		o.inSampleSize = sample;
		o.inPreferredConfig = Bitmap.Config.RGB_565;
		return BitmapFactory.decodeFile(path, o);
	}
	
	private static void setPicture(ImageView view, Bitmap b) {
		view.setScaleType(ImageView.ScaleType.FIT_CENTER);
		view.setImageBitmap(b);
	}
	
	private void showImage(final ImageView view, final String path) {
		view.setTag(path); // rows are reused, so a late picture must not land on another song
		Bitmap cached = images.get(path);
		if (cached != null) {
			setPicture(view, cached);
			return;
		}
		view.setScaleType(ImageView.ScaleType.CENTER);
		view.setImageResource(R.drawable.icon_small);
		if (path.length() == 0) return;
		final int width = view.getLayoutParams().width, height = view.getLayoutParams().height;
		imageLoader.execute(new Runnable() {
			public void run() {
				if (!path.equals(view.getTag())) return; // scrolled past already
				Bitmap b = null;
				try {
					b = loadImage(path, width, height);
				} catch (Throwable t) {
					ToolsTracker.error("MenuSongList.loadImage", t, path);
				}
				if (b == null) return;
				images.put(path, b);
				final Bitmap loaded = b;
				runOnUiThread(new Runnable() {
					public void run() {
						if (path.equals(view.getTag())) setPicture(view, loaded);
					}
				});
			}
		});
	}
	
	private class SongAdapter extends BaseAdapter {
		public int getCount() { return shown.size(); }
		public Object getItem(int i) { return shown.get(i); }
		public long getItemId(int i) { return i; }
		
		public View getView(int position, View v, ViewGroup parent) {
			if (v == null) v = getLayoutInflater().inflate(R.layout.song_row, parent, false);
			Song s = shown.get(position);
			((TextView) v.findViewById(R.id.song_title)).setText(s.title);
			String detail = s.artist;
			if (s.pack.length() > 0) detail += (detail.length() > 0 ? " \u00b7 " : "") + s.pack;
			((TextView) v.findViewById(R.id.song_artist)).setText(detail);
			String score = "";
			if (s.difficulties.length > 0) {
				int chart = s.chartFor(difficulty);
				Integer best = scores.get(s.md5 + s.meters[chart]);
				score = DataNotesData.Difficulty.values()[s.difficulties[chart]] + " " +
						s.meters[chart] + " \u00b7 " +
						(best == null ? getString(R.string.Port_songs_no_score)
							: getString(R.string.Port_songs_best, best));
			}
			((TextView) v.findViewById(R.id.song_score)).setText(score);
			showImage((ImageView) v.findViewById(R.id.song_image), s.image);
			return v;
		}
	}
}
