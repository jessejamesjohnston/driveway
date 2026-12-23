// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

/**
 * Asking for a permission the way Android allows it. Android shows its own
 * dialog until a permission has been refused twice; after that, asking shows
 * nothing and only Driveway's App info page can allow it. Android doesn't say
 * beforehand which it will be (shouldShowRequestPermissionRationale is false
 * both before the first ask and after the last refusal), so Driveway notes
 * each permission it has asked for (backups are off, so the note never
 * reaches another device).
 */
final class Permissions {
  private Permissions() {}

  /** Android 17's local network permission, shown as Nearby devices. */
  static final String LOCAL_NETWORK = PermissionWhy.LOCAL_NETWORK;
  static final String NOTIFICATIONS = PermissionWhy.NOTIFICATIONS;

  /**
   * Says why first, then asks, for one permission p: a dialog with PermissionWhy's sentence and the
   * house action row (Not now, then Continue, end-aligned). Android's dialog opens only from
   * Continue (its answer to onRequestPermissionsResult with requestCode); Not now runs notNow and
   * is remembered for p and what (putOff), so an automatic ask for the same reason skips it
   * (Settings keeps an Allow for it).
   */
  static void explainThenAsk(Activity a, String p, PermissionWhy.For what, int requestCode, Runnable notNow) {
    explainThenAsk(a, p, what, requestCode, notNow, () -> {});
  }

