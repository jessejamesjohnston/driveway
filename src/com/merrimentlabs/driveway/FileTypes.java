// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.util.Locale;

/** A file's type from its name. Plain Java, so the JVM checks run it under other system languages. */
final class FileTypes {
  private FileTypes() {}

  /**
   * The extension Android's type table is asked about: what follows the name's last dot, in lower
   * case, or null when the name has no dot. Lowercased the same way under every system language:
   * a Turkish or Azeri one would turn "TIFF" into "tıff" (a dotless i), which no type is listed
   * under, and the file would have no type.
   */
  static String extension(String name) {
    int dot = name.lastIndexOf('.');
    return dot < 0 ? null : name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }
}
