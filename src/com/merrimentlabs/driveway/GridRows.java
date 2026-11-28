// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

/**
 * The height each card in a grid is given: the tallest in its row, so cards side by side line up
 * at the bottom as well as the top (Layouts.Grid). Plain Java, so the JVM checks use it.
 */
final class GridRows {
  private GridRows() {}

  /** For cards in reading order measured at their natural heights, the height of each card's row. */
  static int[] heights(int[] measured, int columns) {
    int[] out = new int[measured.length];
    for (int start = 0; start < measured.length; start += columns) {
      int end = Math.min(measured.length, start + columns), tallest = 0;
      for (int i = start; i < end; i++) tallest = Math.max(tallest, measured[i]);
      for (int i = start; i < end; i++) out[i] = tallest;
    }
    return out;
  }

  /**
   * How many columns a grid makes in availPx: as many as fit at least minColumnPx each, with gapPx
   * between, at most maxColumns. Large text widens the columns (up to 1.5 times) to stay readable.
   */
  static int columns(int availPx, int minColumnPx, int gapPx, float fontScale, int maxColumns) {
    float scale = Math.max(1f, fontScale);
    int min = Math.round(minColumnPx * Math.min(scale, 1.5f));
    return Math.max(1, Math.min(maxColumns, (availPx + gapPx) / (min + gapPx)));
  }
}
