// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

/**
 * Where a row of buttons goes (Layouts.Flow): side by side from the start, wrapping onto a new
 * line when the next one doesn't fit. With lastAtEnd, the last button sits flush with the end
 * instead, on its line (the phone's pinned bar: Add a server at the start, Open Files at the end,
 * each keeping its side when large text puts them on two lines). Plain Java, so the JVM checks
 * use it.
 */
final class FlowLines {
  private FlowLines() {}

  /**
   * For buttons of the given widths in avail (Integer.MAX_VALUE for no limit) with gap between:
   * each one's offset from the start edge ([0]) and its line, from 0 ([1]).
   */
  static int[][] place(int[] widths, int avail, int gap, boolean lastAtEnd) {
    int n = widths.length;
    int[] x = new int[n], line = new int[n];
    int at = 0, ln = 0;
    for (int i = 0; i < n; i++) {
      if (at > 0 && (long) at + gap + widths[i] > avail) {
        ln++;
        at = 0;
      }
      if (at > 0) at += gap;
      x[i] = at;
      line[i] = ln;
      at += widths[i];
    }
    if (lastAtEnd && n > 0 && avail != Integer.MAX_VALUE) x[n - 1] = Math.max(x[n - 1], avail - widths[n - 1]);
    return new int[][] {x, line};
  }
}
