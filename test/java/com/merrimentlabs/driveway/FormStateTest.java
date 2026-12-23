// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * State the add and edit form keeps between steps, read from its source (the screen itself needs a
 * device): "Sign in again" holds for one attempt only; a refused setting under a folded More
 * settings is unfolded; the screen in front is the one a key or a picked file arrives on; and a key
 * made for a form that is gone is not kept.
 */
public final class FormStateTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  private static int count(String text, String part) {
    int n = 0;
    for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length())) n++;
    return n;
  }

  public static void main(String[] args) throws Exception {
    String server = Files.readString(Path.of("src/com/merrimentlabs/driveway/ServerActivity.java"));

    // Sign in again is set just before testThen by each of its three ways in. Every way out of
    // testThen before an attempt starts takes it back, so a later Test or Save is a plain one.
    String test = PermissionsTest.body(server, "  private void testThen(boolean save)");
    int starts = test.indexOf("run = new Connection(");
    check(starts > 0 && test.indexOf("signInAgain = false;", starts) > starts, "an attempt that starts uses Sign in again up");
    String before = starts > 0 ? test.substring(0, starts) : "";
    check(count(before, "return;") == 2 && count(before, "signInAgain = false;") == 2,
        "an attempt that doesn't start (busy, or the form refused) doesn't leave Sign in again set: "
            + count(before, "return;") + " ways out, " + count(before, "signInAgain = false;") + " take it back");
    check(count(server, "signInAgain = true;") == 3, "Sign in again is set in three places, each followed by an attempt");

    // A refusal on a setting inside More settings while it is folded unfolds it before the field
    // is marked and focused.
    String refuse = PermissionsTest.body(server, "  private void refuse(IllegalArgumentException e)");
    int unfold = refuse.indexOf("if (p == moreBox && moreBox.getVisibility() == View.GONE) toggleMore();");
    check(unfold > 0 && unfold < refuse.indexOf("markProblem(") && unfold < refuse.indexOf("requestFocus()"),
        "a refused setting under a folded More settings is unfolded before it is marked and focused");

    // With two forms open, the one that comes back to the front is again where a key or a picked
    // file arrives (the one closed on top of it cleared that).
    String resume = PermissionsTest.body(server, "  protected void onResume()");
    check(resume.contains("live = this;"), "the form in front is the one a key or a picked file arrives on");
    // One that arrived while the other form was in front gave that one's buttons back, not this one's.
    check(resume.indexOf("lockForm();") > resume.indexOf("live = this;"),
        "a form that comes back to the front turns Connect and Test on again if its file arrived meanwhile");

    // A key made after its form went away (or while a run checks the draft) is dropped: the
    // private half is not left in memory.
    String make = PermissionsTest.body(server, "  private void makeKey(String forServer)");
    int cleared = make.indexOf("madeKey = null;");
    check(cleared > 0 && cleared < make.indexOf("return;"), "a made key with no form to go to is not kept");
    System.out.println(failures == 0 ? "FormStateTest: all passed" : "FormStateTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
