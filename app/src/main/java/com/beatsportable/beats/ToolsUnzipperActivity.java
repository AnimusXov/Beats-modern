package com.beatsportable.beats;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;

public class ToolsUnzipperActivity extends Activity {
	
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.unzipper);
		Tools.setContext(this);
		Tools.applyInsets(this);
		
		Intent extractIntent = getIntent();
		Uri data = extractIntent.getData();
		if (data == null) {
			unsupported();
			return;
		}
		
		String scheme = data.getScheme();
		if (scheme != null && scheme.equals("content")) {
			// Modern Android: browsers, file managers and the system file picker
			// hand over a content:// link instead of a file path.
			// Copy it into Beats' own cache first, then install from there.
			importFromContentUri(data);
		} else if (data.getPath() != null) {
			install(data.getPath(), data.getLastPathSegment());
		} else {
			unsupported();
		}
	}
	
	private void unsupported() {
		Tools.toast(
				Tools.getString(R.string.ToolsUnzipperActivity_unsupported)
				);
		finish();
	}
	
	private void install(String filePath, String displayName) {
		this.setTitle(
				Tools.getString(R.string.ToolsUnzipperActivity_install) + 
				displayName
				);
		// Create with finishCallingActivity = true
		new ToolsUnzipper(this, filePath, false, true).unzip();
	}
	
	private String getDisplayName(Uri uri) {
		String name = null;
		Cursor cursor = null;
		try {
			cursor = getContentResolver().query(uri, null, null, null, null);
			if (cursor != null && cursor.moveToFirst()) {
				int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
				if (index >= 0) {
					name = cursor.getString(index);
				}
			}
		} catch (Exception e) {
			ToolsTracker.error("ToolsUnzipperActivity.getDisplayName", e, uri.toString());
		} finally {
			if (cursor != null) cursor.close();
		}
		if (name == null || name.length() == 0) {
			name = uri.getLastPathSegment();
		}
		if (name == null || name.length() == 0) {
			name = "songpack.zip";
		}
		// Keep only a plain file name
		name = name.replace('\\', '/');
		if (name.indexOf('/') != -1) {
			name = name.substring(name.lastIndexOf('/') + 1);
		}
		if (name.length() == 0 || name.startsWith(".")) {
			name = "songpack.zip";
		}
		return name;
	}
	
	private void importFromContentUri(final Uri uri) {
		final String name = getDisplayName(uri);
		File cacheDir = getExternalCacheDir();
		if (cacheDir == null) {
			cacheDir = getCacheDir();
		}
		final File target = new File(cacheDir, name);
		
		final ProgressDialog copyingBar = new ProgressDialog(this);
		copyingBar.setCancelable(false);
		copyingBar.setIndeterminate(true);
		copyingBar.setMessage(Tools.getString(R.string.Port_import_copying) + name);
		copyingBar.show();
		
		new Thread(new Runnable() {
			public void run() {
				String error = null;
				InputStream in = null;
				BufferedOutputStream out = null;
				try {
					in = getContentResolver().openInputStream(uri);
					if (in == null) {
						throw new Exception(Tools.getString(R.string.ToolsUnzipperActivity_unsupported));
					}
					BufferedInputStream is = new BufferedInputStream(in, Tools.BUFFER);
					out = new BufferedOutputStream(new FileOutputStream(target), Tools.BUFFER);
					byte data[] = new byte[Tools.BUFFER];
					int count;
					while ((count = is.read(data, 0, Tools.BUFFER)) != -1) {
						out.write(data, 0, count);
					}
					out.flush();
				} catch (Exception e) {
					ToolsTracker.error("ToolsUnzipperActivity.importFromContentUri", e, uri.toString());
					error = e.getMessage();
					if (error == null) error = e.toString();
				} finally {
					try { if (out != null) out.close(); } catch (Exception e) {}
					try { if (in != null) in.close(); } catch (Exception e) {}
				}
				
				final String errorMsg = error;
				runOnUiThread(new Runnable() {
					public void run() {
						try {
							if (copyingBar.isShowing()) copyingBar.dismiss();
						} catch (IllegalArgumentException e) {}
						if (isFinishing()) {
							target.delete();
							return;
						}
						if (errorMsg != null) {
							target.delete();
							Tools.toast_long(
									Tools.getString(R.string.ToolsUnzipper_unable_install) +
									name +
									Tools.getString(R.string.Tools_error_msg) +
									errorMsg
									);
							finish();
						} else {
							install(target.getAbsolutePath(), name);
						}
					}
				});
			}
		}).start();
	}
	
	@Override
	public void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
	}
}
