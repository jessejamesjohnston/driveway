// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

/**
 * The opt-in weekly update check (Settings, About, the switch at the end of
 * Check for updates: off until the person turns it on). While it is on,
 * Android runs this job about once a week when there is a network; with it
 * off no job exists, so Driveway never contacts GitHub on its own. A week in
 * which a notification can't be shown asks GitHub nothing. A newer version
 * posts one quiet notification that opens the release page, once per
 * version. A failed check waits for the next week.
 *
 * <p>The job is persisted, so it survives a restart of the device
 * (RECEIVE_BOOT_COMPLETED), which matters because Driveway is mostly used
 * through Files and its own screen may stay closed for weeks. {@link #sync}
 * also puts it in line with the switch each time Driveway starts.
 */
public final class UpdateJob extends JobService {
  private static final int JOB_ID = 0x5550; // Driveway's only job
  private static final long WEEK_MS = 7L * 24 * 60 * 60 * 1000;
  /**
   * The window at the end of each week in which the job may run. Without it the window is the
   * whole week, so the first run could come right after the switch is turned on, and turning
   * it on must never start a check.
   */
  static final long FLEX_MS = 24L * 60 * 60 * 1000;
  static final String CHANNEL = "updates";
  private static final int NOTIFICATION = 0x5551;

  /** The weekly check's settings, in the app's own preferences (never backed up: allowBackup is off). */
  static UpdateCheck.Store store(Context c) {
    SharedPreferences p = c.getApplicationContext().getSharedPreferences("updates", Context.MODE_PRIVATE);
    return new UpdateCheck.Store() {
      @Override
      public String get(String key) {
        return p.getString(key, null);
      }

      @Override
      public void put(String key, String value) {
        p.edit().putString(key, value).apply();
      }
    };
  }

  /**
   * Arms the weekly job when the check is on, cancels it otherwise (UpdateCheck.syncJobs). Runs at
   * every app start, so it never throws: a scheduler error is logged by its kind only, and the
   * next start tries again.
   */
  static void sync(Context c) {
    JobScheduler js = c.getSystemService(JobScheduler.class);
    if (js == null) return;
    RuntimeException failed = UpdateCheck.syncJobs(UpdateCheck.weekly(store(c)), new UpdateCheck.Jobs() {
      @Override
      public Boolean pendingCurrent() {
        JobInfo pending = js.getPendingJob(JOB_ID);
        return pending == null ? null : pending.isPersisted() && pending.getFlexMillis() == FLEX_MS;
      }

      @Override
      public void schedule() {
        js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(c, UpdateJob.class))
            .setPeriodic(WEEK_MS, FLEX_MS)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .build());
      }

      @Override
      public void cancel() {
        js.cancel(JOB_ID);
      }
    });
    if (failed != null) Logs.w("The weekly update check couldn't be scheduled (" + failed.getClass().getSimpleName() + ")");
  }

  /** The installed version's name ("0.2.13"), or null. */
  static String installed(Context c) {
    try {
      return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
    } catch (PackageManager.NameNotFoundException e) {
      return null;
    }
  }

  @Override
  public boolean onStartJob(JobParameters params) {
    new Thread(() -> {
      UpdateCheck.Store s = store(this);
      String version = installed(this);
      // Without a way to show a notification nothing is asked: the version
      // stays unannounced, so a later week tells the person once
      // notifications are allowed.
      String found = version == null ? null
          : UpdateCheck.weeklyRun(s, canNotify(), () -> UpdateCheck.check(version, UpdateCheck.API));
      if (found != null) {
        notify(found);
        UpdateCheck.announced(s, new UpdateCheck.Result(UpdateCheck.Outcome.AVAILABLE, found));
      }
      jobFinished(params, false);
    }).start();
    return true;
  }

  @Override
  public boolean onStopJob(JobParameters params) {
    return false;
  }

  /** The permission granted, Driveway's notifications on, and the App updates channel not blocked. */
  private boolean canNotify() {
    NotificationManager nm = getSystemService(NotificationManager.class);
    if (nm == null) return false;
    NotificationChannel channel = nm.getNotificationChannel(CHANNEL);
    return UpdateCheck.canNotify(
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        nm.areNotificationsEnabled(), channel == null ? null : channel.getImportance());
  }

  private void notify(String version) {
    NotificationManager nm = getSystemService(NotificationManager.class);
    // Created at the first notification, then left as the person set it.
    if (nm.getNotificationChannel(CHANNEL) == null) {
      nm.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.update_channel),
          NotificationManager.IMPORTANCE_LOW));
    }
    PendingIntent open = PendingIntent.getActivity(this, NOTIFICATION,
        Links.browserIntent(UpdateCheck.RELEASES_PAGE),
        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    nm.notify(NOTIFICATION, new Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_refresh)
        .setContentTitle(getString(R.string.update_notification_title, version))
        .setContentText(getString(R.string.update_notification_text))
        .setContentIntent(open)
        .setAutoCancel(true)
        .build());
  }
}
