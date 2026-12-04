// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

/**
 * The Material 3 switch's measurements, in dp, as {@link M3Switch} draws it and as the other
 * Merriment Labs apps show it (Compose's Material 3 Switch): a 52 by 32 fully rounded track; a
 * 16dp thumb when off, 24dp when on, 28dp while pressed. Plain Java, so the layout test
 * (SwitchLayoutTest) checks what is drawn, not only the view's box.
 *
 * <p>Placement (consistency rule 35): the switch's DRAWN end edge meets the other rows' trailing
 * icons' drawn edge. Those icons (Ui.external) are 24dp boxes at a card row's 8dp end padding, and
 * the glyph's ink stops 3dp short of its box; the switch's end margin is that gap. The chevron
 * aligns by its box, not its ink (see CHEVRON).
 */
final class SwitchSpec {
  private SwitchSpec() {}

  static final float TRACK_WIDTH = 52, TRACK_HEIGHT = 32;
  static final float THUMB_OFF = 16, THUMB_ON = 24, THUMB_PRESSED = 28;
  /** The off track's outline. */
  static final float OUTLINE = 2;
  /** The view is the track's width and a 48dp touch target tall. */
  static final float VIEW_WIDTH = TRACK_WIDTH, VIEW_HEIGHT = 48;

  /** A card row's end padding when it has a trailing view (Ui.cardRow), shared by the updates row. */
  static final float ROW_END_PADDING = 8;
  /**
   * The trailing "opens in browser" icon's box (Ui.external). Ui.cardRow lays a trailing view out
   * at its own size, so the box is the vector's intrinsic 24dp (the 20 Ui.external asks for is
   * replaced).
   */
  static final float TRAILING_ICON = 24;
  /** Where the ic_open_in_new glyph's ink ends, in its 960-unit viewport (its path's largest x). */
  static final float TRAILING_INK_END = 840, VIEWPORT = 960;

  /**
   * The "opens a page" chevron (Ui.chevron): a 24dp box on the same end edge as the other trailing
   * icons' boxes, as in the other Merriment Labs apps. Its narrower glyph ends further in; that gap
   * is the glyph's shape and is left alone (aligning ink across different glyphs would put
   * Driveway out of line with the family).
   */
  static final float CHEVRON = 24;

  /** The gap between the trailing icon's box end and its ink. */
  static float trailingInkInset() {
    return TRAILING_ICON * (VIEWPORT - TRAILING_INK_END) / VIEWPORT;
  }

  /** The switch's end margin, so its drawn track ends where the trailing icons' ink does. */
  static float endMargin() {
    return trailingInkInset();
  }

  /** The track's bounds inside a view of w by h: {left, top, right, bottom}, centered. */
  static float[] track(float w, float h) {
    float left = (w - TRACK_WIDTH) / 2, top = (h - TRACK_HEIGHT) / 2;
    return new float[] {left, top, left + TRACK_WIDTH, top + TRACK_HEIGHT};
  }

  /** The thumb's diameter for a state. */
  static float thumb(boolean checked, boolean pressed) {
    if (pressed) return THUMB_PRESSED;
    return checked ? THUMB_ON : THUMB_OFF;
  }

  /**
   * The thumb's center x in a view of width w, at position 0 (off) to 1 (on): its center sits
   * half the track's height in from the track's ends, so a 24dp thumb has 4dp around it. Off is
   * at the start and on at the end, so in a right-to-left layout on is at the left, as the
   * platform switch mirrors.
   */
  static float thumbCenterX(float w, float position, boolean rtl) {
    float[] t = track(w, VIEW_HEIGHT);
    float left = t[0] + TRACK_HEIGHT / 2, right = t[2] - TRACK_HEIGHT / 2;
    return left + (right - left) * (rtl ? 1 - position : position);
  }

  /**
   * In a right-to-left layout the row mirrors, and so do the trailing icons (autoMirrored: the
   * arrow and the chevron point the reading direction), so the gap to their ink at the left is
   * the same as at the right.
   */
  static float trailingInkInsetRtl() {
    return trailingInkInset();
  }
}
