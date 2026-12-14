// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Keyboard paths the screens take, read from their source (the views themselves need a device; the
 * walk checks them there).
 */
public final class KeyboardTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  public static void main(String[] args) throws Exception {
    // Escape closes the sentence before a permission dialog in one press. The dialog can't be
    // cancelled (a stray tap outside must not answer it), and such a dialog ignores Escape: a press
    // only clears the focused button's focus. It handles Escape itself, closes, asks nothing
    // and remembers nothing, and the add flow starts over next time (its round of asks cleared).
    String perms = Files.readString(Path.of("src/com/merrimentlabs/driveway/Permissions.java"));
    String explain = PermissionsTest.body(perms, "  static void explainThenAsk(Activity a, String p, PermissionWhy.For what, int requestCode, Runnable notNow,");
    check(explain.contains("setOnKeyListener(") && explain.contains("KEYCODE_ESCAPE"), "the sentence's dialog answers Escape itself");
    int up = explain.indexOf("ACTION_UP");
    check(up >= 0 && explain.indexOf("d.dismiss()", up) > up && explain.indexOf("closed.run()", up) > up,
        "on its release Escape closes the dialog and tells the caller, once");
    int esc = explain.indexOf("KEYCODE_ESCAPE");
    String escape = esc < 0 ? "" : explain.substring(esc);
    check(esc >= 0 && !escape.contains("request(") && !escape.contains("putOffNotes("), "Escape asks Android nothing and records no Not now");
    String main = Files.readString(Path.of("src/com/merrimentlabs/driveway/MainActivity.java"));
    check(main.contains("() -> withPermissions(then), askedThisRound::clear)"),
        "closing it with Escape ends the round of asks, so the next Add a server asks from the start");

    // Settings, the updates row: after Not now, or Android's answer to Continue ("Don't allow"),
    // keyboard focus lands on what replaced the sentence: the note's Allow notifications (or Open
    // Settings), or the switch when nothing replaced it (notifications allowed). What is under the
    // row is rebuilt on every return to the window, so a rebuild keeps focus there too, instead of
    // dropping it to the top of the page. A plain visit or a check never moves focus.
    UpdateCheck.FocusTo none = UpdateCheck.FocusTo.NOTHING;
    check(UpdateCheck.focusAfter(false, true, false, true) == UpdateCheck.FocusTo.NOTE, "Not now, the note shows: focus on its action");
    check(UpdateCheck.focusAfter(false, true, false, false) == UpdateCheck.FocusTo.SWITCH, "allowed, nothing under the row: focus on the switch");
    check(UpdateCheck.focusAfter(true, false, false, true) == UpdateCheck.FocusTo.NOTE, "the note rebuilt while focused: focus stays on its action");
    check(UpdateCheck.focusAfter(true, false, true, false) == UpdateCheck.FocusTo.SENTENCE, "the sentence rebuilt while focused: focus stays in it");
    check(UpdateCheck.focusAfter(false, false, false, true) == none && UpdateCheck.focusAfter(false, false, true, false) == none,
        "a visit or a check that rebuilds it without focus there moves nothing");
    String settings = Files.readString(Path.of("src/com/merrimentlabs/driveway/SettingsActivity.java"));
    String ask = PermissionsTest.body(settings, "private View askNotifications()");
    check(ask.split("answered = true", -1).length - 1 == 2, "Not now and Continue each mark the sentence answered");
    String show = PermissionsTest.body(settings, "private void showUpdates()");
    int had = show.indexOf("underUpdates.hasFocus()"), cleared = show.indexOf("underUpdates.removeAllViews()");
    check(had >= 0 && cleared > had, "showUpdates reads whether focus was under the row before it rebuilds it");
    check(show.contains("UpdateCheck.focusAfter(") && show.contains("requestFocus()"), "and then puts focus where focusAfter says");
    int onNotNow = show.indexOf("askNotNow.hasFocus()");
    check(onNotNow >= 0 && onNotNow < cleared && show.contains("(onNotNow ? askNotNow : askFocus).requestFocus()"),
        "a rebuilt sentence keeps focus on the button that had it, so Enter never turns Not now into Continue");

    System.out.println(failures == 0 ? "KeyboardTest: all passed" : "KeyboardTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
