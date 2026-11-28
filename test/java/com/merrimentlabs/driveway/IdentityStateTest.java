// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/**
 * What an SFTP server's card says about its identity, run as logic (IdentityState):
 * - after Save anyway: "hasn't connected yet" only when no key was ever shown for this server, in
 *   any attempt on the form or by Files before; otherwise "check its identity";
 * - the strip for each state: its sentence, its button and that button's spoken name, which fix it
 *   opens (always the identity check, which asks about the key), and whether it is a warning;
 * - whether a key is a changed identity or a first one (the same address, any key type: changed).
 */
public final class IdentityStateTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  public static void main(String[] args) throws Exception {
    String nc = IdentityState.NOT_CONNECTED, un = IdentityState.UNCONFIRMED, id = IdentityState.IDENTITY;
    check(!nc.equals(un) && !nc.equals(id) && !un.equals(id), "three states, three distinct values");

    // After Save anyway. noted: what saving just noted; before: the card's state before this save.
    check(nc.equals(IdentityState.afterSaveAnyway(un, null, false)), "never reached, no key shown: hasn't connected yet");
    check(un.equals(IdentityState.afterSaveAnyway(un, null, true)), "a key shown and not trusted in an earlier attempt on the form: check its identity");
    check(un.equals(IdentityState.afterSaveAnyway(un, un, false)), "Files met the key before this edit: check its identity");
    check(un.equals(IdentityState.afterSaveAnyway(un, id, false)), "Files met a changed key before: still a key to check");
    check(nc.equals(IdentityState.afterSaveAnyway(un, nc, false)), "not connected before, still not: hasn't connected yet");
    check(IdentityState.afterSaveAnyway(null, null, false) == null, "a key already pinned (nothing noted): nothing to say");
    check(IdentityState.afterSaveAnyway(null, un, false) == null && IdentityState.afterSaveAnyway(null, nc, true) == null,
        "nothing noted stays nothing, whatever came before");
    check("signin".equals(IdentityState.afterSaveAnyway("signin", null, false)), "another problem noted stays as it is");

    // The strips, from the real strings.
    Map<String, String> byName = new HashMap<>();
    for (StringStyleTest.Entry e : StringStyleTest.entries(new File("res/values/strings.xml"))) byName.put(e.name, e.text);
    Map<Integer, String> text = new HashMap<>();
    for (java.lang.reflect.Field f : R.string.class.getFields()) text.put(f.getInt(null), byName.get(f.getName()));

    IdentityState.Strip a = IdentityState.strip(nc);
    check(a != null && text.get(a.sentence).contains("hasn't connected") && !text.get(a.sentence).contains("identity"),
        "not connected: " + (a == null ? null : text.get(a.sentence)));
    check(a != null && "Connect".equals(text.get(a.action)) && "Connect to %1$s".equals(text.get(a.named)), "with Connect, read out as Connect to <name>");
    check(a != null && !a.warning, "not a warning (nothing is wrong yet)");
    IdentityState.Strip b = IdentityState.strip(un);
    check(b != null && text.get(b.sentence).contains("check its identity") && "Check identity".equals(text.get(b.action))
        && text.get(b.named).startsWith("Check the identity of") && !b.warning, "unconfirmed: check its identity, with Check identity, not a warning");
    IdentityState.Strip c = IdentityState.strip(id);
    check(c != null && text.get(c.sentence).contains("different server") && "Check identity".equals(text.get(c.action)) && c.warning,
        "changed: a warning, with Check identity");
    for (IdentityState.Strip st : new IdentityState.Strip[] {a, b, c}) {
      check(st != null && IdentityState.FIX_IDENTITY.equals(st.fix), "each opens the identity check (which asks about the key), never the sign-in");
    }
    check(IdentityState.strip(null) == null && IdentityState.strip("signin") == null && IdentityState.strip("settings:url") == null,
        "other problems have their own strips");

    // Changed or first: the same address with any key, changed; another address, a first question.
    String ed = "nas.example ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOne";
    String ed2 = "nas.example ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITwo";
    String rsa = "nas.example ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAABAQ";
    String other = "[nas.example]:2222 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOne";
    check(IdentityState.changed(ed, ed2), "same address, another key of the same type: changed");
    check(IdentityState.changed(ed, rsa), "same address, a key of another type: changed (P7)");
    check(!IdentityState.changed("", ed), "nothing pinned: a first question");
    check(!IdentityState.changed(ed, other), "another address or port: a first question for that address");
    System.out.println(failures == 0 ? "IdentityStateTest: all passed" : "IdentityStateTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
