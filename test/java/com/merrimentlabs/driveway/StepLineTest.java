// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Add a server's "Step N of 3" line starts on the same edge as the section labels under it
 * (Ui.heading's 4dp start padding), on every step that shows it.
 */
public final class StepLineTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  /** The start padding, in dp, a setPadding or setPaddingRelative call in this source gives. */
  static int startPadding(String source) {
    Matcher m = Pattern.compile("setPadding(?:Relative)?\\((\\w+\\.)?dp\\(\\w+, (\\d+)\\)|setPadding(?:Relative)?\\((0),").matcher(source);
    if (!m.find()) return -1;
    return Integer.parseInt(m.group(2) != null ? m.group(2) : m.group(3));
  }

  public static void main(String[] args) throws Exception {
    String ui = Files.readString(Path.of("src/com/merrimentlabs/driveway/Ui.java"));
    String server = Files.readString(Path.of("src/com/merrimentlabs/driveway/ServerActivity.java"));
    int heading = startPadding(PermissionsTest.body(ui, "static TextView heading("));
    int step = startPadding(PermissionsTest.body(server, "private TextView stepLine(int n)"));
    check(heading == 4, "a section label starts 4dp in");
    check(step == heading, "the step line starts " + step + "dp in, on the section labels' edge (" + heading + "dp)");
    int uses = server.split("stepLine\\(", -1).length - 2;
    check(uses == 5, "every step shows it through stepLine (" + uses + " places)");
    // On step 2 the server kind's one line sits right under the step line: the same edge.
    check(!server.contains("form.addView(Ui.secondary(this, k.blurb"), "the form's line about the kind is not a bare Ui.secondary at the column's edge");
    int blurbs = server.split("form.addView\\(introLine\\(k.blurb", -1).length - 1;
    check(blurbs == 2, "both forms show it through introLine (" + blurbs + " of 2)");
    check(startPadding(PermissionsTest.body(server, "private TextView introLine(String s)")) == heading, "introLine starts on the section labels' edge");
    System.out.println(failures == 0 ? "StepLineTest: all passed" : "StepLineTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
