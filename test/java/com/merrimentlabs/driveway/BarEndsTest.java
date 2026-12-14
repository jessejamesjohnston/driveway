// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

/**
 * A pinned bottom bar with exactly two buttons, on a phone, puts the first at the start and the
 * second with its end edge on the bar's end padding (HomeLayout.endsApart, laid out by
 * FlowLines): the home screen's Add a server / Open Files, and the connect screen's Back to details
 * / Save anyway. One button, three, or a wide window: side by side from the start, as before.
 * Widths in dp at density 1; the bar's padding is 16 dp each side under 600 dp.
 */
public final class BarEndsTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  /** The second button's end edge in a bar of a window this wide, as the screen decides. */
  private static int secondEnd(int windowDp, float text, int first, int second) {
    int inner = windowDp - 2 * (windowDp < 600 ? 16 : 24);
    boolean apart = HomeLayout.endsApart(HomeLayout.pinned(Math.min(inner, HomeLayout.PAGE_DP - 48), 1f, text), 2);
    int[][] p = FlowLines.place(new int[] {first, second}, inner, 4, apart);
    return p[0][1] + second;
  }

  public static void main(String[] args) {
    // Connect screen, 360 dp: Back to details (filled) and Save anyway (text).
    check(secondEnd(360, 1f, 170, 120) == 328, "connect screen, 360 dp: Save anyway's end edge on the bar's end padding");
    check(secondEnd(412, 1f, 170, 120) == 380, "connect screen, 412 dp: the same");
    // Home screen, 360 dp: Add a server and Open Files.
    check(secondEnd(360, 1f, 160, 130) == 328, "home screen, 360 dp: Open Files' end edge on the bar's end padding");
    // 200% text at 360 dp wraps them; the second keeps its end, as on the home screen.
    int[][] big = FlowLines.place(new int[] {300, 220}, 328, 4, HomeLayout.endsApart(HomeLayout.pinned(328, 1f, 2f), 2));
    check(big[1][1] == 1 && big[0][1] + 220 == 328, "200% text: Save anyway on the second row, at its end");
    // Not apart: one button (connecting), three, or a wide window.
    check(!HomeLayout.endsApart(true, 1) && !HomeLayout.endsApart(true, 3), "one button or three: from the start, as before");
    check(secondEnd(1280, 1f, 170, 120) == 170 + 4 + 120, "a wide window: side by side from the start, as before");
    check(!HomeLayout.endsApart(false, 2), "not a phone: as before");
    System.out.println(failures == 0 ? "BarEndsTest: all passed" : "BarEndsTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
