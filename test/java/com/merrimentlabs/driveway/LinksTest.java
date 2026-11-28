// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Where a link that leaves Driveway opens (Links.customTabPackage), on a plain JVM: in the
 * default browser as a normal tab on a laptop-class device, in an in-app browser tab on phones,
 * foldables and tablets, and in the browser when no app offers in-app tabs. And that every link
 * goes through Links: no other file in the app opens a web address with ACTION_VIEW.
 */
public final class LinksTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  /**
   * The views the app may open outside Links, each with why it is not a link that leaves the app:
   * the file name and how many times ACTION_VIEW appears there.
   */
  static final java.util.Map<String, Integer> ALLOWED_VIEWS = java.util.Map.of(
      // openFiles: opens Driveway's own root in the Files app (a documents URI, not a web page).
      "MainActivity.java", 1,
      // setAction(RetryReceiver.DISCARD): the app's own broadcast for a failed upload's Discard.
      "Uploads.java", 1);

  /**
   * Files outside Links.java whose count of ways to name an intent's action differs from
   * ALLOWED_VIEWS: ACTION_VIEW as a whole word, a string holding "intent.action", the string
   * "VIEW", and any setAction call. An intent built over several lines or statements, or with its
   * action string put together from pieces and set with setAction, counts the same as one on a
   * single line.
   */
  static List<String> viewIntentsOutsideLinks(Path src) throws IOException {
    List<String> found = new ArrayList<>();
    java.util.regex.Pattern view = java.util.regex.Pattern.compile(
        "\\bACTION_VIEW\\b|\\bACTION_SENDTO\\b|mailto:|\"[^\"\\n]*intent\\.action[^\"\\n]*\"|\"VIEW\"|\"SENDTO\"|\\.setAction\\(");
    try (Stream<Path> files = Files.walk(src)) {
      for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
        String name = f.getFileName().toString();
        if (name.equals("Links.java")) continue;
        java.util.regex.Matcher m = view.matcher(Files.readString(f));
        int n = 0;
        while (m.find()) n++;
        if (n != ALLOWED_VIEWS.getOrDefault(name, 0)) found.add(name + ": ACTION_VIEW " + n + " times");
      }
    }
    return found;
  }

  /** A start that fails like Android's ActivityNotFoundException. */
  private static final class NotFound extends RuntimeException {
    private static final long serialVersionUID = 1L;

    NotFound() {
      super("no activity");
    }
  }

  /** Links.startOrFallBack: an in-app tab that can't start opens the browser; nothing else is swallowed. */
  private static void fallsBackToTheBrowser() {
    java.util.function.Predicate<RuntimeException> notFound = e -> e instanceof NotFound;
    List<String> started = new ArrayList<>();
    Links.startOrFallBack("tab", true, () -> "browser", i -> {
      if (i.equals("tab")) throw new NotFound();
      started.add(i);
    }, notFound);
    check(started.equals(List.of("browser")), "an in-app tab that can't start: the browser opens " + started);
    started.clear();
    Links.startOrFallBack("tab", true, () -> "browser", started::add, notFound);
    check(started.equals(List.of("tab")), "an in-app tab that starts: only the tab " + started);
    boolean thrown = false;
    try {
      Links.startOrFallBack("browser", false, () -> "browser", i -> { throw new NotFound(); }, notFound);
    } catch (NotFound e) {
      thrown = true;
    }
    check(thrown, "no browser at all: the caller hears so (the About screen says no browser)");
    thrown = false;
    try {
      Links.startOrFallBack("tab", true, () -> "browser", i -> { throw new IllegalStateException(); }, notFound);
    } catch (IllegalStateException e) {
      thrown = true;
    }
    check(thrown, "any other failure is not taken for a missing tab");
  }

  public static void main(String[] args) throws IOException {
    List<String> both = List.of("org.example.otherbrowser", "com.android.chrome");
    check(Links.customTabPackage(true, "com.android.chrome", both) == null,
        "a laptop-class device opens links in the browser, even with an in-app tab on offer");
    check(Links.customTabPackage(true, null, List.of()) == null,
        "a laptop-class device with no in-app tab opens links in the browser");
    check("com.android.chrome".equals(Links.customTabPackage(false, "com.android.chrome", both)),
        "a phone or tablet opens an in-app tab from the default browser when it offers one");
    check("org.example.otherbrowser".equals(Links.customTabPackage(false, "org.example.plainbrowser", both)),
        "a default browser without in-app tabs: the first app that offers them");
    check("org.example.otherbrowser".equals(Links.customTabPackage(false, null, both)),
        "no default browser chosen: the first app that offers in-app tabs");
    check(Links.customTabPackage(false, "org.example.plainbrowser", List.of()) == null,
        "no app offers in-app tabs: the browser");
    check(Links.customTabPackage(false, null, null) == null,
        "nothing known about the device's apps: the browser");
    List<String> scanned = viewIntentsOutsideLinks(Path.of("src"));
    check(scanned.isEmpty(), "every link that leaves the app goes through Links " + scanned);
    Path planted = Files.createTempDirectory("links-scan");
    Files.writeString(planted.resolve("Other.java"),
        "class Other { void go() { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } }\n");
    Files.writeString(planted.resolve("Split.java"),
        "class Split { void go() {\n  Intent i = new Intent(Intent.ACTION_VIEW);\n  i.setData(Uri.parse(url));\n  startActivity(i);\n} }\n");
    Files.writeString(planted.resolve("Literal.java"), "class Literal { Intent i = new Intent(\"android.intent.action.VIEW\"); }\n");
    Files.writeString(planted.resolve("Pieces.java"),
        "class Pieces { void go() {\n  String a = \"android.intent.\" + \"act\" + \"ion.\" + \"VI\" + \"EW\";\n  Intent i = new Intent();\n  i.setAction(a);\n} }\n");
    Files.writeString(planted.resolve("Links.java"), "new Intent(Intent.ACTION_VIEW, Uri.parse(url));\n");
    List<String> caught = viewIntentsOutsideLinks(planted);
    check(caught.size() == 4, "the scan catches a link opened outside Links on one line, over two statements, by the action's string, and by an action put together and set with setAction, and not in Links " + caught);
    Files.delete(planted.resolve("Split.java"));
    Files.delete(planted.resolve("Pieces.java"));
    Files.delete(planted.resolve("Literal.java"));
    Files.delete(planted.resolve("Other.java"));
    Files.delete(planted.resolve("Links.java"));
    Files.delete(planted);
    fallsBackToTheBrowser();
    String job = Files.readString(Path.of("src/com/merrimentlabs/driveway/UpdateJob.java"));
    check(job.contains("Links.browserIntent(") && !job.contains("Links.intent("),
        "the update notification opens a plain browser link (a Custom Tab named when it was posted breaks if that browser goes)");
    System.out.println(failures == 0 ? "LinksTest: all passed" : "LinksTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
