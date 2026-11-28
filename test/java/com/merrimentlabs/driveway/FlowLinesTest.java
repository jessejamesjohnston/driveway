// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The phone's pinned bar on the home screen: Add a server at the start, Open Files with its end
 * edge on the bar's end padding (the cards' 16 dp margin), on one row or, when 200% text wraps
 * them, each on its own row keeping its side (FlowLines.place with lastAtEnd). In a wide window
 * the buttons stay inline, side by side from the start, as before. Widths in dp (density 1).
 */
public final class FlowLinesTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  public static void main(String[] args) throws Exception {
    int gap = 4, add = 160, files = 130;
    for (int window : new int[] {360, 412}) {
      int inner = window - 2 * 16; // the bar's padding: 16 dp each side under 600 dp
      int[][] p = FlowLines.place(new int[] {add, files}, inner, gap, true);
      check(p[0][0] == 0, window + " dp: Add a server at the start");
      check(p[0][1] + files == inner && p[1][1] == 0, window + " dp: Open Files' end edge on the bar's end padding, same row (" + (p[0][1] + files) + " of " + inner + ")");
    }
    // 200% text at 360 dp: the two don't fit side by side.
    int[][] big = FlowLines.place(new int[] {290, 220}, 328, gap, true);
    check(big[0][0] == 0 && big[1][0] == 0, "200% text: Add a server at the start of the first row");
    check(big[1][1] == 1 && big[0][1] + 220 == 328, "200% text: Open Files on the second row, at its end");
    // Wide window: inline, side by side from the start, unchanged.
    int[][] wide = FlowLines.place(new int[] {add, files}, 992, gap, false);
    check(wide[0][0] == 0 && wide[0][1] == add + gap && wide[1][1] == 0, "wide window: side by side from the start, as before");
    check(FlowLines.place(new int[] {400}, 328, gap, true)[0][0] == 0, "a button wider than the bar stays at the start");

    String main = Files.readString(Path.of("src/com/merrimentlabs/driveway/MainActivity.java"));
    String place = PermissionsTest.body(main, "private void placeActions(boolean pin)");
    check(place.contains("actions.setLastAtEnd(HomeLayout.endsApart(pin, actions.getChildCount()))"), "pinned: Open Files to the end; inline: as before");
    String layouts = Files.readString(Path.of("src/com/merrimentlabs/driveway/Layouts.java"));
    String flow = layouts.substring(layouts.indexOf("static final class Flow "), layouts.indexOf("static final class Split "));
    check(flow.contains("FlowLines.place(") && flow.contains("rtl ?"), "Flow lays out with FlowLines, mirrored right to left");
    System.out.println(failures == 0 ? "FlowLinesTest: all passed" : "FlowLinesTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
