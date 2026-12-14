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
    // cancelled (a stray tap outside must not answer it), and such a dialog ignores Escape: the
    // first press only cleared the button's focus. It handles Escape itself, closes, asks nothing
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

    System.out.println(failures == 0 ? "KeyboardTest: all passed" : "KeyboardTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
