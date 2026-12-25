package io.github.sspanak.tt9.util.sys;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Receives: taps on the "update available" notification, and the end of the update download.
 */
public class DarijaUpdateReceiver extends BroadcastReceiver {
	@Override
	public void onReceive(Context context, Intent intent) {
		if (context == null || intent == null || intent.getAction() == null) {
			return;
		}

		switch (intent.getAction()) {
			case DarijaUpdater.ACTION_DOWNLOAD:
				DarijaUpdater.downloadLatest(context);
				break;
			case DownloadManager.ACTION_DOWNLOAD_COMPLETE:
				DarijaUpdater.onDownloadComplete(context, intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1));
				break;
		}
	}
}
