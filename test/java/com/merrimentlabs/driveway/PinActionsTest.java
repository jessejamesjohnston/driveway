// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Home screen: on a phone, Add a server and Open Files sit in the bar pinned above the system bar,
 * so they never scroll away however long the server list is (app-standard consistency rule 6).
 * On a window wide enough for two columns of server cards (tablet, laptop, an unfolded foldable)
 * they stay inline after the list, as before. The breakpoint is the cards' own (GridRows.columns).
 * tools/pinned-actions.sh checks the real layout on an emulator.
 */
public final class PinActionsTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  public static void main(String[] args) throws Exception {
    // Window widths in dp, as a person holds the device.
    check(HomeLayout.pinnedAt(360, 1f), "a 360 dp phone: pinned");
    check(HomeLayout.pinnedAt(412, 1f), "a tall phone (412 x 915 dp): pinned");
    check(HomeLayout.pinnedAt(360, 2f), "a 360 dp phone at 200% text: pinned");
    check(HomeLayout.pinnedAt(411, 1f), "a folded Fold (1080 px at 420 dpi): pinned");
    check(!HomeLayout.pinnedAt(673, 1f), "an unfolded Fold: inline, as before");
    check(!HomeLayout.pinnedAt(800, 1f) && !HomeLayout.pinnedAt(1280, 1f), "a tablet, portrait or landscape: inline, as before");
    check(!HomeLayout.pinnedAt(1040, 1f), "a laptop window at its default size: inline, as before");
    // The same breakpoint as the cards: pinned exactly when they fit one column.
    for (int w = 300; w <= 1400; w += 7) {
      for (float s : new float[] {1f, 1.3f, 2f}) {
        int side = w < 600 ? 16 : 24, inner = Math.min(w, 1040) - 2 * side;
        boolean one = GridRows.columns(inner, HomeLayout.CARD_COLUMN_DP, HomeLayout.GAP_DP, s, 2) == 1;
        if (one != HomeLayout.pinnedAt(w, s)) check(false, "pinned exactly when the cards are one column, at " + w + " dp, text " + s);
      }
    }
    check(GridRows.columns(380, 264, 12, 1f, 2) == 1 && GridRows.columns(600, 264, 12, 1f, 2) == 2
        && GridRows.columns(600, 264, 12, 2f, 2) == 1, "the cards' columns: one under two widths, two at 600, one again at 200% text");

    String main = Files.readString(Path.of("src/com/merrimentlabs/driveway/MainActivity.java"));
    check(main.contains("Ui.pageWithBar(this, WIDE_PAGE)"), "the home screen has the pinned bar (the list scrolls above it, its last card never under it)");
    String place = PermissionsTest.body(main, "private void placeActions(boolean pin)");
    check(place.contains("page.bar.addView(actions") && place.contains("col.addView(actions"),
        "the same buttons move between the bar and the list, never copied");
    check(main.contains("HomeLayout.pinned(") && main.contains("CARD_COLUMN = HomeLayout.CARD_COLUMN_DP"),
        "decided by the cards' breakpoint, from the column's real width");
    String layouts = Files.readString(Path.of("src/com/merrimentlabs/driveway/Layouts.java"));
    check(PermissionsTest.body(layouts.substring(layouts.indexOf("static final class Grid ")), "protected void onMeasure(").contains("GridRows.columns("),
        "the grid uses the same column rule");
    System.out.println(failures == 0 ? "PinActionsTest: all passed" : "PinActionsTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