  /** The same; closed runs when Escape closes the dialog without an answer. */
  static void explainThenAsk(Activity a, String p, PermissionWhy.For what, int requestCode, Runnable notNow,
      Runnable closed) {
    android.app.AlertDialog[] dialog = new android.app.AlertDialog[1];
    android.widget.LinearLayout box = Ui.column(a);
    box.setPadding(Ui.dp(a, 24), Ui.dp(a, 24), Ui.dp(a, 24), Ui.dp(a, 16));
    android.widget.TextView why = Ui.text(a, a.getString(PermissionWhy.why(p, what)), 16, 400);
    box.addView(why);
    android.widget.LinearLayout row = Ui.row(a);
    row.setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
    row.setPadding(0, Ui.dp(a, 16), 0, 0);
    android.widget.Button later = Ui.flat(a, a.getString(R.string.not_now), v -> {
      putOffNotes(a).edit().putBoolean(PermissionWhy.putOffKey(p, what), true).apply();
      dialog[0].dismiss();
      notNow.run();
    });
    android.widget.Button go = Ui.button(a, a.getString(R.string.continue_), v -> {
      dialog[0].dismiss();
      request(a, new String[] {p}, requestCode);
    });
    row.addView(later);
    android.widget.LinearLayout.LayoutParams gap = new android.widget.LinearLayout.LayoutParams(
        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
    gap.setMarginStart(Ui.dp(a, 8));
    row.addView(go, gap);
    box.addView(row);
    dialog[0] = new android.app.AlertDialog.Builder(a).setView(box).setCancelable(false).show();
    // Escape closes it in one press, as Escape closes any dialog, asking nothing and remembering
    // nothing. The dialog can't be canceled (a stray tap beside it must not answer it), and such
    // a dialog ignores Escape: a press only clears the focused button's focus.
    dialog[0].setOnKeyListener((d, keyCode, e) -> {
      if (keyCode != android.view.KeyEvent.KEYCODE_ESCAPE || !e.hasNoModifiers()) return false;
      if (e.getAction() == android.view.KeyEvent.ACTION_UP && dialog[0].isShowing()) {
        d.dismiss();
        closed.run();
      }
      return true;
    });
    // For keyboard users, Enter continues.
    go.post(go::requestFocus);
  }

  private static SharedPreferences putOffNotes(Context c) {
    return c.getSharedPreferences("permissions_put_off", Context.MODE_PRIVATE);
  }

  /** Whether the person chose Not now for p, for this reason, before (explainThenAsk). */
  static boolean putOff(Context c, String p, PermissionWhy.For what) {
    return putOffNotes(c).getBoolean(PermissionWhy.putOffKey(p, what), false);
  }

  /** Whether Driveway may reach servers on the local network (Android before 17 has no such permission). */
  static boolean hasLocalNetwork(Context c) {
    try {
      c.getPackageManager().getPermissionInfo(LOCAL_NETWORK, 0);
    } catch (PackageManager.NameNotFoundException e) {
      return true;
    }
    return c.checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED;
  }

  private static SharedPreferences asked(Context c) {
    return c.getSharedPreferences("permissions_asked", Context.MODE_PRIVATE);
  }

  static boolean granted(Context c, String p) {
    if (LOCAL_NETWORK.equals(p)) return hasLocalNetwork(c);
    return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
  }

  /**
   * Android's dialog for perms (shows nothing for one refused for good); use instead of
   * requestPermissions. Notes, per permission, what recordAnswer needs to read the answer: whether
   * Driveway had asked before, and whether Android offered a rationale just before this request.
   */
  static void request(Activity a, String[] perms, int requestCode) {
    SharedPreferences s = asked(a);
    SharedPreferences.Editor e = s.edit();
    for (String p : perms) {
      e.putBoolean(p + BEFORE, s.getBoolean(p, false));
      e.putBoolean(p + RATIONALE, a.shouldShowRequestPermissionRationale(p));
      e.putBoolean(p, true);
    }
    e.apply();
    a.requestPermissions(perms, requestCode);
  }

  private static final String BEFORE = "/asked_before", RATIONALE = "/rationale_before", REFUSED = "/refused_for_good";

  /**
   * Records Android's answer to Driveway's own request (every onRequestPermissionsResult calls
   * this): refused for good or not, per permission (PermissionWhy.refusedForGood). An empty answer
   * (the request was interrupted) records nothing. Granted clears it.
   */
  static void recordAnswer(Activity a, String[] perms, int[] results) {
    if (perms == null || results == null || results.length != perms.length) return;
    SharedPreferences s = asked(a);
    SharedPreferences.Editor e = s.edit();
    for (int i = 0; i < perms.length; i++) {
      String p = perms[i];
      boolean ok = results[i] == PackageManager.PERMISSION_GRANTED;
      e.putBoolean(p + REFUSED, PermissionWhy.refusedForGood(ok, s.getBoolean(p + BEFORE, false),
          s.getBoolean(p + RATIONALE, false), a.shouldShowRequestPermissionRationale(p)));
    }
    e.apply();
  }

  /**
   * Whether Android still shows its dialog for p (PermissionWhy.androidWillAsk): yes unless it was
   * refused for good, as recorded from Android's answer, and Android offers no rationale now. A
   * granted permission clears the record, so taking it back later lets Android ask again.
   */
  static boolean canAsk(Activity a, String p) {
    SharedPreferences s = asked(a);
    if (granted(a, p) && s.getBoolean(p + REFUSED, false)) s.edit().putBoolean(p + REFUSED, false).apply();
    return PermissionWhy.androidWillAsk(s.getBoolean(p + REFUSED, false), a.shouldShowRequestPermissionRationale(p));
  }

  /**
   * An Allow button: Android's dialog for each of perms it still asks about
   * (the answer comes to onRequestPermissionsResult with requestCode), or,
   * when every missing one was refused for good, the page in Android's
   * settings that allows it: Driveway's notification settings when only
   * notifications are missing, else its App info page.
   */
  static void allow(Activity a, int requestCode, String... perms) {
    List<String> missing = new ArrayList<>(), ask = new ArrayList<>();
    for (String p : perms) {
      if (granted(a, p)) continue;
      missing.add(p);
      if (canAsk(a, p)) ask.add(p);
    }
    if (missing.isEmpty()) return;
    if (!ask.isEmpty()) {
      request(a, ask.toArray(new String[0]), requestCode);
    } else if (missing.size() == 1 && NOTIFICATIONS.equals(missing.get(0))) {
      notificationSettings(a);
    } else {
      appInfo(a);
    }
  }

  /**
   * The label of an Allow button for p: allowRes while Android still shows its dialog, exactly
   * "Open Settings" once p was refused for good (the button then opens Android's settings, allow()).
   */
  static int allowLabel(Activity a, String p, int allowRes) {
    return canAsk(a, p) ? allowRes : R.string.open_settings;
  }

  /** Driveway's notification settings page in Android's settings, or App info on a device without that page. */
  static void notificationSettings(Activity a) {
    try {
      a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName()));
    } catch (android.content.ActivityNotFoundException e) {
      appInfo(a);
    }
  }

  static void appInfo(Activity a) {
    a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.getPackageName(), null)));
  }
}
