// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The keyboard focus ring (Ui.focusRing) stands out 3:1, as WCAG asks of a non-text indicator, in
 * light and in dark: from the page and the card it sits on, and, on a filled button, from the
 * button's own accent fill, which a ring in the same accent would melt into. On a filled button a
 * line in the page color runs inside the ring, so the ring's inner edge meets that line, not the fill.
 */
public final class FocusRingTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  static int color(String xml, String name) {
    Matcher m = Pattern.compile("name=\"" + name + "\">#([0-9A-Fa-f]{8})<").matcher(xml);
    if (!m.find()) throw new IllegalStateException("no color " + name);
    return (int) Long.parseLong(m.group(1), 16);
  }

  private static double channel(int v) {
    double c = v / 255.0;
    return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
  }

  static double luminance(int argb) {
    return 0.2126 * channel((argb >> 16) & 0xFF) + 0.7152 * channel((argb >> 8) & 0xFF) + 0.0722 * channel(argb & 0xFF);
  }

  static double contrast(int a, int b) {
    double la = luminance(a), lb = luminance(b);
    return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
  }

  private static String r(double v) {
    return String.format("%.2f", v);
  }

  public static void main(String[] args) throws Exception {
    String ui = Files.readString(Path.of("src/com/merrimentlabs/driveway/Ui.java"));
    String pill = PermissionsTest.body(ui, "private static Button pill(");
    // What the ring's inner edge meets on a filled button: the page-colored line where the button
    // asks for one, else the button's fill (the accent).
    boolean innerLine = pill.contains("focusRing(b, 100, style == FILLED)");
    String ring = PermissionsTest.body(ui, "static void focusRing(View v, int radiusDp, boolean filled)");
    if (ring.isEmpty()) ring = PermissionsTest.body(ui, "static void focusRing(View v, int radiusDp)");
    boolean drawsLine = ring.contains("R.color.page") && ring.contains("dp(c, 2)");
    check(ring.contains("dp(c, 3)") && ring.contains("R.color.accent"), "the ring is a 3dp stroke in the accent");
    // The layered drawable (ring plus inner line) is what focus shows, not the plain ring alone.
    check(ring.contains("states.addState(new int[] {android.R.attr.state_focused}, focused)"),
        "the focused state draws the ring with its inner line");
    for (String theme : new String[] {"res/values/colors.xml", "res/values-night/colors.xml"}) {
      String xml = Files.readString(Path.of(theme));
      int page = color(xml, "page"), card = color(xml, "card"), accent = color(xml, "accent");
      String which = theme.contains("night") ? "dark" : "light";
      check(contrast(accent, page) >= 3, which + ": the ring against the page, " + r(contrast(accent, page)) + ":1");
      check(contrast(accent, card) >= 3, which + ": the ring against a card or the pinned bar, " + r(contrast(accent, card)) + ":1");
      int inner = innerLine && drawsLine ? page : accent;
      check(contrast(accent, inner) >= 3, which + ": on a filled button, the ring against what lies inside it, " + r(contrast(accent, inner)) + ":1");
      check(contrast(page, accent) >= 3, which + ": that inside line against the button's fill, " + r(contrast(page, accent)) + ":1");
    }
    System.out.println(failures == 0 ? "FocusRingTest: all passed" : "FocusRingTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
