package io.github.sspanak.tt9.util.sys;

import android.app.DownloadManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.sspanak.tt9.BuildConfig;
import io.github.sspanak.tt9.util.Logger;

/**
 * Updates for TT9 Darija builds. Each build on GitHub is published as a release called
 * "darija-N", with the APK attached. Here, we check for a newer release, download it with
 * the system Download Manager and ask Android to install it. Android always asks the user to
 * confirm the installation, and it only accepts APKs signed with the same key.
 * <p>
 * Automatic checks happen at most once every few hours, when the keyboard or the settings start.
 */
public class DarijaUpdater {
	private static final String LOG_TAG = DarijaUpdater.class.getSimpleName();
	private static final String PREFS = "darija_updater";
	private static final String PREF_LAST_CHECK = "last_check";
	private static final String PREF_DOWNLOAD_ID = "download_id";
	private static final String PREF_AUTO_CHECK = "auto_check";
	private static final long AUTO_CHECK_INTERVAL = 6 * 60 * 60 * 1000L; // 6 hours

	private static final String CHANNEL_ID = "darija-updates";
	private static final int NOTIFICATION_ID = 7301;

	public static final String ACTION_DOWNLOAD = "io.github.sspanak.tt9.darija.DOWNLOAD_UPDATE";

	private static volatile boolean isChecking = false;


	public static class Release {
		final int build;
		@NonNull final String apkUrl;

		Release(int build, @NonNull String apkUrl) {
			this.build = build;
			this.apkUrl = apkUrl;
		}
	}


	public static boolean isEnabled() {
		return !BuildConfig.UPDATE_REPO.isEmpty();
	}


	public static int getCurrentBuild() {
		return BuildConfig.DARIJA_BUILD;
	}


	public static boolean isAutoCheckEnabled(@NonNull Context context) {
		return prefs(context).getBoolean(PREF_AUTO_CHECK, true);
	}


	public static void setAutoCheckEnabled(@NonNull Context context, boolean enabled) {
		prefs(context).edit().putBoolean(PREF_AUTO_CHECK, enabled).apply();
	}


	/**
	 * Checks for an update in the background. When "userRequested" is FALSE, the check is skipped
	 * if done recently, and if there is an update, a notification is displayed. When it is TRUE,
	 * the update is downloaded right away and the result is displayed in a toast.
	 */
	public static void check(@NonNull Context context, boolean userRequested) {
		if (!isEnabled() || isChecking) {
			return;
		}

		final Context appContext = context.getApplicationContext();
		final SharedPreferences prefs = prefs(appContext);
		final long now = System.currentTimeMillis();

		if (!userRequested && (!isAutoCheckEnabled(appContext) || now - prefs.getLong(PREF_LAST_CHECK, 0) < AUTO_CHECK_INTERVAL)) {
			return;
		}

		isChecking = true;
		if (userRequested) {
			toast(appContext, "Checking for updates…");
		}

		new Thread(() -> {
			try {
				Release release = fetchLatestRelease();
				prefs.edit().putLong(PREF_LAST_CHECK, now).apply();

				if (release == null) {
					if (userRequested) toast(appContext, "Could not check for updates. Is the internet on?");
				} else if (release.build <= getCurrentBuild()) {
					if (userRequested) toast(appContext, "You have the latest version (build " + getCurrentBuild() + ").");
				} else if (userRequested) {
					download(appContext, release);
				} else {
					showUpdateAvailableNotification(appContext, release);
				}
			} catch (Exception e) {
				Logger.e(LOG_TAG, "Update check failed. " + e.getMessage());
				if (userRequested) toast(appContext, "Could not check for updates.");
			} finally {
				isChecking = false;
			}
		}).start();
	}


	/**
	 * Called when the user taps the "update available" notification. We fetch the release again,
	 * instead of trusting any data in the Intent, so nothing else can make us download other files.
	 */
	static void downloadLatest(@NonNull Context context) {
		final Context appContext = context.getApplicationContext();
		new Thread(() -> {
			Release release = fetchLatestRelease();
			if (release != null && release.build > getCurrentBuild()) {
				download(appContext, release);
			} else {
				toast(appContext, "No update found.");
			}
		}).start();
	}


	@Nullable
	static Release fetchLatestRelease() {
		HttpURLConnection connection = null;
		try {
			URL url = new URL("https://api.github.com/repos/" + BuildConfig.UPDATE_REPO + "/releases?per_page=10");
			connection = (HttpURLConnection) url.openConnection();
			connection.setConnectTimeout(15000);
			connection.setReadTimeout(15000);
			connection.setRequestProperty("Accept", "application/vnd.github+json");
			connection.setRequestProperty("User-Agent", "TT9-Darija/" + getCurrentBuild());

			if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
				Logger.w(LOG_TAG, "GitHub responded with: " + connection.getResponseCode());
				return null;
			}

			StringBuilder body = new StringBuilder();
			try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
				String line;
				while ((line = reader.readLine()) != null) {
					body.append(line);
				}
			}

