/*
    DroidFish - An Android chess program.
    Copyright (C) 2026  DroidFish fork contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

package org.petero.droidfish;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.preference.PreferenceManager;

import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import org.petero.droidfish.activities.CPUWarning;

/** The ongoing "heavy CPU usage" notification, shown when an engine has kept
 *  computing for a minute while DroidFish is not visible. Moved out of DroidFish. */
final class CpuUsageWarning {
    private static final int NOTIFICATION_ID = 1;
    private static final String CHANNEL_ID = "general";
    static final long DELAY_MILLIS = 60000;

    private final Activity activity;
    private long hiddenSince;      // Time when the GUI became invisible, 0 while visible
    private long lastComputation;  // Time when the engine last reported computing, 0 if idle
    private boolean shown;
    private boolean channelCreated;

    CpuUsageWarning(Activity activity) {
        this.activity = activity;
    }

    /** True if the user should be warned: computing a minute after the GUI was hidden. */
    static boolean shouldWarn(long hiddenSince, long lastComputation) {
        return hiddenSince != 0 && lastComputation >= hiddenSince + DELAY_MILLIS;
    }

    /** The GUI is visible again. The notification state is not known here (it can
     *  outlive the activity), so it is treated as shown and cleared. */
    void onVisible() {
        hiddenSince = 0;
        shown = true;
        update();
    }

    void onHidden() {
        hiddenSince = System.currentTimeMillis();
        update();
    }

    /** Called for each thinking update with whether the engine is busy. */
    void onEngineActivity(boolean computing) {
        lastComputation = computing ? System.currentTimeMillis() : 0;
        update();
    }

    void cancel() {
        set(false);
    }

    private void update() {
        set(shouldWarn(hiddenSince, lastComputation));
    }

    private void set(boolean show) {
        if (shown == show)
            return;
        shown = show;
        Context context = activity.getApplicationContext();
        NotificationManagerCompat manager = NotificationManagerCompat.from(context);
        if (!show) {
            manager.cancel(NOTIFICATION_ID);
            return;
        }
        // Android 13+ drops notifications unless the user allowed them.
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            return;
        if (!channelCreated && Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "General",
                                                                  NotificationManager.IMPORTANCE_HIGH);
            NotificationManager nm = (NotificationManager)context.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.createNotificationChannel(channel);
            channelCreated = true;
        }
        Intent intent = new Intent(activity, CPUWarning.class);
        int pendingFlags = (Build.VERSION.SDK_INT >= 23) ? PendingIntent.FLAG_IMMUTABLE : 0;
        Notification notification = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.silhouette)
                .setTicker(activity.getString(R.string.heavy_cpu_usage))
                .setOngoing(true)
                .setContentTitle(activity.getString(R.string.background_processing))
                .setContentText(activity.getString(R.string.lot_cpu_power))
                .setContentIntent(PendingIntent.getActivity(activity, 0, intent, pendingFlags))
                .build();
        manager.notify(NOTIFICATION_ID, notification);
    }

    /** Android 13+ hides notifications until the user allows them. Ask once, on first start. */
    static void requestPermissionOnce(Activity activity, int requestCode) {
        if (Build.VERSION.SDK_INT < 33)
            return;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        if (prefs.getBoolean("notificationPermissionAsked", false))
            return;
        prefs.edit().putBoolean("notificationPermissionAsked", true).apply();
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED)
            ActivityCompat.requestPermissions(activity,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, requestCode);
    }
}
