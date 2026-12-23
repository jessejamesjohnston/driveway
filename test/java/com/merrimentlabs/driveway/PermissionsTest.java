// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

/**
 * Before each Android permission dialog Driveway can bring up, the sentence it shows first
 * (PermissionWhy.why): one for each permission the release asks for at run time (Nearby devices,
 * notifications), for what is about to happen (adding a server), saying
 * what the permission is for and what happens without it, from the real strings.xml.
 */
public final class PermissionsTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  private static final class MapStore implements UpdateCheck.Store {
    final Map<String, String> m = new HashMap<>();

    @Override
    public String get(String key) {
      return m.get(key);
    }

    @Override
    public void put(String key, String value) {
      m.put(key, value);
    }
  }

  /** The source of the method that starts with signature, through its closing brace at two spaces. */
  static String body(String source, String signature) {
    int at = source.indexOf(signature);
    if (at < 0) return "";
    int end = source.indexOf("\n  }\n", at);
    return source.substring(at, end < 0 ? source.length() : end);
  }

  public static void main(String[] args) throws Exception {
    Map<String, String> byName = new HashMap<>();
    for (StringStyleTest.Entry e : StringStyleTest.entries(new File(System.getProperty("driveway.strings", "res/values/strings.xml")))) {
      byName.put(e.name, e.text);
    }
    Map<Integer, String> text = new HashMap<>();
    for (Field f : R.string.class.getFields()) text.put(f.getInt(null), byName.get(f.getName()));

    String nearby = PermissionWhy.LOCAL_NETWORK, notify = PermissionWhy.NOTIFICATIONS;
    String n = text.get(PermissionWhy.why(nearby, PermissionWhy.For.ADDING));
    check(n.contains("Nearby devices") && n.contains("Without it"),
        "adding a server, Nearby devices: what it is for and what happens without it: " + n);
    String s = text.get(PermissionWhy.why(notify, PermissionWhy.For.ADDING));
    check(s.contains("notifications") && s.contains("Without them"),
        "adding a server, notifications: what they are for and what happens without them: " + s);
    for (String t : new String[] {n, s}) {
      check(t.startsWith("Next, Android asks"), "each sentence says Android's dialog comes next: " + t);
    }
    boolean threw = false;
    try {
      PermissionWhy.why("android.permission.CAMERA", PermissionWhy.For.ADDING);
    } catch (IllegalArgumentException e) {
      threw = true;
    }
    check(threw, "a permission with no sentence of its own is a mistake, not a dialog without a reason");
    // Every runtime permission the release asks for has a sentence: the two in the manifest.
    String manifest = new String(java.nio.file.Files.readAllBytes(java.nio.file.Path.of("AndroidManifest.xml")));
    for (String p : new String[] {nearby, notify}) {
      check(manifest.contains("\"" + p + "\""), "the manifest asks for " + p + ", which has a sentence");
    }
    check(!manifest.contains("CAMERA") && !manifest.contains("LOCATION") && !manifest.contains("NEARBY_WIFI"),
        "no other runtime permission is in the manifest without a sentence");
    // The install-time permissions, pinned: adding one is a decision (README, SECURITY, the privacy page).
    java.util.Set<String> listed = new java.util.TreeSet<>();
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("<uses-permission android:name=\"([^\"]+)\"").matcher(manifest);
    while (m.find()) listed.add(m.group(1));
    check(listed.equals(new java.util.TreeSet<>(java.util.List.of("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE",
        nearby, notify, "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
        "android.permission.RECEIVE_BOOT_COMPLETED"))), "the manifest's permissions are exactly the listed seven " + listed);
    String job = Files.readString(Path.of("src/com/merrimentlabs/driveway/UpdateJob.java"));
    check(job.contains(".setPersisted(true)") && manifest.contains("RECEIVE_BOOT_COMPLETED"),
        "the weekly update job is persisted across a restart, which needs RECEIVE_BOOT_COMPLETED");
    // Nearby devices: what is true without it. Local servers can't be found or opened; ones
    // reached over the internet still work. Not "at home", which a server at work also is not.
    check(n.contains("local network") && n.contains("over the internet") && !n.contains("at home"),
        "Nearby devices: local servers can't be found or opened, internet ones still work: " + n);

    // "Refused for good" is recorded from Android's answer to Driveway's own request,
    // never guessed from "asked before and no rationale now". Each case: what Android would do,
    // what turning the weekly switch on shows, and the note's action.
    // Never asked.
    boolean refused = false;
    check(PermissionWhy.androidWillAsk(refused, false), "never asked: Android would ask");
    check(new UpdateCheck.Ask(new MapStore()).switchedOn(false, PermissionWhy.androidWillAsk(refused, false)) == UpdateCheck.Shown.ASK,
        "never asked: the switch shows the sentence first");
    // Refused once: asked for the first time, Don't allow; Android now offers a rationale.
    refused = PermissionWhy.refusedForGood(false, false, false, true);
    check(!refused && PermissionWhy.androidWillAsk(refused, true), "refused once: not for good, Android would still ask");
    check(UpdateCheck.noteAction(PermissionWhy.androidWillAsk(refused, true)) == R.string.allow_notifications, "refused once: the note says Allow notifications");
    // Refused twice: asked before, a rationale before, Don't allow again; the rationale is gone.
    refused = PermissionWhy.refusedForGood(false, true, true, false);
    check(refused && !PermissionWhy.androidWillAsk(refused, false), "refused twice: for good, Android won't ask");
    check(UpdateCheck.noteAction(PermissionWhy.androidWillAsk(refused, false)) == R.string.open_settings, "refused twice: the note says Open Settings");
    check(new UpdateCheck.Ask(new MapStore()).switchedOn(false, PermissionWhy.androidWillAsk(refused, false)) == UpdateCheck.Shown.OFF_NOTE,
        "refused twice: the switch shows the note, no sentence");
    // Already refused before this version kept a record: asked before, and Android answers at
    // once without a dialog (no rationale before or after): for good from that answer.
    check(PermissionWhy.refusedForGood(false, true, false, false), "an answer with no dialog, after asking before, is for good");
    // Allowed, then taken back (in Android's settings, or its reset for unused apps).
    refused = PermissionWhy.refusedForGood(true, false, false, false);
    check(!refused && PermissionWhy.androidWillAsk(refused, false),
        "allowed then taken back: no refusal recorded, so Android would ask (asked before and no rationale isn't enough)");
    check(new UpdateCheck.Ask(new MapStore()).switchedOn(false, PermissionWhy.androidWillAsk(refused, false)) == UpdateCheck.Shown.ASK
        && UpdateCheck.noteAction(PermissionWhy.androidWillAsk(refused, false)) == R.string.allow_notifications,
        "allowed then taken back: the sentence when the switch goes on, and Allow notifications in the note");
    // The first question dismissed with Back: denied, no rationale before or after, but nothing refused.
    refused = PermissionWhy.refusedForGood(false, false, false, false);
    check(!refused && PermissionWhy.androidWillAsk(refused, false), "first question dismissed with Back: not a refusal, Android would ask");
    check(UpdateCheck.noteAction(PermissionWhy.androidWillAsk(refused, false)) == R.string.allow_notifications, "dismissed: the note says Allow notifications");
    // Not now: Android was never asked.
    UpdateCheck.Ask notNowAsk = new UpdateCheck.Ask(new MapStore());
    notNowAsk.switchedOn(false, PermissionWhy.androidWillAsk(false, false));
    notNowAsk.notNow();
    check(notNowAsk.offNote(true, false) && UpdateCheck.noteAction(PermissionWhy.androidWillAsk(false, false)) == R.string.allow_notifications,
        "Not now: the note, with Allow notifications");
    check(!PermissionWhy.refusedForGood(true, true, true, false), "granted is never refused");

    // Wiring: every request goes through Permissions.request (which notes what came before), every
    // answer through recordAnswer, and canAsk reads the record (cleared once granted). This also
    // serves the add-a-server asks (Nearby devices and notifications).
    String permsSrc = Files.readString(Path.of("src/com/merrimentlabs/driveway/Permissions.java"));
    String canAsk = body(permsSrc, "  static boolean canAsk(");
    check(canAsk.contains("PermissionWhy.androidWillAsk(") && canAsk.contains("granted(a, p) && s.getBoolean(p + REFUSED, false)")
        && !canAsk.contains("!asked(a).getBoolean(p, false) ||"), "canAsk reads the recorded answer, clears it once granted, and no longer guesses");
    check(body(permsSrc, "  static void recordAnswer(").contains("PermissionWhy.refusedForGood("), "recordAnswer records from the answer");
    for (String a : new String[] {"MainActivity", "ServerActivity", "SettingsActivity"}) {
      String src = Files.readString(Path.of("src/com/merrimentlabs/driveway/" + a + ".java"));
      check(body(src, "  public void onRequestPermissionsResult(").contains("Permissions.recordAnswer(this, permissions, results)"),
          a + " records every answer");
      check(!src.contains(".requestPermissions("), a + " asks only through Permissions.request");
    }

    // Open Settings after a refusal for good: for notifications it opens Driveway's notification
    // settings page, wherever the button is (the Permissions card, the note under the updates
    // row); for Nearby devices, which has no page of its own, App info.
    String allow = body(permsSrc, "  static void allow(");
    int toNotifications = allow.indexOf("notificationSettings(a)"), toAppInfo = allow.indexOf("appInfo(a)");
    check(allow.contains("NOTIFICATIONS.equals(missing.get(0))") && toNotifications > 0 && toNotifications < toAppInfo,
        "Open Settings for notifications opens the notification settings page, for anything else App info");
    String page = body(permsSrc, "  static void notificationSettings(");
    check(page.contains("Settings.ACTION_APP_NOTIFICATION_SETTINGS") && page.contains("Settings.EXTRA_APP_PACKAGE, a.getPackageName()"),
        "the notification settings page is Driveway's own");
    int missing = page.indexOf("catch (android.content.ActivityNotFoundException e)");
    check(missing > page.indexOf("startActivity(") && page.indexOf("appInfo(a);") > missing,
        "a device without the notification settings page gets App info");
    String settingsSrc = Files.readString(Path.of("src/com/merrimentlabs/driveway/SettingsActivity.java"));
    check(body(settingsSrc, "  private View permissionRow(").contains("Permissions.allow(this, ASK_NOTIFY, Manifest.permission.POST_NOTIFICATIONS)")
        && body(settingsSrc, "  private View notificationsOffNote()").contains("Permissions.notificationSettings(this)")
        && !settingsSrc.contains("ACTION_APP_NOTIFICATION_SETTINGS"),
        "both Open Settings buttons for notifications on the Settings page open the same page");

    // Not now is remembered per permission.
    check(!PermissionWhy.putOffKey(nearby, PermissionWhy.For.ADDING).equals(PermissionWhy.putOffKey(notify, PermissionWhy.For.ADDING)),
        "and apart for each permission");
    String perms = Files.readString(Path.of("src/com/merrimentlabs/driveway/Permissions.java"));
    check(perms.contains("putBoolean(PermissionWhy.putOffKey(p, what), true)") && perms.contains("getBoolean(PermissionWhy.putOffKey(p, what), false)")
        && !perms.contains("putOffNotes(a).edit().putBoolean(p, ") && !perms.contains("putOffNotes(c).getBoolean(p, "),
        "Permissions writes and reads Not now by PermissionWhy.putOffKey, not by the permission alone");
    String main = Files.readString(Path.of("src/com/merrimentlabs/driveway/MainActivity.java"));
    check(main.contains("Permissions.putOff(this, p, PermissionWhy.For.ADDING)"),
        "adding a server checks Not now for its own reason");

    // Look for servers on the add screen: the same sentence first as adding a server, every time
    // it is tapped (Not now while adding doesn't silence a button the person chose), and after a
    // refusal for good the button says Open Settings and opens App info.
    String server = Files.readString(Path.of("src/com/merrimentlabs/driveway/ServerActivity.java"));
    String look = body(server, "private void renderFound()");
    check(look.contains("Permissions.explainThenAsk(this, MainActivity.LOCAL_NETWORK, PermissionWhy.For.ADDING, ASK_LOOK"),
        "Look for servers says why first, as adding a server does");
    check(look.contains("Permissions.allowLabel(this, MainActivity.LOCAL_NETWORK, R.string.look_for_servers)"),
        "Look for servers is labeled Open Settings once Nearby devices was refused for good");
    check(look.contains("Permissions.appInfo(this)") && !look.contains("Permissions.allow("),
        "after a refusal for good it opens App info, and never Android's dialog without the sentence");
    check(!look.contains("putOff"), "a tap on Look for servers isn't silenced by an earlier Not now");
    check(!server.contains("Permissions.allow("), "nothing else in ServerActivity.java asks without the sentence");
    System.out.println(failures == 0 ? "PermissionsTest: all passed" : "PermissionsTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
