// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

/**
 * The keyboard's Tab order while the message bar shows: the bar sits at the
 * bottom of the page, but its controls are the next stops after the row that asked ("Check for
 * updates"), before the switch and the rows below. Plain Java, so the JVM checks read the order.
 */
final class FocusChain {
  private FocusChain() {}

  /**
   * The forward links, as {from, to} view ids: before, then each of controls in order ("View
   * release" when present, then Close), then after. Shift+Tab follows them backward (Android finds
   * the view whose next-forward is the focused one).
   */
  static int[][] links(int before, int[] controls, int after) {
    int[][] out = new int[controls.length + 1][];
    int from = before;
    for (int i = 0; i < controls.length; i++) {
      out[i] = new int[] {from, controls[i]};
      from = controls[i];
    }
    out[controls.length] = new int[] {from, after};
    return out;
  }

  /** What {@link #inCard} answers besides a row: leave focus alone, or the first control after the card. */
  static final int NOWHERE = -1, AFTER_CARD = -2;

  /**
   * Where focus goes once a card of permission rows was rebuilt, given the row whose button had
   * it (-1 for none) and which rows have a button now: that row's button, else the next row's
   * that has one, else the first control after the card. A rebuilt view drops focus to the top of
   * the page otherwise.
   */
  static int inCard(int focusedRow, boolean[] rowHasButton) {
    if (focusedRow < 0) return NOWHERE;
    for (int i = focusedRow; i < rowHasButton.length; i++) {
      if (rowHasButton[i]) return i;
    }
    return AFTER_CARD;
  }
}
