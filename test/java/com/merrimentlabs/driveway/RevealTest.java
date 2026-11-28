// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A refused field and its whole sentence end up inside the part of the form a person can see,
 * above the on-screen keyboard (Reveal.scrollFor), measured after the sentence is laid out and
 * again when the keyboard changes the visible height. The numbers are a Pixel Tablet in
 * landscape (2560x1600 at 320 dpi) with the keyboard up, as found on the owner's walk: the
 * sentence under the SFTP Server field runs to three lines, and the last one was behind the
 * keyboard.
 */
public final class RevealTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  /** Whether [top, bottom] of the content lies inside the visible area at scroll y. */
  private static boolean shown(int y, int visible, int top, int bottom) {
    return top >= y && bottom <= y + visible;
  }

  public static void main(String[] args) throws Exception {
    int margin = 16 * 2; // Reveal.MARGIN_DP at 320 dpi
    // Tablet landscape, keyboard up: 1600 px tall, minus the status bar (80) and the keyboard
    // with its suggestion strip (760) leaves 760 px of form. The Server field is 112 px tall at
    // content y 980; its sentence, three lines of 14 sp with padding, ends 150 px below it.
    int visible = 760, max = 2400, fieldTop = 980, lineBottom = 980 + 112 + 150;
    int before = 400; // the field in view (580..692 on screen), the sentence's last line under the keyboard
    check(!shown(before, visible, fieldTop, lineBottom), "the walk's case: the sentence's end is hidden before (" + (lineBottom - before) + " > " + visible + ")");
    int y = Reveal.scrollFor(before, visible, max, fieldTop, lineBottom, margin);
    check(shown(y, visible, fieldTop, lineBottom), "tablet landscape with the keyboard up: field and whole sentence above the keyboard (scroll " + y + ")");
    check(lineBottom + margin <= y + visible, "with room to spare under the sentence");
    check(Reveal.scrollFor(y, visible, max, fieldTop, lineBottom, margin) == y, "already in view: no scroll");
    // The keyboard comes up after the mark (on-screen keyboard shown on Connect): the visible
    // height shrinks and the same span is brought back into view.
    int shrunk = Reveal.scrollFor(Reveal.scrollFor(0, 1520, max, fieldTop, lineBottom, margin), 760, max, fieldTop, lineBottom, margin);
    check(shown(shrunk, 760, fieldTop, lineBottom), "when the keyboard appears afterwards, still all in view (scroll " + shrunk + ")");
    // A field above the visible area: scrolled down to, field first.
    int up = Reveal.scrollFor(1500, visible, max, fieldTop, lineBottom, margin);
    check(shown(up, visible, fieldTop, lineBottom), "a field above the visible area comes into view");
    // Taller than what's visible (a phone in landscape with the keyboard): the field and the
    // sentence's start are shown, never the end without its field.
    int tiny = Reveal.scrollFor(0, 200, max, fieldTop, lineBottom, margin);
    check(tiny <= fieldTop && tiny + 200 > fieldTop, "taller than the visible area: the field stays in view (scroll " + tiny + ")");
    check(Reveal.scrollFor(0, visible, 100, fieldTop, lineBottom, margin) == 100, "never past the end of the form");
    check(Reveal.scrollFor(900, visible, max, 10, 200, margin) == 0, "never above its start");

    String server = Files.readString(Path.of("src/com/merrimentlabs/driveway/ServerActivity.java"));
    String mark = PermissionsTest.body(server, "private void markProblem(EditText field, String why, boolean fieldSays)");
    check(mark.contains("reveal(field, line)") && !mark.contains("requestRectangleOnScreen"),
        "markProblem reveals the field and its sentence with Reveal, not a rectangle measured before layout");
    String reveal = PermissionsTest.body(server, "private void reveal(EditText field, TextView line)");
    check(reveal.contains("OnPreDrawListener") && reveal.contains("addOnLayoutChangeListener"),
        "measured after the sentence is laid out, and again when the keyboard changes the visible height");
    check(!reveal.contains("requestFocus"), "focus doesn't move");
    System.out.println(failures == 0 ? "RevealTest: all passed" : "RevealTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