			return findNewestRelease(new JSONArray(body.toString()));
		} catch (Exception e) {
			Logger.e(LOG_TAG, "Failed fetching the latest release. " + e.getMessage());
			return null;
		} finally {
			if (connection != null) {
				connection.disconnect();
			}
		}
	}


	@Nullable
	private static Release findNewestRelease(@NonNull JSONArray releases) throws Exception {
		final Pattern tagPattern = Pattern.compile("^darija-(\\d+)$");
		Release newest = null;

		for (int i = 0; i < releases.length(); i++) {
			JSONObject release = releases.getJSONObject(i);
			if (release.optBoolean("draft") || release.optBoolean("prerelease")) {
				continue;
			}

			Matcher m = tagPattern.matcher(release.optString("tag_name", ""));
			if (!m.matches()) {
				continue;
			}

			final int build = Integer.parseInt(m.group(1));
			JSONArray assets = release.optJSONArray("assets");
			if (assets == null) {
				continue;
			}

			for (int j = 0; j < assets.length(); j++) {
				JSONObject asset = assets.getJSONObject(j);
				String apkUrl = asset.optString("browser_download_url", "");
				String expectedPrefix = "https://github.com/" + BuildConfig.UPDATE_REPO + "/releases/download/";
				if (apkUrl.endsWith(".apk") && apkUrl.startsWith(expectedPrefix) && (newest == null || build > newest.build)) {
					newest = new Release(build, apkUrl);
				}
			}
		}

		return newest;
	}


	private static void download(@NonNull Context context, @NonNull Release release) {
		try {
			DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
			DownloadManager.Request request = new DownloadManager.Request(Uri.parse(release.apkUrl))
				.setTitle("TT9 Darija update (build " + release.build + ")")
				.setDescription("Tap to install when done")
				.setMimeType("application/vnd.android.package-archive")
				.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
				.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "tt9-darija-" + release.build + ".apk");

			long id = manager.enqueue(request);
			prefs(context).edit().putLong(PREF_DOWNLOAD_ID, id).apply();
			cancelNotification(context);
			toast(context, "Downloading the update (build " + release.build + ")…");
		} catch (Exception e) {
			Logger.e(LOG_TAG, "Failed starting the download. " + e.getMessage());
			toast(context, "Could not download the update.");
		}
	}


	/**
	 * Called when the Download Manager is done. If it is our update, offer to install it.
	 */
	static void onDownloadComplete(@NonNull Context context, long downloadId) {
		if (downloadId < 0 || downloadId != prefs(context).getLong(PREF_DOWNLOAD_ID, -1)) {
			return;
		}

		DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
		Uri apk = manager.getUriForDownloadedFile(downloadId);
		if (apk == null) {
			Logger.w(LOG_TAG, "Update download failed.");
			return;
		}

		Intent install = new Intent(Intent.ACTION_VIEW)
			.setDataAndType(apk, "application/vnd.android.package-archive")
			.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);

		PendingIntent pending = PendingIntent.getActivity(context, 2, install, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
		notify(context, "TT9 Darija update ready", "Tap to install.", pending);

		// If the settings are open, Android allows us to show the installation screen right away.
		try {
			context.startActivity(install);
		} catch (Exception e) {
			Logger.d(LOG_TAG, "Could not open the installer directly. The user can tap the notification. " + e.getMessage());
		}
	}


	private static void showUpdateAvailableNotification(@NonNull Context context, @NonNull Release release) {
		Intent intent = new Intent(context, DarijaUpdateReceiver.class).setAction(ACTION_DOWNLOAD);
		PendingIntent pending = PendingIntent.getBroadcast(context, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
		notify(context, "TT9 Darija update available", "Build " + release.build + " is ready. Tap to download.", pending);
	}


	private static void notify(@NonNull Context context, @NonNull String title, @NonNull String text, @NonNull PendingIntent action) {
		try {
			NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
			NotificationCompat.Builder builder;
			if (DeviceInfo.AT_LEAST_ANDROID_8) {
				manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID, "Updates", NotificationManager.IMPORTANCE_DEFAULT));
				builder = new NotificationCompat.Builder(context, CHANNEL_ID);
			} else {
				//noinspection deprecation
				builder = new NotificationCompat.Builder(context);
			}

			builder
				.setSmallIcon(android.R.drawable.stat_sys_download_done)
				.setContentTitle(title)
				.setContentText(text)
				.setContentIntent(action)
				.setAutoCancel(true);

			manager.notify(NOTIFICATION_ID, builder.build());
		} catch (Exception e) {
			Logger.e(LOG_TAG, "Could not display the update notification. " + e.getMessage());
			toast(context, title);
		}
	}


	private static void cancelNotification(@NonNull Context context) {
		try {
			((NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(NOTIFICATION_ID);
		} catch (Exception ignored) {}
	}


	private static void toast(@NonNull Context context, @NonNull String message) {
		new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(context, message, Toast.LENGTH_LONG).show());
	}


	private static SharedPreferences prefs(@NonNull Context context) {
		return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
	}
}
