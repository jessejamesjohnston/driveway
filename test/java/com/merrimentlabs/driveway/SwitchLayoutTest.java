// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The updates row's switch, by what is drawn (consistency rule 35): a Material 3 switch whose
 * drawn track ends on the trailing icons' drawn edge. The icons' ink is read from the real vector
 * (res/drawable/ic_open_in_new.xml), the switch's track from SwitchSpec, which M3Switch draws.
 */
public final class SwitchLayoutTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  /** The largest x any point of a vector path reaches (end points and control points), in its viewport. */
  static float inkMaxX(String d) {
    return inkX(d)[1];
  }

  /** The smallest and largest x any point of a vector path reaches. */
  static float[] inkX(String d) {
    Matcher m = Pattern.compile("([MmLlHhVvQqTtCcSsZz])|(-?\\d*\\.?\\d+(?:[eE][-+]?\\d+)?)").matcher(d);
    List<Object> tokens = new ArrayList<>();
    while (m.find()) tokens.add(m.group(1) != null ? (Object) m.group(1).charAt(0) : (Object) Float.parseFloat(m.group(2)));
    float x = 0, y = 0, sx = 0, sy = 0, max = Float.NEGATIVE_INFINITY, min = Float.POSITIVE_INFINITY;
    char cmd = 'M';
    int i = 0;
    while (i < tokens.size()) {
      if (tokens.get(i) instanceof Character) {
        cmd = (Character) tokens.get(i++);
        if (cmd == 'Z' || cmd == 'z') {
          x = sx;
          y = sy;
          continue;
        }
      }
      boolean rel = Character.isLowerCase(cmd);
      int n;
      switch (Character.toUpperCase(cmd)) {
        case 'H': case 'V': n = 1; break;
        case 'M': case 'L': case 'T': n = 2; break;
        case 'Q': case 'S': n = 4; break;
        case 'C': n = 6; break;
        default: throw new IllegalArgumentException("command " + cmd);
      }
      float[] a = new float[n];
      for (int k = 0; k < n; k++) a[k] = (Float) tokens.get(i++);
      char u = Character.toUpperCase(cmd);
      if (u == 'H') {
        x = rel ? x + a[0] : a[0];
      } else if (u == 'V') {
        y = rel ? y + a[0] : a[0];
      } else {
        for (int k = 0; k < n; k += 2) {
          float px = rel ? x + a[k] : a[k];
          max = Math.max(max, px);
          min = Math.min(min, px);
        }
        float nx = rel ? x + a[n - 2] : a[n - 2], ny = rel ? y + a[n - 1] : a[n - 1];
        x = nx;
        y = ny;
        if (u == 'M') {
          sx = x;
          sy = y;
          cmd = rel ? 'l' : 'L';
        }
      }
      max = Math.max(max, x);
      min = Math.min(min, x);
    }
    return new float[] {min, max};
  }

  public static void main(String[] args) throws Exception {
    String icon = Files.readString(Path.of("res/drawable/ic_open_in_new.xml"));
    Matcher pd = Pattern.compile("android:pathData=\"([^\"]+)\"").matcher(icon);
    check(pd.find(), "the trailing icon has a path");
    float ink = inkMaxX(pd.group(1));
    check(Math.abs(inkMaxX("M0 0h10v5H2z") - 10) < 1e-3, "the path reader finds the right edge of a known shape");
    check(Math.abs(ink - SwitchSpec.TRAILING_INK_END) < 0.5f,
        "the trailing icon's ink ends at x=" + ink + " of " + SwitchSpec.VIEWPORT + " (SwitchSpec says " + SwitchSpec.TRAILING_INK_END + ")");
    check(icon.contains("android:viewportWidth=\"960\""), "in a 960-unit viewport");

    // The rows the switch lines up with: their trailing icon is Ui.external, laid out by cardRow at
    // its own size (the vector's 24dp), at the card row's 8dp end padding.
    String ui = Files.readString(Path.of("src/com/merrimentlabs/driveway/Ui.java"));
    String cardRow = PermissionsTest.body(ui, "static LinearLayout cardRow(");
    check(cardRow.contains("LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,"),
        "cardRow lays a trailing view out at its own size");
    check(icon.contains("android:width=\"24dp\"") && SwitchSpec.TRAILING_ICON == 24, "so the trailing icon's box is its vector's 24dp (SwitchSpec.TRAILING_ICON)");
    check(ui.contains("dp(c, trail != null ? 8 : 16)"), "a card row with a trailing view has an 8dp end padding (SwitchSpec.ROW_END_PADDING)");

    // Drawn edges, measured from the row's end, in dp.
    float iconInkFromEnd = SwitchSpec.ROW_END_PADDING + SwitchSpec.TRAILING_ICON * (SwitchSpec.VIEWPORT - ink) / SwitchSpec.VIEWPORT;
    float[] track = SwitchSpec.track(SwitchSpec.VIEW_WIDTH, SwitchSpec.VIEW_HEIGHT);
    float switchInkFromEnd = SwitchSpec.ROW_END_PADDING + SwitchSpec.endMargin() + (SwitchSpec.VIEW_WIDTH - track[2]);
    check(Math.abs(iconInkFromEnd - switchInkFromEnd) < 0.25f,
        "the switch's drawn end (" + switchInkFromEnd + "dp from the row's end) meets the icons' drawn end (" + iconInkFromEnd + "dp)");
    check(track[0] == 0 && track[2] == SwitchSpec.VIEW_WIDTH, "the track fills the view's width, so nothing is drawn past it or short of it");
    String settings = Files.readString(Path.of("src/com/merrimentlabs/driveway/SettingsActivity.java"));
    check(settings.contains("new M3Switch(this)") && settings.contains("SwitchSpec.endMargin()")
        && settings.contains("Ui.dp(this, SwitchSpec.ROW_END_PADDING)"), "the updates row places M3Switch with SwitchSpec's margins");
    check(!settings.contains("new Switch(") && !settings.contains("android.widget.Switch"), "not the platform switch, which draws the older, smaller style");
    String sw = Files.readString(Path.of("src/com/merrimentlabs/driveway/M3Switch.java"));
    check(sw.contains("SwitchSpec.VIEW_WIDTH") && sw.contains("SwitchSpec.track(") && sw.contains("SwitchSpec.thumbCenterX("),
        "M3Switch measures and draws from SwitchSpec");

    // Material 3's switch: a 52 by 32 track, thumbs 16 off, 24 on, 28 pressed, inside the track.
    check(SwitchSpec.TRACK_WIDTH == 52 && SwitchSpec.TRACK_HEIGHT == 32, "the track is 52 by 32dp");
    check(SwitchSpec.thumb(false, false) == 16 && SwitchSpec.thumb(true, false) == 24
        && SwitchSpec.thumb(false, true) == 28 && SwitchSpec.thumb(true, true) == 28, "the thumb is 16dp off, 24dp on, 28dp pressed");
    float onRight = SwitchSpec.thumbCenterX(SwitchSpec.VIEW_WIDTH, 1, false) + SwitchSpec.THUMB_ON / 2;
    float offLeft = SwitchSpec.thumbCenterX(SwitchSpec.VIEW_WIDTH, 0, false) - SwitchSpec.THUMB_OFF / 2;
    check(Math.abs(track[2] - onRight - 4) < 1e-3, "on, the thumb sits 4dp in from the track's end");
    check(Math.abs(offLeft - track[0] - 8) < 1e-3, "off, the thumb sits 8dp in from the track's start");
    // Right to left: the switch mirrors, as the platform switch did.
    float mid = SwitchSpec.VIEW_WIDTH / 2;
    float rtlOff = SwitchSpec.thumbCenterX(SwitchSpec.VIEW_WIDTH, 0, true), rtlOn = SwitchSpec.thumbCenterX(SwitchSpec.VIEW_WIDTH, 1, true);
    check(rtlOff > mid && Math.abs(track[2] - (rtlOff + SwitchSpec.THUMB_OFF / 2) - 8) < 1e-3,
        "right to left, off: the thumb is at the right, 8dp in from the track's end");
    check(rtlOn < mid && Math.abs((rtlOn - SwitchSpec.THUMB_ON / 2) - track[0] - 4) < 1e-3,
        "right to left, on: the thumb is at the left, 4dp in from the track's start");
    check(Math.abs(rtlOff - (SwitchSpec.VIEW_WIDTH - SwitchSpec.thumbCenterX(SwitchSpec.VIEW_WIDTH, 0, false))) < 1e-3
        && Math.abs(rtlOn - (SwitchSpec.VIEW_WIDTH - onRight + SwitchSpec.THUMB_ON / 2)) < 1e-3,
        "right to left is the left-to-right drawing mirrored");
    check(sw.contains("thumbCenterX(w, position, rtl)") && sw.contains("getLayoutDirection() == LAYOUT_DIRECTION_RTL"),
        "M3Switch reads the layout direction for the thumb (the halo and pressed thumb are drawn at the same center)");
    // Right to left, alignment: the row mirrors (an end margin and end padding become left), so
    // the switch's drawn start edge sits at ROW_END_PADDING + endMargin from the row's left. The
    // icons mirror too (autoMirrored), so their ink at the left is their mirrored ink end.
    String chevron = Files.readString(Path.of("res/drawable/ic_chevron_right.xml"));
    check(icon.contains("android:autoMirrored=\"true\"") && chevron.contains("android:autoMirrored=\"true\""),
        "right to left: the open-in-browser arrow and the chevron mirror to point the reading direction");
    float iconInkFromLeft = SwitchSpec.ROW_END_PADDING + SwitchSpec.TRAILING_ICON * (SwitchSpec.VIEWPORT - ink) / SwitchSpec.VIEWPORT;
    float switchInkFromLeft = SwitchSpec.ROW_END_PADDING + SwitchSpec.endMargin() + track[0];
    check(Math.abs(iconInkFromLeft - switchInkFromLeft) < 0.25f,
        "right to left: the switch's drawn start (" + switchInkFromLeft + "dp from the row's left) meets the icons' ink (" + iconInkFromLeft + "dp)");
    check(Math.abs(SwitchSpec.trailingInkInsetRtl() - SwitchSpec.endMargin()) < 0.25f, "one margin serves both directions");
    check(settings.contains("sl.setMarginEnd(") && settings.contains("r.setPaddingRelative(0, 0, Ui.dp(this, SwitchSpec.ROW_END_PADDING), 0)"),
        "the switch's margin and the row's padding are relative, so they mirror");
    // The chevron (Open-source notices) aligns by its BOX with the other trailing icons' boxes, as
    // in the other apps; only the switch aligns by drawn edge with the open-in-browser icons.
    String chevronFn = PermissionsTest.body(ui, "static ImageView chevron(");
    check(chevronFn.contains("icon(c, R.drawable.ic_chevron_right, R.color.muted, 24)") && !chevronFn.contains("Margin"),
        "the chevron is a plain 24dp icon with no margin of its own");
    check(chevron.contains("android:width=\"24dp\"") && SwitchSpec.CHEVRON == SwitchSpec.TRAILING_ICON,
        "its box is the same 24dp as the open-in-browser icon's");
    check(!cardRow.contains("getMarginEnd"), "cardRow places every trailing view at the row's end padding, so the boxes share one end edge (and mirror)");
    check(SwitchSpec.VIEW_HEIGHT >= 48 && SwitchSpec.VIEW_WIDTH >= 48, "a 48dp touch target");
    check(sw.contains("getAccessibilityClassName") && sw.contains("setCheckable(true)") && sw.contains("setStateDescription("),
        "it reports itself as a switch with its on or off state");
    for (String f : new String[] {"res/values/colors.xml", "res/values-night/colors.xml"}) {
      check(Files.readString(Path.of(f)).contains("name=\"switch_track_off\""), f + " has the off track color");
    }

    System.out.println(failures == 0 ? "SwitchLayoutTest: all passed" : "SwitchLayoutTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
