// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whether a newer Driveway has been published on GitHub. One unauthenticated
 * GET to GitHub's public "latest release" endpoint, carrying no cookies, no
 * account and nothing about the device or the installed version: only a fixed
 * User-Agent, which GitHub requires. The app downloads nothing; when there is
 * a newer version the message bar says so, and {@link #RELEASES_PAGE} opens in
 * the browser only when the person selects View release (or taps the weekly
 * check's notification). A connection or read timeout is OFFLINE and an
 * answer that drips in past {@link #TOTAL_MS} is FAILED, as in Bookmend.
 *
 * <p>Plain Java with no Android classes, so its logic runs in the JVM checks
 * (test/java/.../UpdateCheckTest.java): the request, the weekly check's
 * decisions, the Settings row's line, the message bar's answers and the order
 * of the notification ask. The Android side (the About row, the message bar,
 * the weekly job, the notification) is SettingsActivity, {@link MessageBar}
 * and {@link UpdateJob}.
 */
final class UpdateCheck {
  private UpdateCheck() {}

  /** The public repository releases are published from. */
  static final String REPO = "jessejamesjohnston/driveway";
  /** Where a person reads about and downloads the newest release. Built here, never taken from a response. */
  static final String RELEASES_PAGE = "https://github.com/" + REPO + "/releases/latest";
  static final String API = "https://api.github.com";
  static final String USER_AGENT = "Driveway";
  private static final int TIMEOUT_MS = 15_000;
  /** The whole check's limit, the answer's body included, beyond the connection's own timeouts. */
  static final long TOTAL_MS = 30_000;
  /** The most of an answer read: a real release description is a few kilobytes. */
  static final int MAX_BODY = 64 * 1024;

  /** What a check found. */
  enum Outcome {
    /** A later version than the installed one ({@link Result#version}). */
    AVAILABLE,
    /** The latest release is the installed version, or older. */
    UP_TO_DATE,
    /** The repository has no published release yet (GitHub answers 404). */
    NO_RELEASE,
    /** No connection, or GitHub couldn't be reached. */
    OFFLINE,
    /** GitHub answered, but not with a release that can be read (a rate limit, a server error, an odd tag). */
    FAILED
  }

  /** An outcome, and for AVAILABLE the newer version without its "v". */
  static final class Result {
    final Outcome outcome;
    final String version;

    Result(Outcome outcome, String version) {
      this.outcome = outcome;
      this.version = version;
    }
  }

  // The weekly check's settings, kept by the app (UpdateJob) through Store.

  /** Where the weekly check's two settings are kept: the app's preferences, or a map in the checks. */
  interface Store {
    String get(String key);

    void put(String key, String value);
  }

  static final String KEY_WEEKLY = "update_weekly", KEY_ANNOUNCED = "update_announced";
  /** The notification sentence was shown and not yet answered with Not now or Continue. */
  static final String KEY_ASK_PENDING = "update_ask_pending";

  /** Android's NotificationManager.IMPORTANCE_NONE: a channel the person blocked. */
  static final int IMPORTANCE_NONE = 0;

  /**
   * Whether the weekly check could show its notification: the permission granted, Driveway's
   * notifications on, and the "App updates" channel not blocked (channelImportance is null while
   * the channel doesn't exist yet, which is created at its first notification).
   */
  static boolean canNotify(boolean granted, boolean appEnabled, Integer channelImportance) {
    return granted && appEnabled && (channelImportance == null || channelImportance != IMPORTANCE_NONE);
  }

  /** Whether the weekly check is on. Off until the person turns it on. */
  static boolean weekly(Store s) {
    return "true".equals(s.get(KEY_WEEKLY));
  }

  static void setWeekly(Store s, boolean on) {
    s.put(KEY_WEEKLY, on ? "true" : "false");
  }

  /**
   * Whether the weekly check should tell the person about this result: a
   * newer version not announced before, so each version is announced once.
   */
  static boolean shouldAnnounce(Store s, Result r) {
    return r.outcome == Outcome.AVAILABLE && !r.version.equals(s.get(KEY_ANNOUNCED));
  }

  /**
   * One week's run: the version to announce, or null. With the switch off, or
   * when a notification can't be shown (the run couldn't tell the person
   * anyway, and a later week asks again), {@code check} is never called, so
   * nothing is asked of GitHub.
   */
  static String weeklyRun(Store s, boolean canNotify, Supplier<Result> check) {
    if (!weekly(s) || !canNotify) return null;
    Result r = check.get();
    return shouldAnnounce(s, r) ? r.version : null;
  }

  static void announced(Store s, Result r) {
    s.put(KEY_ANNOUNCED, r.version);
  }

  // The Settings row and the message bar.

  /**
   * The row's line: it explains the row and never becomes the answer, which
   * goes to the message bar. "Checking GitHub…" only while a check runs.
   */
  static int line(boolean checking, boolean weekly) {
    if (checking) return R.string.update_checking;
    return weekly ? R.string.update_idle_on : R.string.update_idle_off;
  }

  /** The message bar's sentence for a check's answer (AVAILABLE takes the version, and "View release"). */
  static int answer(Outcome o) {
    switch (o) {
      case AVAILABLE:
        return R.string.update_available;
      case UP_TO_DATE:
        return R.string.update_latest;
      case NO_RELEASE:
        return R.string.update_no_release;
      case OFFLINE:
        return R.string.update_offline;
      default:
        return R.string.update_failed;
    }
  }

  /** Where keyboard focus goes once what is under the updates row was rebuilt. */
  enum FocusTo { NOTHING, SENTENCE, NOTE, SWITCH }

  /**
   * Settings rebuilds what is under the updates row whenever its window comes back, and a rebuilt
   * view drops keyboard focus to the top of the page. So: after the sentence was answered (Not
   * now, or Android's answer to Continue), or when focus was already under the row, focus goes to
   * what shows there now: the sentence, else the note's action, else the switch the row belongs
   * to. Otherwise (a plain visit, a check) focus stays where it is.
   */
  static FocusTo focusAfter(boolean focusWasUnder, boolean answered, boolean asking, boolean note) {
    if (!focusWasUnder && !answered) return FocusTo.NOTHING;
    if (asking) return FocusTo.SENTENCE;
    return note ? FocusTo.NOTE : FocusTo.SWITCH;
  }

  /** What turning the weekly switch on shows under the row. */
  enum Shown {
    /** Notifications can show: nothing more. */
    NOTHING,
    /** The sentence of why, with Not now and Continue. */
    ASK,
    /** Notifications can't show and Android no longer asks: the note, with Open Settings. */
    OFF_NOTE
  }

  /**
   * The notification ask, in order: the sentence first, and Android's
   * question only from its Continue. {@link #continued} is the only way to
   * the question, and it answers yes only while the sentence is showing.
   */
  static final class Ask {
    private final Store store;
    private boolean asking;

    /**
     * store keeps whether the sentence is still unanswered, so leaving Settings without choosing
     * Not now or Continue shows it again on the next visit (and after a rotation).
     */
    Ask(Store store) {
      this.store = store;
    }

    private void set(boolean on) {
      asking = on;
      store.put(KEY_ASK_PENDING, on ? "true" : "false");
    }

    /**
     * The page opened: the sentence shows again if it was left unanswered, while the switch is
     * still on and Android would still ask.
     */
    void resume(boolean weekly, boolean androidWillAsk) {
      boolean pending = "true".equals(store.get(KEY_ASK_PENDING));
      if (pending && !(weekly && androidWillAsk)) set(false);
      else asking = pending;
    }

    /** The switch went on; notificationsShow and androidWillAsk as Android says now. */
    Shown switchedOn(boolean notificationsShow, boolean androidWillAsk) {
      set(!notificationsShow && androidWillAsk);
      if (notificationsShow) return Shown.NOTHING;
      return asking ? Shown.ASK : Shown.OFF_NOTE;
    }

    /** The switch went off: nothing shows under the row. */
    void switchedOff() {
      set(false);
    }

    /** Not now: the sentence goes; the switch stays on, and turning it on again asks again. */
    void notNow() {
      set(false);
    }

    /** Continue: whether to bring up Android's question now (only while the sentence shows). */
    boolean continued() {
      boolean ask = asking;
      set(false);
      return ask;
    }

    boolean asking() {
      return asking;
    }

    /**
     * Whether the note "Notifications are off, so a new version won't be announced" shows: the
     * switch on, no sentence showing, and Driveway's notifications off at the app level (one
     * refusal, Not now, turned off later, refused for good). Without it the weekly check would
     * silently never run. notificationsShow is app-level only: a blocked App updates channel
     * alone stays silent and only stops the weekly job ({@link #canNotify}).
     */
    boolean offNote(boolean weekly, boolean notificationsShow) {
      return weekly && !asking && !notificationsShow;
    }
  }

  /**
   * The note's action: "Allow notifications", which brings up Android's question
   * directly, while Android would still ask; exactly "Open Settings" once it no longer does.
   */
  static int noteAction(boolean androidWillAsk) {
    return androidWillAsk ? R.string.allow_notifications : R.string.open_settings;
  }

  /** The message bar's time before the accessibility-recommended timeout: 6 s plain, 10 s with an action. */
  static final int BAR_PLAIN_MS = 6_000, BAR_ACTION_MS = 10_000;

  /** Android's recommended timeout for a base time (AccessibilityManager.getRecommendedTimeoutMillis). */
  interface Recommended {
    int millis(int base, boolean hasAction);
  }

  /** How long the bar stays up: the house time for its content, passed through Android's recommendation. */
  static long barMillis(boolean hasAction, Recommended recommended) {
    int base = hasAction ? BAR_ACTION_MS : BAR_PLAIN_MS;
    return recommended == null ? base : recommended.millis(base, hasAction);
  }

  // Scheduling the weekly job (UpdateJob.sync), kept apart from Android so a failure can be tested.

  /** Android's job scheduler as the weekly job needs it. */
  interface Jobs {
    /**
     * The pending job: null when none, else whether it is the current kind (kept across a restart,
     * and run only in the last day of each week).
     */
    Boolean pendingCurrent();

    void schedule();

    void cancel();
  }

  /**
   * Puts the weekly job in line with the switch: canceled when off, scheduled (persisted) when
   * on and no persisted job waits. Never throws: it runs at app start, where a scheduler error
   * must not stop Driveway opening. Returns the error to log, or null.
   */
  static RuntimeException syncJobs(boolean weekly, Jobs jobs) {
    try {
      if (!weekly) {
        jobs.cancel();
        return null;
      }
      // Scheduled once; switching on again keeps the week already counting. A job from 0.3.1 or
      // earlier (not persisted, and free to run any time in its week) is replaced once by the
      // current kind, whose first run then comes 6 to 7 days later.
      if (Boolean.TRUE.equals(jobs.pendingCurrent())) return null;
      jobs.schedule();
      return null;
    } catch (RuntimeException e) {
      return e;
    }
  }

  // Versions.

  private static final Pattern SHAPE = Pattern.compile("^[vV]?(\\d+(?:\\.\\d+)*)(?:[-+][0-9A-Za-z.-]*)?$");

  /**
   * The numbers in a release version ("0.2.13", or a tag "v0.2.13"; a suffix
   * such as "-beta1" or "-debug" is ignored), or null when it isn't one.
   */
  static List<Integer> parse(String text) {
    if (text == null) return null;
    Matcher m = SHAPE.matcher(text.trim());
    if (!m.matches()) return null;
    List<Integer> parts = new ArrayList<>();
    for (String p : m.group(1).split("\\.")) {
      try {
        parts.add(Integer.parseInt(p));
      } catch (NumberFormatException e) {
        return null;
      }
    }
    return parts;
  }

  /**
   * Whether candidate is a later version than current, compared number by
   * number (0.2.10 is after 0.2.9; 1.0 equals 1.0.0). null when either can't
   * be read.
   */
  static Boolean isNewer(String candidate, String current) {
    List<Integer> a = parse(candidate), b = parse(current);
    if (a == null || b == null) return null;
    for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
      int x = i < a.size() ? a.get(i) : 0, y = i < b.size() ? b.get(i) : 0;
      if (x != y) return x > y;
    }
    return false;
  }

  /** A tag without its leading "v", for display ("Driveway 0.3.0 is available"). */
  static String display(String tag) {
    String t = tag.trim();
    return t.startsWith("v") || t.startsWith("V") ? t.substring(1) : t;
  }

  // The check.

  /** Asks GitHub (at apiBase; tests point it at a local server) and compares. Never throws. Blocks: not on the main thread. */
  static Result check(String installed, String apiBase) {
    return check(installed, apiBase, TOTAL_MS);
  }

  /**
   * As {@link #check(String, String)}, within totalMs for the whole answer
   * (tests shorten it). No connection is OFFLINE; anything else that goes
   * wrong, an Error included, is FAILED. A redirect is not followed: it is
   * FAILED, so the request only ever reaches the one fixed address.
   */
  static Result check(String installed, String apiBase, long totalMs) {
    long deadline = System.currentTimeMillis() + totalMs;
    HttpURLConnection c = null;
    try {
      c = (HttpURLConnection) new URL(apiBase + "/repos/" + REPO + "/releases/latest").openConnection();
      c.setConnectTimeout(TIMEOUT_MS);
      c.setReadTimeout(TIMEOUT_MS);
      c.setUseCaches(false);
      c.setInstanceFollowRedirects(false);
      c.setRequestProperty("Accept", "application/vnd.github+json");
      c.setRequestProperty("User-Agent", USER_AGENT);
      int code = c.getResponseCode();
      if (code == 404) return new Result(Outcome.NO_RELEASE, null);
      if (code != 200) return new Result(Outcome.FAILED, null);
      String tag;
      try (InputStream in = c.getInputStream()) {
        String body = read(in, deadline);
        if (body == null) return new Result(Outcome.FAILED, null);
        tag = new JSONObject(body).optString("tag_name", null);
      } catch (org.json.JSONException e) {
        return new Result(Outcome.FAILED, null);
      }
      Boolean newer = isNewer(tag, installed);
      if (newer == null) return new Result(Outcome.FAILED, null);
      return newer ? new Result(Outcome.AVAILABLE, display(tag)) : new Result(Outcome.UP_TO_DATE, null);
    } catch (IOException e) {
      return new Result(Outcome.OFFLINE, null);
    } catch (Throwable e) {
      // An odd answer (out of memory, a parser fault) is a failed check, never the end of the app or the job.
      return new Result(Outcome.FAILED, null);
    } finally {
      if (c != null) c.disconnect();
    }
  }

  /** The answer's text, or null when it is larger than MAX_BODY or arrives after deadline. */
  private static String read(InputStream in, long deadline) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[8192];
    for (int n; (n = in.read(buf)) > 0; ) {
      out.write(buf, 0, n);
      if (out.size() > MAX_BODY || System.currentTimeMillis() > deadline) return null;
    }
    return out.toString(StandardCharsets.UTF_8.name());
  }
}
