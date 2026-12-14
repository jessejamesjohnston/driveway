// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The home screen keeps the family's page column: at most 720dp including its 24dp sides, so its
 * content (the title, the servers, the empty state, the buttons) is at most 672dp wide and centered,
 * as on Driveway's own Add screens and Settings, however wide the window. Widths in dp.
 */
public final class HomeColumnTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  /** The home column's content width in a window this wide, as Ui.pageWithBar lays it out. */
  private static int content(int windowDp) {
    int side = windowDp < 600 ? 16 : 24;
    return Math.min(windowDp, HomeLayout.PAGE_DP) - 2 * side;
  }

  public static void main(String[] args) throws Exception {
    // The windows the walk measured: an opened Fold upright and sideways, a tablet sideways, a laptop.
    for (int w : new int[] {859, 930, 1280, 1920}) {
      check(content(w) <= 672, "a " + w + "dp window: the home content is " + content(w) + "dp, at most 672");
    }
    check(content(720) == 672, "from a 720dp window on, the content is the full 672dp");
    check(content(360) == 328, "a phone keeps its 16dp sides");
    // Two columns of cards still fit at normal text size, so the buttons stay inline beside each
    // other on a wide window. Above 125% text two columns no longer fit 672dp: the cards take one
    // column and the buttons the pinned bar, so they never scroll away however long the list.
    check(!HomeLayout.pinnedAt(1280, 1f) && !HomeLayout.pinnedAt(1280, 1.25f), "a wide window at up to 125% text: two columns, buttons inline");
    check(HomeLayout.pinnedAt(1280, 1.3f) && HomeLayout.pinnedAt(1280, 2f), "above 125% text: one column, buttons pinned");
    String ui = Files.readString(Path.of("src/com/merrimentlabs/driveway/Ui.java"));
    String page = PermissionsTest.body(ui, "static Page pageWithBar(");
    check(page.contains("Gravity.CENTER_HORIZONTAL") && page.contains("Math.min(inner, dp(a, maxDp))"),
        "the column is centered in the window and capped at the width it is given");

    // The empty state is centered as a whole, as the other apps' empty states are: the house,
    // "No servers yet" and the sentence under it. Ui.text aligns lines to the start edge, and a
    // text alignment wins over gravity, so each line sets its alignment itself.
    check(PermissionsTest.body(ui, "static TextView text(").contains("setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START)"),
        "Ui.text starts lines at the start edge (which beats a centered gravity)");
    String main = Files.readString(Path.of("src/com/merrimentlabs/driveway/MainActivity.java"));
    String empty = PermissionsTest.body(main, "private LinearLayout emptyState()");
    check(empty.contains("box.setGravity(Gravity.CENTER_HORIZONTAL)"), "the empty state's house is centered");
    int centered = empty.split("setTextAlignment\\(View.TEXT_ALIGNMENT_CENTER\\)", -1).length - 1;
    check(centered == 2, "its title and its sentence are centered too (" + centered + " of 2 lines)");
    System.out.println(failures == 0 ? "HomeColumnTest: all passed" : "HomeColumnTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
