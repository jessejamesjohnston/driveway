// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import android.os.SystemClock;

import com.merrimentlabs.driveway.engine.Engine;
import com.merrimentlabs.driveway.engine.Search;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/**
 * The searches Files has asked for, one per server. Files wants an answer at
 * once, and looking through a server's folders takes a while: each query gets
 * what was found so far, and Files is told when there is more. A search nobody
 * asks about any more is stopped.
 */
final class Searches {
  /** How often Files hears of more. */
  private static final long STEP_MS = 700;
  /** Told there is more, Files asks again at once if the search is still on its screen. */
  private static final long ABANDONED_MS = 8_000;
  /** How long a finished search answers without looking again. */
  private static final long FRESH_MS = 15_000;

  /** One search as Files sees it. */
  static final class State {
    final String query;
    JSONArray hits = new JSONArray();
    boolean done;
    boolean limited;
    Exception error;
    private long asked = SystemClock.elapsedRealtime();
    private long told;
    private long ended;
    private boolean stopped;

    State(String query) {
      this.query = query;
    }
  }

  private final Map<String, State> searches = new HashMap<>();
  private final ExecutorService io;

  Searches(ExecutorService io) {
    this.io = io;
  }

  /**
   * What is known of query on the server, started if it isn't on its way.
   * more runs each time there is more to show, and at the end.
   */
  synchronized State ask(String serverId, String folder, String query, Runnable more) {
    State s = searches.get(serverId);
    long now = SystemClock.elapsedRealtime();
    if (s == null || !s.query.equals(query) || s.stopped || s.done && now - s.ended > FRESH_MS) {
      if (s != null) s.stopped = true;
      State made = new State(query);
      searches.put(serverId, made);
      io.execute(() -> run(made, serverId, folder, more));
      return copy(made);
    }
    s.asked = now;
    return copy(s);
  }

  /** What the server's last search found at path, or null. */
  synchronized JSONObject hit(String serverId, String path) {
    State s = searches.get(serverId);
    for (int i = 0; s != null && i < s.hits.length(); i++) {
      JSONObject e = s.hits.optJSONObject(i);
      if (path.equals(e.optString("path"))) return e;
    }
    return null;
  }

  /** A change on a server: its last search may be out of date. */
  synchronized void forget(String serverId) {
    State s = searches.get(serverId);
    if (s != null && s.done) searches.remove(serverId);
  }

  private static State copy(State s) {
    State c = new State(s.query);
    c.hits = s.hits; // replaced, never changed
    c.done = s.done;
    c.limited = s.limited;
    c.error = s.error;
    return c;
  }

  private void run(State s, String serverId, String folder, Runnable more) {
    Search search = null;
    try {
      search = Engine.newSearch(serverId, folder, s.query);
      while (true) {
        Thread.sleep(STEP_MS);
        JSONObject r = new JSONObject(search.results());
        JSONArray hits = r.getJSONArray("hits");
        boolean done = r.getBoolean("done");
        boolean news;
        synchronized (this) {
          news = done || hits.length() != s.hits.length();
          s.hits = hits;
          s.limited = r.optBoolean("limited");
          long now = SystemClock.elapsedRealtime();
          if (s.told > s.asked && now - s.told > ABANDONED_MS) s.stopped = true;
          if (s.stopped) return;
          // The clock runs from the first news Files hasn't asked about.
          if (news && s.told <= s.asked) s.told = now;
          if (done) end(s, null);
        }
        if (news) more.run();
        if (done) return;
      }
    } catch (Exception e) {
      synchronized (this) {
        end(s, e);
      }
      more.run();
    } finally {
      if (search != null) search.stop();
    }
  }

  private static void end(State s, Exception e) {
    s.error = e;
    s.done = true;
    s.ended = SystemClock.elapsedRealtime();
  }
}
