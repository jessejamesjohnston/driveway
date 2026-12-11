// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A file keeps its type whatever the system language: the extension Android's type table is asked
 * about (FileTypes.extension) is the same under a Turkish or Azeri default locale, where plain
 * lowercasing turns I into a dotless i, as under an English one. And nothing else in the app
 * changes case by the system language.
 */
public final class FileTypesTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  public static void main(String[] args) throws IOException {
    Locale was = Locale.getDefault();
    try {
      for (String language : new String[] {"tr-TR", "az-AZ", "en-US"}) {
        Locale.setDefault(Locale.forLanguageTag(language));
        check("tiff".equals(FileTypes.extension("SCAN.TIFF")), language + ": SCAN.TIFF is asked about as tiff, got " + FileTypes.extension("SCAN.TIFF"));
        check("ini".equals(FileTypes.extension("SETTINGS.INI")), language + ": SETTINGS.INI is asked about as ini");
        check("gif".equals(FileTypes.extension("picture.Gif")), language + ": picture.Gif is asked about as gif");
        check("heic".equals(FileTypes.extension("IMG_0001.HEIC")), language + ": IMG_0001.HEIC is asked about as heic");
      }
    } finally {
      Locale.setDefault(was);
    }
    check("gz".equals(FileTypes.extension("backup.tar.gz")), "the last dot decides");
    check(FileTypes.extension("README") == null, "a name with no dot has no extension");

    String provider = Files.readString(Path.of("src/com/merrimentlabs/driveway/DrivewayProvider.java"));
    check(PermissionsTest.body(provider, "  static String mimeOf(").contains("getMimeTypeFromExtension(extension)")
        && PermissionsTest.body(provider, "  static String mimeOf(").contains("FileTypes.extension(name)"),
        "the documents provider asks Android's type table about that extension");
    // Case changes on names, addresses and settings never follow the system language.
    Pattern bare = Pattern.compile("\\.to(Lower|Upper)Case\\(\\)");
    List<String> found = new ArrayList<>();
    for (String root : new String[] {"src", "src-debug"}) {
      try (Stream<Path> files = Files.walk(Path.of(root))) {
        for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
          if (bare.matcher(Files.readString(f)).find()) found.add(f.toString());
        }
      }
    }
    check(found.isEmpty(), "no toLowerCase() or toUpperCase() without a locale in the app " + found);
    System.out.println(failures == 0 ? "FileTypesTest: all passed" : "FileTypesTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
