// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

/**
 * The keyboard's Tab order while the message bar shows (consistency rule 35): the bar sits at the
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
}
