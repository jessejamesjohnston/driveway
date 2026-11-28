// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Cards in one row of a grid are the same height (GridRows.heights): the tallest card's height
 * for each card in its row. Found on a folded Fold (1080x2520, two columns): the SFTP card was
 * shorter than the SMB card beside it, because its few words took fewer lines.
 */
public final class GridRowsTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  public static void main(String[] args) throws Exception {
    // A computer's kinds on a folded Fold, two columns: SMB, SFTP / WebDAV, NFS (heights in px).
    int[] h = GridRows.heights(new int[] {420, 378, 378, 420}, 2);
    check(Arrays.equals(h, new int[] {420, 420, 420, 420}), "the folded Fold: each row's cards are as tall as its tallest: " + Arrays.toString(h));
    check(Arrays.equals(GridRows.heights(new int[] {300, 200, 250}, 2), new int[] {300, 300, 250}),
        "a last row with one card keeps its own height");
    check(Arrays.equals(GridRows.heights(new int[] {300, 200, 250}, 1), new int[] {300, 200, 250}),
        "one column: each card as it is");
    check(Arrays.equals(GridRows.heights(new int[] {1, 2, 3, 4}, 4), new int[] {4, 4, 4, 4}), "four in a row");
    check(GridRows.heights(new int[0], 2).length == 0, "no cards");
    String layouts = Files.readString(Path.of("src/com/merrimentlabs/driveway/Layouts.java"));
    String measure = PermissionsTest.body(layouts.substring(layouts.indexOf("static final class Grid ")), "protected void onMeasure(");
    check(measure.contains("GridRows.heights(") && measure.contains("MeasureSpec.makeMeasureSpec(rows[") && measure.contains("MeasureSpec.EXACTLY"),
        "the grid measures each card again at its row's height");
    System.out.println(failures == 0 ? "GridRowsTest: all passed" : "GridRowsTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
