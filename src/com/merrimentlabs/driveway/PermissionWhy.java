// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

/**
 * The sentence Driveway shows before each Android permission dialog it can bring up: what the
 * permission is for and what happens without it, in the app's own words (Permissions.explainThenAsk
 * shows it, with Not now and Continue). Plain Java, so the JVM checks read it.
 */
final class PermissionWhy {
  private PermissionWhy() {}

  /** Android 17's local network permission, shown as Nearby devices. */
  static final String LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK";
  static final String NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS";

  /** What Driveway is about to do when it asks: the sentence depends on it. */
  enum For { ADDING, WEEKLY_CHECK }

  /**
   * The sentence (a string id) shown before Android's dialog for p. Every permission the release
   * asks for at run time has one; any other is a mistake.
   */
  static int why(String p, For what) {
    if (LOCAL_NETWORK.equals(p)) return R.string.ask_nearby_why;
    if (NOTIFICATIONS.equals(p)) return what == For.WEEKLY_CHECK ? R.string.ask_notifications_weekly_why : R.string.ask_notifications_why;
    throw new IllegalArgumentException("no sentence for " + p);
  }

  /**
   * Where Not now is remembered: per permission and per reason, so putting off one sentence (the
   * weekly check's) never hides another (the one for failed saves while adding a server).
   */
  static String putOffKey(String p, For what) {
    return p + "/" + what.name();
  }
}
