// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A refused field's sentence is read out once by a screen reader: exactly one of the field (its
 * state) and the line under it carries the sentence at a time. When focus is elsewhere (leaving
 * the field), the line says it as a polite live region and the field has no state; when the field
 * takes focus (Connect) or the form comes back after a theme change, the field's state says it
 * and the line is left out for a screen reader, so neither navigation nor a restore says it again.
 */
public final class RefusalLineTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  public static void main(String[] args) throws Exception {
    String server = Files.readString(Path.of("src/com/merrimentlabs/driveway/ServerActivity.java"));
    String mark = PermissionsTest.body(server, "private void markProblem(EditText field, String why, boolean fieldSays)");
    check(!mark.isEmpty(), "markProblem says which of the two carries the sentence (fieldSays)");
    check(mark.contains("field.setStateDescription(fieldSays ? why : null)"), "the field's state holds the sentence only when it is the one carrier");
    check(mark.contains("line.setImportantForAccessibility(fieldSays ? View.IMPORTANT_FOR_ACCESSIBILITY_NO : View.IMPORTANT_FOR_ACCESSIBILITY_YES)"),
        "the line is left out for a screen reader while the field carries it");
    check(mark.contains("line.setAccessibilityLiveRegion(fieldSays ? View.ACCESSIBILITY_LIVE_REGION_NONE : View.ACCESSIBILITY_LIVE_REGION_POLITE)"),
        "and announces only when it is the carrier");
    String restore = PermissionsTest.body(server, "private void restore(Kept k)");
    check(restore.contains("markProblem((EditText) inputs.get(m.getKey()), m.getValue(), true)"),
        "after a theme change the marks come back silently, carried by the field");
    String unmark = PermissionsTest.body(server, "private void unmark(EditText field)");
    check(unmark.contains("field.setStateDescription(null)") && unmark.contains("line.setVisibility(View.GONE)"),
        "unmark takes the sentence off both");
    System.out.println(failures == 0 ? "RefusalLineTest: all passed" : "RefusalLineTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
