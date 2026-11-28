// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Saves that didn't reach their server because this device ran out of room while an app was
 * writing them (Uploads.deviceFull), so the server's card can say so as the notification does:
 * nothing complete was kept, so there's nothing to try again, only a note until the next save of
 * that file reaches the server or the person dismisses it. Held here in memory and written to the
 * "full_saves" preferences by Uploads (reloaded at start, removed with the server). Plain Java, so
 * the JVM checks use it.
 */
final class FullSaves {
  private FullSaves() {}

  /** "serverId:path" of each such save. */
  private static final Set<String> keys = ConcurrentHashMap.newKeySet();

  /** Notes that path on serverId didn't fit; true only the first time (each failed write calls this). */
  static boolean note(String serverId, String path) {
    return keys.add(serverId + ":" + path);
  }

  /** Takes the note away (a later save arrived, or Dismiss); true if there was one. */
  static boolean clear(String serverId, String path) {
    return keys.remove(serverId + ":" + path);
  }

  /** The server's noted paths, sorted. */
  static List<String> pathsFor(String serverId) {
    String prefix = serverId + ":";
    List<String> out = new ArrayList<>();
    for (String k : keys) if (k.startsWith(prefix)) out.add(k.substring(prefix.length()));
    Collections.sort(out);
    return out;
  }
}
