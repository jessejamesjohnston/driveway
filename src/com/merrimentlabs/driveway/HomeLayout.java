// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

/**
 * Where the home screen's Add a server and Open Files go: in the bar pinned above the system bar
 * when the server cards fit only one column (a phone, a folded foldable, large text), so they
 * never scroll away however long the list gets; inline after the list when the cards make two
 * columns (tablet, laptop, unfolded foldable). Plain Java, so the JVM checks use it.
 */
final class HomeLayout {
  private HomeLayout() {}

  /** The server cards' narrowest column and the gap between cards, in dp. */
  static final int CARD_COLUMN_DP = 264;
  static final int GAP_DP = 12;
  /**
   * The home page's widest column, in dp, side padding included: the family's page column, as on
   * the Add screens and Settings, so the content is at most 672dp. Two columns of cards still fit
   * in it at normal text size.
   */
  static final int PAGE_DP = 720;

  /** For the page column's inner width in pixels: whether the buttons sit in the pinned bar. */
  static boolean pinned(int columnPx, float density, float fontScale) {
    return GridRows.columns(columnPx, Math.round(CARD_COLUMN_DP * density), Math.round(GAP_DP * density), fontScale, 2) == 1;
  }

  /**
   * The same for a window windowDp wide: the page's column is at most PAGE_DP, less its side
   * margins (16dp under 600dp, 24dp otherwise, as Ui.pageWithBar sets them).
   */
  static boolean pinnedAt(int windowDp, float fontScale) {
    int side = windowDp < 600 ? 16 : 24;
    return pinned(Math.min(windowDp, PAGE_DP) - 2 * side, 1f, fontScale);
  }

  /**
   * A pinned bottom bar on a phone (phone: pinned() for its column) with exactly two buttons puts
   * the first at the start and the second at the end (Layouts.Flow.setLastAtEnd). The home screen
   * and the connect screen both decide here, so there is one rule.
   */
  static boolean endsApart(boolean phone, int buttons) {
    return phone && buttons == 2;
  }
}
