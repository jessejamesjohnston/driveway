// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

/**
 * The field Enter (or the keyboard's Next) moves to: the next one in the form's order, which is
 * reading order (down the first column, then the second; FormViews.nextField). Plain Java, so the
 * JVM checks use it.
 */
final class FieldOrder {
  private FieldOrder() {}

  /** The index of the first usable field after from, or -1 (none, or from isn't a field). */
  static int after(int from, boolean[] usable) {
    if (from < 0) return -1;
    for (int i = from + 1; i < usable.length; i++) if (usable[i]) return i;
    return -1;
  }
}
