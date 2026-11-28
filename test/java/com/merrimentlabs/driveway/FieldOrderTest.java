// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Enter (or the keyboard's Next) in a form field moves to the next field in reading order: down the
 * first column, then the second (Name in Files, Server, User name, Password on the two-column SFTP
 * form). Android's own choice goes to the nearest field below, which on a tablet in landscape is
 * Password in the other column, skipping User name. FieldOrder.after picks the next field the
 * person can type in, in the form's order.
 */
public final class FieldOrderTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  public static void main(String[] args) throws Exception {
    // The SFTP form's fields in the form's order: Name in Files, Server (first column), User name,
    // Password (second column).
    boolean[] all = {true, true, true, true};
    check(FieldOrder.after(1, all) == 2, "Server, then User name (not Password)");
    check(FieldOrder.after(0, all) == 1 && FieldOrder.after(2, all) == 3, "Name in Files, then Server; User name, then Password");
    check(FieldOrder.after(3, all) == -1, "after the last field, Android's own next (the buttons)");
    check(FieldOrder.after(1, new boolean[] {true, true, false, true}) == 3, "a hidden or locked field is skipped");
    check(FieldOrder.after(-1, all) == -1, "a field not in the form: Android's own next");

    String views = Files.readString(Path.of("src/com/merrimentlabs/driveway/FormViews.java"));
    String field = PermissionsTest.body(views, "static EditText field(");
    check(field.contains("setOnEditorActionListener") && field.contains("EditorInfo.IME_ACTION_NEXT")
        && field.contains("KeyEvent.KEYCODE_ENTER") && field.contains("nextField("),
        "every form field moves on, for the keyboard's Next and for Enter, with FieldOrder");
    String next = PermissionsTest.body(views, "static EditText nextField(");
    check(next.contains("FieldOrder.after("), "the next field comes from FieldOrder, in the form's order");
    System.out.println(failures == 0 ? "FieldOrderTest: all passed" : "FieldOrderTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
