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

  /**
   * What Driveway is about to do when it asks: the sentence depends on it. (The weekly update
   * check asks in its own row, with the house's sentence: SettingsActivity, UpdateCheck.Ask.)
   */
  enum For { ADDING }

  /**
   * The sentence (a string id) shown before Android's dialog for p. Every permission the release
   * asks for at run time has one; any other is a mistake.
   */
  static int why(String p, For what) {
    if (LOCAL_NETWORK.equals(p)) return R.string.ask_nearby_why;
    if (NOTIFICATIONS.equals(p)) return R.string.ask_notifications_why;
    throw new IllegalArgumentException("no sentence for " + p);
  }

  /**
   * Whether Android's answer to the app's own request means refused for good (consistency rule
   * 18: recorded from the answer, never guessed): not granted, Android no longer offers a
   * rationale, and either it offered one just before (the second "Don't allow") or the app had
   * asked before (Android answered without showing anything, since a refusal already stood). A
   * first question dismissed (Back, or tapping outside) is not a refusal for good.
   */
  static boolean refusedForGood(boolean granted, boolean askedBefore, boolean rationaleBefore, boolean rationaleAfter) {
    return !granted && !rationaleAfter && (rationaleBefore || askedBefore);
  }

  /**
   * Whether Android would show its dialog for a permission: unless it was refused for good (as
   * recorded) and Android still offers no rationale. Having asked before is not enough: a single
   * refusal, a dismissed first question, or a permission allowed and later taken back (in
   * Android's settings, or by its reset for unused apps) all still let Android ask.
   */
  static boolean androidWillAsk(boolean refusedForGood, boolean rationaleNow) {
    return !(refusedForGood && !rationaleNow);
  }

  /**
   * Where Not now is remembered: per permission and per reason, so putting off one sentence never
   * hides another.
   */
  static String putOffKey(String p, For what) {
    return p + "/" + what.name();
  }
}
