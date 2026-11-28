// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

/**
 * What an SFTP server's card says about its identity, as plain logic (the JVM checks run it):
 * which state Save anyway leaves, the strip each state shows, and whether a key the server shows
 * is a changed identity or a first one. The engine refuses every key not pinned, so these only
 * choose words and the button; the identity check itself is always what the button opens.
 */
final class IdentityState {
  private IdentityState() {}

  /** An identity never checked: a key was shown (on the form or to Files) and isn't trusted yet. */
  static final String UNCONFIRMED = "unconfirmed";
  /** Saved without ever reaching the server: no key shown yet, only a connection to make. */
  static final String NOT_CONNECTED = "notconnected";
  /** The server answered with a different key than the pinned one. */
  static final String IDENTITY = "identity";
  /** The fix every identity strip opens: connect, then ask about the key (ServerActivity). */
  static final String FIX_IDENTITY = "identity";

  /**
   * The state after Save anyway. noted: what saving just noted (UNCONFIRMED for an SFTP server with
   * no pinned key); before: the card's state before this save; keySeen: whether any attempt on
   * this form was shown the server's key. Not connected only when no key was ever shown.
   */
  static String afterSaveAnyway(String noted, String before, boolean keySeen) {
    if (!UNCONFIRMED.equals(noted)) return noted;
    if (keySeen || UNCONFIRMED.equals(before) || IDENTITY.equals(before)) return UNCONFIRMED;
    return NOT_CONNECTED;
  }

  /** A card strip: its sentence, button, the button's spoken name, the fix, and whether it warns. */
  static final class Strip {
    final int sentence, action, named;
    final String fix;
    final boolean warning;

    Strip(int sentence, int action, int named, boolean warning) {
      this.sentence = sentence;
      this.action = action;
      this.named = named;
      this.fix = FIX_IDENTITY;
      this.warning = warning;
    }
  }

  /** The strip for an identity state, or null for any other problem. */
  static Strip strip(String problem) {
    if (NOT_CONNECTED.equals(problem)) return new Strip(R.string.problem_not_connected, R.string.connect, R.string.connect_named, false);
    if (UNCONFIRMED.equals(problem)) return new Strip(R.string.problem_unconfirmed, R.string.check_identity, R.string.check_identity_named, false);
    if (IDENTITY.equals(problem)) return new Strip(R.string.problem_identity, R.string.check_identity, R.string.check_identity_named, true);
    return null;
  }

  /**
   * Whether the key in line is a changed identity: something is pinned for the same address (a
   * known_hosts line starts with it), whatever the key's type. Another address or port is a first
   * question for that address.
   */
  static boolean changed(String old, String line) {
    return old != null && !old.isEmpty() && line != null && old.split(" ", 2)[0].equals(line.split(" ", 2)[0]);
  }
}
