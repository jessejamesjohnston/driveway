// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The update check, on a plain JVM (./build.sh test): how versions compare,
 * that the weekly check is off until turned on and announces each version
 * once, and what the check makes of each answer GitHub can give, against a
 * local stand-in for GitHub's API.
 */
public final class UpdateCheckTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  private static final class MapStore implements UpdateCheck.Store {
    final Map<String, String> m = new HashMap<>();

    @Override
    public String get(String key) {
      return m.get(key);
    }

    @Override
    public void put(String key, String value) {
      m.put(key, value);
    }
  }

  /** A stand-in for GitHub: answers every request with code and body, and records what was asked. */
  private static final class FakeGitHub implements AutoCloseable {
    final HttpServer server;
    final List<String> requests = new ArrayList<>();
    volatile int code = 200;
    volatile String body = "";
    /** A Location header to send (a redirect), or null. */
    volatile String location;
    /** When over 0, the body goes out a byte at a time with this pause between bytes. */
    volatile int dripMs;

    FakeGitHub() throws Exception {
      server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext("/", ex -> {
        StringBuilder r = new StringBuilder(ex.getRequestMethod() + " " + ex.getRequestURI());
        ex.getRequestHeaders().forEach((k, v) -> r.append("\n").append(k.toLowerCase()).append(": ").append(String.join(",", v)));
        synchronized (requests) {
          requests.add(r.toString());
        }
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        if (location != null) ex.getResponseHeaders().set("Location", location);
        ex.sendResponseHeaders(code, b.length == 0 ? -1 : b.length);
        try {
          if (dripMs > 0) {
            for (byte x : b) {
              ex.getResponseBody().write(x);
              ex.getResponseBody().flush();
              Thread.sleep(dripMs);
            }
          } else if (b.length > 0) {
            ex.getResponseBody().write(b);
          }
        } catch (InterruptedException | java.io.IOException e) {
          // The client gave up: the drip test's point.
        }
        ex.close();
      });
      server.start();
    }

    String base() {
      return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    UpdateCheck.Result answer(int code, String body, String installed) {
      this.code = code;
      this.body = body;
      return UpdateCheck.check(installed, base());
    }

    @Override
    public void close() {
      server.stop(0);
    }
  }

  private static String release(String tag) {
    return "{\"tag_name\":\"" + tag + "\",\"name\":\"Driveway " + tag + "\",\"html_url\":\"https://example.com/elsewhere\"}";
  }

  public static void main(String[] args) throws Exception {
    // Versions.
    check(Boolean.TRUE.equals(UpdateCheck.isNewer("0.2.14", "0.2.13")), "0.2.14 is newer than 0.2.13");
    check(Boolean.TRUE.equals(UpdateCheck.isNewer("v0.2.10", "0.2.9")), "a v tag: 0.2.10 is newer than 0.2.9, as numbers");
    check(Boolean.TRUE.equals(UpdateCheck.isNewer("1.0", "0.9.9")), "1.0 is newer than 0.9.9");
    check(Boolean.FALSE.equals(UpdateCheck.isNewer("0.2.13", "0.2.13")), "the same version isn't newer");
    check(Boolean.FALSE.equals(UpdateCheck.isNewer("1.0", "1.0.0")), "1.0 equals 1.0.0");
    check(Boolean.FALSE.equals(UpdateCheck.isNewer("0.2.12", "0.2.13")), "an older release isn't newer");
    check(Boolean.FALSE.equals(UpdateCheck.isNewer("0.2.13", "0.2.13-debug")), "a suffix is ignored");
    check(UpdateCheck.isNewer("latest", "0.2.13") == null, "a tag that isn't a version can't be compared");
    check(UpdateCheck.isNewer(null, "0.2.13") == null, "no tag can't be compared");
    check(UpdateCheck.isNewer("0.2.99999999999", "0.2.13") == null, "a part too large to read can't be compared");
    check("0.3.0".equals(UpdateCheck.display(" v0.3.0 ")), "shown without its v");

    // The weekly check's settings.
    MapStore s = new MapStore();
    check(!UpdateCheck.weekly(s), "the weekly check is off by default");
    UpdateCheck.setWeekly(s, true);
    check(UpdateCheck.weekly(s), "turned on, it is on");
    UpdateCheck.setWeekly(s, false);
    check(!UpdateCheck.weekly(s), "turned off again, it is off");
    s.put(UpdateCheck.KEY_WEEKLY, "garbled");
    check(!UpdateCheck.weekly(s), "a setting it can't read means off");
    UpdateCheck.Result newer = new UpdateCheck.Result(UpdateCheck.Outcome.AVAILABLE, "0.3.0");
    check(UpdateCheck.shouldAnnounce(s, newer), "a newer version is announced");
    UpdateCheck.announced(s, newer);
    check(!UpdateCheck.shouldAnnounce(s, newer), "the same version isn't announced twice");
    check(UpdateCheck.shouldAnnounce(s, new UpdateCheck.Result(UpdateCheck.Outcome.AVAILABLE, "0.3.1")),
        "the next version is announced");
    check(!UpdateCheck.shouldAnnounce(s, new UpdateCheck.Result(UpdateCheck.Outcome.UP_TO_DATE, null)),
        "nothing is announced when up to date");

    // An install that had "Check weekly" on before the two rows became one keeps it on: the same
    // setting, under the same name, in the same preferences file.
    MapStore old = new MapStore();
    old.m.put("update_weekly", "true");
    check(UpdateCheck.weekly(old), "an install with the old Check weekly row on keeps the weekly check on");
    old.m.put("update_weekly", "false");
    check(!UpdateCheck.weekly(old), "and one that had it off keeps it off");
    String job = java.nio.file.Files.readString(java.nio.file.Path.of("src/com/merrimentlabs/driveway/UpdateJob.java"));
    check(job.contains("getSharedPreferences(\"updates\", Context.MODE_PRIVATE)") && "update_weekly".equals(UpdateCheck.KEY_WEEKLY),
        "the setting still lives in the updates preferences as update_weekly");

    // A week's run: nothing is asked of GitHub when the switch is off or untouched, or when a
    // notification can't be shown.
    int[] calls = {0};
    java.util.function.Supplier<UpdateCheck.Result> newer030 = () -> {
      calls[0]++;
      return new UpdateCheck.Result(UpdateCheck.Outcome.AVAILABLE, "0.3.0");
    };
    MapStore untouched = new MapStore();
    check(UpdateCheck.weeklyRun(untouched, true, newer030) == null && calls[0] == 0, "switch never touched: no request");
    UpdateCheck.setWeekly(untouched, false);
    check(UpdateCheck.weeklyRun(untouched, true, newer030) == null && calls[0] == 0, "switch off: no request");
    UpdateCheck.setWeekly(untouched, true);
    check(UpdateCheck.weeklyRun(untouched, false, newer030) == null && calls[0] == 0,
        "switch on but notifications can't show: no request");
    check("0.3.0".equals(UpdateCheck.weeklyRun(untouched, true, newer030)) && calls[0] == 1,
        "switch on and notifications show: one request, and the newer version to announce");
    UpdateCheck.announced(untouched, new UpdateCheck.Result(UpdateCheck.Outcome.AVAILABLE, "0.3.0"));
    check(UpdateCheck.weeklyRun(untouched, true, newer030) == null && calls[0] == 2, "a version already announced isn't again");
    check(UpdateCheck.weeklyRun(untouched, true, () -> new UpdateCheck.Result(UpdateCheck.Outcome.OFFLINE, null)) == null,
        "a failed week announces nothing");

    // The row's line explains the row, and never becomes the answer.
    check(UpdateCheck.line(false, false) == R.string.update_idle_off, "switch off: Select to check now. The switch checks weekly.");
    check(UpdateCheck.line(false, true) == R.string.update_idle_on, "switch on: Checks weekly. Select to check now.");
    check(UpdateCheck.line(true, false) == R.string.update_checking && UpdateCheck.line(true, true) == R.string.update_checking,
        "while checking: Checking GitHub…");
    // The message bar's sentence for each answer.
    check(UpdateCheck.answer(UpdateCheck.Outcome.AVAILABLE) == R.string.update_available, "newer: Version X is available");
    check(UpdateCheck.answer(UpdateCheck.Outcome.UP_TO_DATE) == R.string.update_latest, "up to date: You have the latest version");
    check(UpdateCheck.answer(UpdateCheck.Outcome.NO_RELEASE) == R.string.update_no_release, "none: No release is published yet");
    check(UpdateCheck.answer(UpdateCheck.Outcome.OFFLINE) == R.string.update_offline, "offline: Couldn't reach GitHub");
    check(UpdateCheck.answer(UpdateCheck.Outcome.FAILED) == R.string.update_failed, "failed: GitHub didn't answer with a release");

    // The notification ask: the sentence first, Android's question only from its Continue.
    MapStore askStore = new MapStore();
    UpdateCheck.Ask ask = new UpdateCheck.Ask(askStore);
    check(!ask.continued(), "no sentence showing: Continue can't bring up Android's question");
    check(ask.switchedOn(true, true) == UpdateCheck.Shown.NOTHING && !ask.continued(),
        "notifications already show: no sentence, no question");
    check(ask.switchedOn(false, true) == UpdateCheck.Shown.ASK && ask.asking(), "notifications off and Android asks: the sentence");
    check(ask.continued() && !ask.asking(), "Continue: Android's question, and the sentence goes");
    check(!ask.continued(), "a second Continue asks nothing");
    ask.switchedOn(false, true);
    ask.notNow();
    check(!ask.asking() && !ask.continued(), "Not now: the sentence goes and nothing is asked");
    check(ask.offNote(true, false) && UpdateCheck.noteAction(true) == R.string.allow_notifications,
        "after Not now, while Android still asks: the note, with Allow notifications");
    check(ask.switchedOn(false, true) == UpdateCheck.Shown.ASK, "turning the switch on again asks again");
    ask.switchedOff();
    check(!ask.asking() && !ask.continued(), "switching off takes the sentence away");
    check(ask.switchedOn(false, false) == UpdateCheck.Shown.OFF_NOTE && !ask.continued(),
        "refused for good: the note with Open Settings, never Android's question");
    check(ask.offNote(true, false) && UpdateCheck.noteAction(false) == R.string.open_settings,
        "refused for good: the note, with exactly Open Settings");
    check(!ask.offNote(false, false), "and not with the switch off");
    check(!ask.offNote(true, true), "nor once notifications show again");

    // The note covers every way the weekly check would otherwise silently never run.
    UpdateCheck.Ask gap = new UpdateCheck.Ask(new MapStore());
    gap.switchedOn(false, true);
    check(!gap.offNote(true, false), "while the sentence shows, no note under it");
    check(gap.continued(), "Continue brings up Android's question");
    // "Don't allow" once: Android would still ask.
    check(gap.offNote(true, false) && UpdateCheck.noteAction(true) == R.string.allow_notifications,
        "a single refusal: the note, with Allow notifications (Android's question directly)");
    // Allowing from the note: notifications show, the note goes.
    check(!gap.offNote(true, true), "allowing clears the note");
    // Turned off later in Android's settings (granted, so Android won't ask): Open Settings.
    check(gap.offNote(true, UpdateCheck.canNotify(true, false, null)) && UpdateCheck.noteAction(false) == R.string.open_settings,
        "notifications turned off later in Android's settings: the note, with Open Settings");
    String settings = java.nio.file.Files.readString(java.nio.file.Path.of("src/com/merrimentlabs/driveway/SettingsActivity.java"));
    String shows = PermissionsTest.body(settings, "private boolean notificationsShow()");
    check(shows.contains("areNotificationsEnabled()") && !shows.contains("getNotificationChannel") && !shows.contains("canNotify"),
        "the note reads app-level notifications only: a blocked App updates channel alone shows no note (rule 35)");
    UpdateCheck.Ask nn = new UpdateCheck.Ask(new MapStore());
    nn.switchedOn(false, true);
    nn.notNow();
    check(nn.offNote(true, false) && UpdateCheck.noteAction(true) == R.string.allow_notifications,
        "Not now: the note, with Allow notifications");

    // The message bar's time (rule 35): 6 s plain, 10 s with an action, each through Android's
    // recommended timeout.
    check(UpdateCheck.barMillis(false, null) == 6_000, "a plain answer stays up 6 seconds");
    check(UpdateCheck.barMillis(true, null) == 10_000, "an answer with View release stays up 10 seconds");
    int[][] askedFor = new int[1][];
    UpdateCheck.Recommended slower = (base, action) -> {
      askedFor[0] = new int[] {base, action ? 1 : 0};
      return base * 3;
    };
    check(UpdateCheck.barMillis(false, slower) == 18_000 && askedFor[0][0] == 6_000 && askedFor[0][1] == 0,
        "plain: 6 seconds passed through the recommended timeout (a person who asked for more time gets it)");
    check(UpdateCheck.barMillis(true, slower) == 30_000 && askedFor[0][0] == 10_000 && askedFor[0][1] == 1,
        "with an action: 10 seconds passed through, as content with controls");
    String bar = java.nio.file.Files.readString(java.nio.file.Path.of("src/com/merrimentlabs/driveway/MessageBar.java"));
    check(bar.contains("UpdateCheck.barMillis(") && bar.contains("getRecommendedTimeoutMillis(") && bar.contains("bar.hasFocus()"),
        "the bar takes its time from barMillis and waits while a control in it has focus");

    // The weekly job: needs a network, every 7 days, and never runs right after the switch goes on.
    String jobTiming = java.nio.file.Files.readString(java.nio.file.Path.of("src/com/merrimentlabs/driveway/UpdateJob.java"));
    check(jobTiming.contains(".setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)"), "the weekly job requires a network connection");
    check(jobTiming.contains("pending.isPersisted() && pending.getFlexMillis() == FLEX_MS"),
        "a pending job counts as current only when persisted and windowed, so older ones are replaced");
    check(jobTiming.contains(".setPeriodic(WEEK_MS, FLEX_MS)") && jobTiming.contains("7L * 24 * 60 * 60 * 1000")
        && jobTiming.contains("FLEX_MS = 24L * 60 * 60 * 1000"),
        "periodic at 7 days with a 1-day window at the week's end: the first run is no sooner than 6 days after the switch goes on");
    String settingsSrc = java.nio.file.Files.readString(java.nio.file.Path.of("src/com/merrimentlabs/driveway/SettingsActivity.java"));
    String flip = PermissionsTest.body(settingsSrc, "private void switchWeekly(boolean on)");
    check(!flip.contains("UpdateCheck.check(") && !flip.contains("checkForUpdates"), "turning the switch on runs no check at once");

    // Keyboard: while the bar shows, its controls are the next Tab stops after the row, before the
    // switch and the rows below.
    int row = 1, release = 2, close = 3, sw = 4;
    int[][] withAction = FocusChain.links(row, new int[] {release, close}, sw);
    check(java.util.Arrays.deepEquals(withAction, new int[][] {{row, release}, {release, close}, {close, sw}}),
        "Tab with View release: the row, View release, Close, then the switch");
    int[][] plain = FocusChain.links(row, new int[] {close}, sw);
    check(java.util.Arrays.deepEquals(plain, new int[][] {{row, close}, {close, sw}}), "Tab with a plain answer: the row, Close, then the switch");
    String barSrc = java.nio.file.Files.readString(java.nio.file.Path.of("src/com/merrimentlabs/driveway/MessageBar.java"));
    String showSrc = PermissionsTest.body(barSrc, "  void show(");
    String dismissSrc = PermissionsTest.body(barSrc, "  void dismiss()");
    check(showSrc.contains("FocusChain.links(") && showSrc.contains("setNextFocusForwardId(link[1])"), "the bar sets that order when it shows");
    check(!showSrc.contains("requestFocus"), "the bar never takes focus when it appears");
    check(dismissSrc.contains("before.setNextFocusForwardId(View.NO_ID)") && dismissSrc.contains("if (hadFocus && before != null) before.requestFocus()")
        && dismissSrc.indexOf("requestFocus") < dismissSrc.indexOf("slot.removeView"),
        "closing it restores the order, and focus on it goes back to the row before it goes");
    // A control's focus callback runs while the bar still counts that control as focused, so the
    // bar asks whether the keyboard has left it only once the change is done.
    int listener = showSrc.indexOf("View.OnFocusChangeListener focus = ");
    int afterward = showSrc.indexOf("bar.post(() -> {", listener);
    int asks = showSrc.indexOf("!bar.hasFocus()", listener);
    check(listener >= 0 && afterward > listener && asks > afterward && showSrc.indexOf("bar.postDelayed(timeout, ms)", asks) > asks,
        "the bar's time starts again once the keyboard has left it: it asks after the focus change, not inside it");
    String settingsBar = java.nio.file.Files.readString(java.nio.file.Path.of("src/com/merrimentlabs/driveway/SettingsActivity.java"));
    check(settingsBar.contains("messages.between(check, weekly)"), "in Settings the bar sits between Check for updates and the switch");

    // After an update, the weekly job is put in line with the switch (a job left by 0.3.1 is
    // replaced then, as in the sibling apps), by a receiver other apps can't reach.
    String manifestSrc = java.nio.file.Files.readString(java.nio.file.Path.of("AndroidManifest.xml"));
    java.util.regex.Matcher rcv = java.util.regex.Pattern.compile("<receiver\\s+android:name=\"\\.UpdateReschedule\"\\s+android:exported=\"false\">\\s*<intent-filter>\\s*<action android:name=\"android\\.intent\\.action\\.MY_PACKAGE_REPLACED\" />").matcher(manifestSrc);
    check(rcv.find(), "UpdateReschedule receives MY_PACKAGE_REPLACED and is not exported");
    String resched = java.nio.file.Files.readString(java.nio.file.Path.of("src/com/merrimentlabs/driveway/UpdateReschedule.java"));
    check(resched.contains("Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())") && resched.contains("UpdateJob.sync(c)")
        && !resched.contains("UpdateCheck.check("), "it reschedules through UpdateJob.sync (which replaces an old job) and asks GitHub nothing");

    // Scheduling at app start never throws: a scheduler that throws is caught and handed back to log.
    final class FakeJobs implements UpdateCheck.Jobs {
      Boolean pending;
      boolean throwing;
      int scheduled, cancelled;

      @Override
      public Boolean pendingCurrent() {
        if (throwing) throw new IllegalStateException("the scheduler refused");
        return pending;
      }

      @Override
      public void schedule() {
        if (throwing) throw new IllegalArgumentException("too many jobs");
        scheduled++;
      }

      @Override
      public void cancel() {
        if (throwing) throw new SecurityException("no");
        cancelled++;
      }
    }
    FakeJobs jobs = new FakeJobs();
    check(UpdateCheck.syncJobs(true, jobs) == null && jobs.scheduled == 1, "switch on, no job: scheduled");
    jobs.pending = Boolean.TRUE;
    check(UpdateCheck.syncJobs(true, jobs) == null && jobs.scheduled == 1, "a current job waiting: kept (the week keeps counting)");
    jobs.pending = Boolean.FALSE;
    check(UpdateCheck.syncJobs(true, jobs) == null && jobs.scheduled == 2, "a job left by 0.3.1 (not persisted, no end-of-week window): replaced once");
    check(UpdateCheck.syncJobs(false, jobs) == null && jobs.cancelled == 1, "switch off: cancelled");
    jobs.throwing = true;
    RuntimeException e1 = UpdateCheck.syncJobs(true, jobs), e2 = UpdateCheck.syncJobs(false, jobs);
    check(e1 instanceof IllegalStateException && e2 instanceof SecurityException,
        "a scheduler that throws: caught, handed back to log, never thrown at app start");
    String jobCode = java.nio.file.Files.readString(java.nio.file.Path.of("src/com/merrimentlabs/driveway/UpdateJob.java"));
    check(jobCode.contains("UpdateCheck.syncJobs(") && jobCode.contains("failed.getClass().getSimpleName()") && !jobCode.contains("failed.getMessage()"),
        "UpdateJob.sync goes through syncJobs and logs only the error's kind");


    // The sentence left unanswered: the switch turned on, then Settings left without Not now or
    // Continue. The next visit shows it again while Android would still ask.
    MapStore left = new MapStore();
    new UpdateCheck.Ask(left).switchedOn(false, true);
    UpdateCheck.Ask next = new UpdateCheck.Ask(left);
    next.resume(true, true);
    check(next.asking(), "left unanswered: the next visit shows the sentence again");
    check(next.continued(), "and its Continue brings up Android's question");
    UpdateCheck.Ask after = new UpdateCheck.Ask(left);
    after.resume(true, true);
    check(!after.asking(), "once answered with Continue, the next visit doesn't show it");
    new UpdateCheck.Ask(left).switchedOn(false, true);
    UpdateCheck.Ask notNowNext = new UpdateCheck.Ask(left);
    notNowNext.resume(true, true);
    notNowNext.notNow();
    UpdateCheck.Ask afterNotNow = new UpdateCheck.Ask(left);
    afterNotNow.resume(true, true);
    check(!afterNotNow.asking(), "once answered with Not now, the next visit doesn't show it");
    new UpdateCheck.Ask(left).switchedOn(false, true);
    UpdateCheck.Ask refused = new UpdateCheck.Ask(left);
    refused.resume(true, false);
    check(!refused.asking() && !refused.continued(), "left unanswered but Android no longer asks: no sentence, no question");
    UpdateCheck.Ask later = new UpdateCheck.Ask(left);
    later.resume(true, true);
    check(!later.asking(), "and it stays answered after that");
    new UpdateCheck.Ask(left).switchedOn(false, true);
    UpdateCheck.Ask off = new UpdateCheck.Ask(left);
    off.resume(false, true);
    check(!off.asking(), "left unanswered but the switch is off now: no sentence");
    check(!new UpdateCheck.Ask(new MapStore()).asking(), "a fresh install shows no sentence");

    // The App updates channel blocked on its own: the weekly job can't notify, so (weeklyRun
    // above) it asks GitHub nothing and records no version as announced.
    check(UpdateCheck.canNotify(true, true, null), "permission, notifications on, channel not made yet: can notify");
    check(UpdateCheck.canNotify(true, true, 2), "channel at low importance: can notify");
    check(!UpdateCheck.canNotify(true, true, UpdateCheck.IMPORTANCE_NONE), "only the App updates channel blocked: can't notify");
    check(!UpdateCheck.canNotify(false, true, null) && !UpdateCheck.canNotify(true, false, null),
        "no permission, or Driveway's notifications off: can't notify");
    MapStore blocked = new MapStore();
    UpdateCheck.setWeekly(blocked, true);
    int[] blockedCalls = {0};
    String r0 = UpdateCheck.weeklyRun(blocked, UpdateCheck.canNotify(true, true, UpdateCheck.IMPORTANCE_NONE), () -> {
      blockedCalls[0]++;
      return new UpdateCheck.Result(UpdateCheck.Outcome.AVAILABLE, "0.3.0");
    });
    check(r0 == null && blockedCalls[0] == 0 && blocked.get(UpdateCheck.KEY_ANNOUNCED) == null,
        "channel blocked: no request, and no version recorded as announced");
    String jobSrc = java.nio.file.Files.readString(java.nio.file.Path.of("src/com/merrimentlabs/driveway/UpdateJob.java"));
    check(jobSrc.contains("UpdateCheck.canNotify(") && jobSrc.contains("getNotificationChannel(CHANNEL)"),
        "the weekly job reads the App updates channel through canNotify");

    // The check, against a stand-in for GitHub.
    try (FakeGitHub gh = new FakeGitHub()) {
      UpdateCheck.Result r = gh.answer(200, release("v0.3.0"), "0.2.13");
      check(r.outcome == UpdateCheck.Outcome.AVAILABLE && "0.3.0".equals(r.version), "a newer release: available, 0.3.0");
      String asked = gh.requests.get(0);
      check(asked.startsWith("GET /repos/jessejamesjohnston/driveway/releases/latest\n"),
          "one GET of the public latest-release endpoint, with no query");
      check(asked.contains("\nuser-agent: Driveway\n") || asked.endsWith("\nuser-agent: Driveway"),
          "the User-Agent is the app's name only");
      check(!asked.contains("0.2.13") && !asked.contains("authorization") && !asked.contains("cookie"),
          "the request carries no version, account or cookie");
      check(gh.answer(200, release("v0.2.13"), "0.2.13").outcome == UpdateCheck.Outcome.UP_TO_DATE, "the same release: up to date");
      check(gh.answer(200, release("0.2.12"), "0.2.13").outcome == UpdateCheck.Outcome.UP_TO_DATE, "an older release: up to date");
      check(gh.answer(404, "{\"message\":\"Not Found\"}", "0.2.13").outcome == UpdateCheck.Outcome.NO_RELEASE,
          "404: no release published yet");
      check(gh.answer(403, "{\"message\":\"API rate limit exceeded\"}", "0.2.13").outcome == UpdateCheck.Outcome.FAILED,
          "a rate limit: failed");
      check(gh.answer(500, "", "0.2.13").outcome == UpdateCheck.Outcome.FAILED, "a server error: failed");
      check(gh.answer(200, "not json", "0.2.13").outcome == UpdateCheck.Outcome.FAILED, "an answer that isn't JSON: failed");
      check(gh.answer(200, "{}", "0.2.13").outcome == UpdateCheck.Outcome.FAILED, "a release with no tag: failed");
      check(gh.answer(200, release("nightly"), "0.2.13").outcome == UpdateCheck.Outcome.FAILED, "a tag that isn't a version: failed");
      StringBuilder big = new StringBuilder("{\"tag_name\":\"v9.0.0\",\"body\":\"");
      while (big.length() < (2 << 20)) big.append("xxxxxxxxxxxxxxxx");
      check(gh.answer(200, big.append("\"}").toString(), "0.2.13").outcome == UpdateCheck.Outcome.FAILED,
          "an answer too large to be a release: failed");
      StringBuilder over = new StringBuilder("{\"tag_name\":\"v9.0.0\",\"body\":\"");
      while (over.length() <= UpdateCheck.MAX_BODY) over.append("xxxxxxxxxxxxxxxx");
      check(gh.answer(200, over.append("\"}").toString(), "0.2.13").outcome == UpdateCheck.Outcome.FAILED,
          "an answer just over 64 KB: failed");

      // No redirect is followed: the request reaches only the one fixed address.
      int before = gh.requests.size();
      gh.location = gh.base() + "/elsewhere";
      check(gh.answer(302, "", "0.2.13").outcome == UpdateCheck.Outcome.FAILED && gh.requests.size() == before + 1,
          "a redirect: failed, and not followed (one request)");
      check(gh.answer(301, "", "0.2.13").outcome == UpdateCheck.Outcome.FAILED && gh.requests.size() == before + 2,
          "a permanent redirect: failed, not followed");
      gh.location = null;

      // Bounded in time: an answer that drips in slower than the whole check's limit fails.
      gh.code = 200;
      gh.body = release("v0.3.0") + "                                                            ";
      gh.dripMs = 40;
      long t0 = System.currentTimeMillis();
      UpdateCheck.Result slow = UpdateCheck.check("0.2.13", gh.base(), 500);
      long took = System.currentTimeMillis() - t0;
      check(slow.outcome == UpdateCheck.Outcome.FAILED && took < 2_000,
          "an answer that drips in past the limit: failed, within the limit (" + took + " ms)");
      gh.dripMs = 0;
    }
    int closed;
    try (ServerSocket ss = new ServerSocket(0)) {
      closed = ss.getLocalPort();
    }
    check(UpdateCheck.check("0.2.13", "http://127.0.0.1:" + closed).outcome == UpdateCheck.Outcome.OFFLINE,
        "nothing listening: offline");
    check("https://github.com/jessejamesjohnston/driveway/releases/latest".equals(UpdateCheck.RELEASES_PAGE),
        "the page opened is the repository's own release page, never a link from the answer");

    if (failures > 0) {
      System.out.println("UpdateCheckTest: " + failures + " failed");
      System.exit(1);
    }
    System.out.println("UpdateCheckTest: all passed");
  }
}
