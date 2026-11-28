// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

/**
 * Where a scrolling form scrolls so a refused field and the whole sentence under it are inside the
 * part a person can see: above the on-screen keyboard, whose height the page already leaves out
 * (Ui.pageWithBar pads for it). Plain Java, so the JVM checks use it.
 */
final class Reveal {
  private Reveal() {}

  /** Room kept above the field and below the sentence, so neither sits on an edge. */
  static final int MARGIN_DP = 16;

  /**
   * The scroll position that shows [top, bottom] of the content with margin around it, moving as
   * little as it can from scrollY: none when it is already shown. visible is the visible height,
   * max the furthest the form scrolls. When the span is taller than what's visible, the field
   * (top) is shown, never the sentence's end without its field.
   */
  static int scrollFor(int scrollY, int visible, int max, int top, int bottom, int margin) {
    int y = scrollY;
    if (bottom + margin > y + visible) y = bottom + margin - visible;
    if (top - margin < y) y = top - margin;
    return Math.max(0, Math.min(max, y));
  }
}
