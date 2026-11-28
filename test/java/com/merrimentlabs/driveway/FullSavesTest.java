// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * A save that failed because this device was full shows on the server's card, not only as a
 * notification (with notifications off, it would show nowhere): FullSaves keeps one note per
 * file, says when the note changed (an app writes many times into a full disk), and drops it on
 * the next save of that file that reaches the server, or when the person dismisses it.
 */
public final class FullSavesTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  public static void main(String[] args) throws Exception {
    check(FullSaves.note("s1", "/docs/b.txt"), "a first full save is a change (the card is redrawn)");
    check(!FullSaves.note("s1", "/docs/b.txt"), "the same file again is not (one note per file, however many writes fail)");
    FullSaves.note("s1", "/docs/a.txt");
    FullSaves.note("s2", "/x.txt");
    check(FullSaves.pathsFor("s1").equals(List.of("/docs/a.txt", "/docs/b.txt")), "each server's card lists its own files, in order: " + FullSaves.pathsFor("s1"));
    check(FullSaves.pathsFor("s3").isEmpty(), "a server with none lists none");
    check(FullSaves.clear("s1", "/docs/a.txt"), "a later save that reaches the server takes its note away");
    check(!FullSaves.clear("s1", "/docs/a.txt"), "and taking it away twice changes nothing");
    check(FullSaves.pathsFor("s1").equals(List.of("/docs/b.txt")) && FullSaves.pathsFor("s2").equals(List.of("/x.txt")),
        "other files and servers keep theirs");

    String uploads = Files.readString(Path.of("src/com/merrimentlabs/driveway/Uploads.java"));
    String full = PermissionsTest.body(uploads, "static void deviceFull(");
    check(full.contains("FullSaves.note(s.id, path)") && full.contains("changed()"), "deviceFull notes the failure for the card and redraws it");
    check(full.contains("fullNotes(ctx).edit().putBoolean(key(s.id, path), true)")
        && PermissionsTest.body(uploads, "static synchronized void recover(").contains("FullSaves.note("),
        "the note is kept across a restart (nothing keeps Driveway running after a device-full save)");
    check(PermissionsTest.body(uploads, "static void upload(").contains("clearFull(app, serverId, path)"),
        "a newer save of the file handed to an upload takes the note away (as it takes the notification)");
    String dismiss = PermissionsTest.body(uploads, "static void dismissFull(");
    check(dismiss.contains("if (!failed(serverId, path))") && dismiss.contains("clearFull(ctx, serverId, path)"),
        "Dismiss never cancels a newer save's Try again notification, which shares the file's id");
    String main = Files.readString(Path.of("src/com/merrimentlabs/driveway/MainActivity.java"));
    check(main.contains("FullSaves.pathsFor(s.id)") && PermissionsTest.body(main, "private String cardsState(").contains("FullSaves.pathsFor(s.id)"),
        "the card shows the device-full saves, and a change to them redraws the cards");
    System.out.println(failures == 0 ? "FullSavesTest: all passed" : "FullSavesTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }
}
