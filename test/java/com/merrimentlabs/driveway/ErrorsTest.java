// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reading the engine's errors, on a plain JVM (./build.sh test): the category
 * in brackets and the detail after it; then the sentence a person reads for
 * each kind of error (message(), filled in from the real strings.xml), which
 * never carries the engine's or a library's own words; and a scan of the
 * app's code for an exception's message put on screen.
 */
public final class ErrorsTest {
  private static int failures;

  private static void check(boolean ok, String what) {
    System.out.println((ok ? "PASS " : "FAIL ") + what);
    if (!ok) failures++;
  }

  private static Exception err(String message) {
    return new Exception(message);
  }

  public static void main(String[] args) {
    // kind()
    check(Errors.kind(err("[network] dial tcp 10.0.0.1:22: i/o timeout")).equals("network"), "kind: the category");
    check(Errors.kind(err("[notfound]")).equals("notfound"), "kind: a category alone");
    check(Errors.kind(err("dial tcp: refused")).equals("other"), "kind: none is other");
    check(Errors.kind(err("bad [auth] here")).equals("other"), "kind: only at the start");
    check(Errors.kind(err("[auth no end")).equals("other"), "kind: an unclosed bracket is other");
    check(Errors.kind(err(null)).equals("other") && Errors.kind(new RuntimeException()).equals("other"),
        "kind: no message is other");
    check(Errors.kind(err("[auth] one ] two")).equals("auth"), "kind: up to the first closing bracket");

    // detail()
    check(Errors.detail(err("[auth]   wrong password  ")).equals("wrong password"), "detail: after the category, trimmed");
    check(Errors.detail(err("[exists]")).isEmpty(), "detail: a category alone leaves nothing");
    check(Errors.detail(err(" plain message ")).equals(" plain message "), "detail: no category, the message as it is");
    check(Errors.detail(err("[unclosed message")).equals("[unclosed message"), "detail: an unclosed bracket stays");
    check(Errors.detail(err("bad [auth] here")).equals("bad [auth] here"), "detail: brackets later on stay");
    check(Errors.detail(new IllegalStateException()).equals("java.lang.IllegalStateException"),
        "detail: no message, the error's name");

    // isNotFound()
    check(Errors.isNotFound(err("[notfound] photos/a.jpg")), "isNotFound: notfound");
    check(!Errors.isNotFound(err("[network] notfound")) && !Errors.isNotFound(err("notfound")) && !Errors.isNotFound(err(null)),
        "isNotFound: anything else");

    // closed()
    check(Errors.closed("It's no longer on the server").equals("It's no longer on the server."), "closed: adds the period");
    check(Errors.closed("Try again.").equals("Try again.") && Errors.closed("(Dropbox said: no)").equals("(Dropbox said: no)")
        && Errors.closed("").isEmpty(), "closed: leaves an ended sentence alone");

    // credential(): only the file check's own tagged sentence is shown as it is.
    check("That file isn't a service account key".equals(Errors.credential(err("[credential] That file isn't a service account key"))),
        "credential: the file check's sentence");
    android.util.Log.lastMessage = null;
    check(Errors.credential(err("[other] " + RAW)) == null && android.util.Log.lastMessage != null
        && android.util.Log.lastMessage.startsWith("can't check the chosen file\n") && android.util.Log.lastMessage.contains("[other] "),
        "credential: another category goes to the log");
    check(Errors.credential(err(RAW)) == null && Errors.credential(err("[credential]")) == null
        && Errors.credential(err(null)) == null && Errors.credential(new org.json.JSONException("[credential] x")) == null,
        "credential: untagged, empty, no message or unreadable JSON is not shown");

    try {
      userTextNeverCarriesRawDetail();
      noScreenTextFromAnExceptionsMessage();
      refusedSettings();
      signInEndedOnACard();
      nearbyOnlyWhenItStandsInTheWay();
      classificationNeverThrows();
    } catch (Exception e) {
      e.printStackTrace();
      check(false, "the user-text checks ran");
    }

    System.out.println(failures == 0 ? "ErrorsTest: all passed" : "ErrorsTest: " + failures + " failed");
    if (failures > 0) System.exit(1);
  }

  /** A detail no sentence of Driveway's could hold: if it shows, the engine's words reached the screen. */
  private static final String RAW = "ssh: handshake failed: zq-raw-detail-7731";

  private static Map<Integer, String> templates() throws Exception {
    Map<String, String> byName = new HashMap<>();
    for (StringStyleTest.Entry e : StringStyleTest.entries(new File(System.getProperty("driveway.strings", "res/values/strings.xml")))) {
      byName.put(e.name, e.text);
    }
    Map<Integer, String> out = new HashMap<>();
    for (Field f : R.string.class.getFields()) out.put(f.getInt(null), byName.get(f.getName()));
    return out;
  }

  private static Servers.Server server(String backend, String params) throws Exception {
    Servers.Server s = new Servers.Server();
    s.label = "Family photos";
    s.backend = backend;
    s.params = new org.json.JSONObject(params);
    return s;
  }

  /** The sentence (its string id) for a network failure of a server with these settings. */
  private static int network(String params, String detail, boolean nearby) throws Exception {
    return Errors.message(server("sftp", params), err("[network] " + detail), true, () -> nearby, "The server").res;
  }

  private static int networkAt(String key, String address, String detail, boolean nearby) throws Exception {
    org.json.JSONObject p = new org.json.JSONObject();
    p.put(key, address);
    return network(p.toString(), detail, nearby);
  }

  /**
   * The Nearby devices sentence, with that permission off, exactly when it stands in the way: the
   * address typed (each range, each way of writing it) or the one reached is on the local network,
   * or Android refused the connection. Never for loopback (the device itself), for a resolver on
   * the local network (port 53 needs no permission), or for an address outside those ranges. The
   * fixtures are real private-range addresses (the export manifest waives them here, with why).
   */
  private static void nearbyOnlyWhenItStandsInTheWay() throws Exception {
    int nearby = R.string.err_local_network, cant = R.string.err_network_form, noHost = R.string.err_no_host_form;
    String publicDial = "dial tcp 203.0.113.9:22: i/o timeout"; // only the typed address can decide
    String[][] local = {
        {"host", "10.1.2.3"}, {"host", "10.255.255.254"}, {"host", "192.168.1.20"}, {"host", "172.16.0.5"},
        {"host", "172.31.255.1"}, {"host", "169.254.10.20"}, {"host", "nas.local"}, {"host", "nas.local."},
        {"host", "NAS.Local"}, {"host", "fe80::1"}, {"host", "febf::1"}, {"host", "fe80::1%wlan0"}, {"host", "fc00::1"},
        {"host", "fd12:3456::1"}, {"host", "::ffff:192.168.1.5"}, {"host", "::ffff:192.168.1.5%eth0"}, {"host", "[fd00::5]:2222"},
        {"url", "https://alice@192.168.1.20:8443/dav"}, {"url", "http://[fe80::1]/remote.php/dav"},
        {"url", "https://nas.local/dav"}, {"endpoint", "http://10.0.0.7:9000"}, {"server", "192.168.1.20"},
    };
    for (String[] c : local) {
      check(networkAt(c[0], c[1], publicDial, false) == nearby, "typed local address " + c[0] + "=" + c[1] + ", Nearby off: the permission");
      check(networkAt(c[0], c[1], publicDial, true) == cant, "typed local address " + c[0] + "=" + c[1] + ", Nearby on: can't reach");
    }
    String[] notLocal = {"203.0.113.9", "172.15.255.1", "172.32.0.1", "11.0.0.1", "192.169.1.1", "fc::1", "fd::1", "fec0::1",
        "fe7f::1", "2001:db8::1", "127.0.0.1", "::1", "0:0:0:0:0:0:0:1", "localhost", "nas.example", "local", "nas.localhost",
        "4294967296.0.0.1", "999.168.1.1", "10.300.1.1", "192.168.1.256", "192.168.1", ".local", "https://", ""};
    for (String h : notLocal) {
      check(networkAt("host", h, publicDial, false) == cant, "typed " + h + ", Nearby off: not the permission");
    }
    // Reached: the address the engine dialed decides, the resolver's address never does.
    check(network("{\"host\":\"nas.home.arpa\"}", "dial tcp 192.168.4.20:22: connect: network is unreachable", false) == nearby,
        "a name that leads to a local address, Nearby off: the permission");
    check(network("{\"host\":\"nas.home.arpa\"}", "dial tcp [fd00::4]:22: i/o timeout", false) == nearby,
        "a name that leads to a local IPv6 address, Nearby off: the permission");
    check(network("{\"host\":\"nas.example\"}", "dial tcp: lookup nas.example on 192.168.1.1:53: dial udp 192.168.1.1:53: i/o timeout", false) == cant,
        "only the resolver is local (port 53 needs no permission): not the permission (S4)");
    check(network("{\"host\":\"nas.example\"}", "dial tcp: lookup nas.example on 192.168.1.1:53: no such host", false) == noHost,
        "a name with no address, a local resolver, Nearby off: no address known");
    check(network("{\"host\":\"127.0.0.1\"}", "dial tcp 127.0.0.1:22: connect: connection refused", false) == cant,
        "a server on this device (loopback) that's off, Nearby off: not the permission (S4)");
    check(network("{\"host\":\"files.example.com\"}", "dial udp 203.0.113.9:2049: sendto: permission denied", false) == nearby,
        "Android refusing the connection (permission denied), Nearby off: the permission");
    // B1: a dotted name with a long number is a name, never a crash.
    check(networkAt("host", "4294967296.0.0.1", "dial tcp: lookup 4294967296.0.0.1: no such host", false) == noHost,
        "typed 4294967296.0.0.1, Nearby off: no address known, no crash (B1)");
    check(networkAt("host", "99999999999.1.1.1", "dial tcp [99999999999.1.1.1]:22: i/o timeout", false) == cant,
        "an engine error with a long number in brackets, Nearby off: no crash (B1)");
    check(network("{\"url\":\"https://dav.example.com\"}", "Get \"http://4294967296.0.0.1/dav/\": dial tcp: lookup 4294967296.0.0.1: no such host",
        false) == noHost, "a server's redirect to 4294967296.0.0.1, Nearby off: no crash (B1)");
    // P1: a long run of unclosed brackets is read in linear time.
    StringBuilder big = new StringBuilder();
    for (int i = 0; i < 20000; i++) big.append("dial tcp [");
    long t0 = System.nanoTime();
    network("{\"host\":\"nas.example\"}", big.toString(), false);
    check(System.nanoTime() - t0 < 2_000_000_000L, "200 kB of unclosed brackets is classified quickly (P1)");
  }

  /**
   * No string, typed or from the engine or a server, makes the classification throw: it runs on
   * threads with no handler (a connection, a Files listing, an upload), where a throw ends the app.
   * Generated hostile strings in every place a string goes in, both permission states, both places
   * shown; and the last-resort answer when something underneath fails anyway.
   */
  private static void classificationNeverThrows() throws Exception {
    java.util.Random r = new java.util.Random(31);
    String alphabet = "0123456789.:[]%@/\\?#abcdefxyzLOCAL-_ \t\n\u0661\uff0e\uff1a";
    String[] prefixes = {"", "dial tcp ", "dial udp6 ", "lookup ", "dial tcp: lookup ", "Get \"http://", "[", "dial tcp ["};
    String[] keys = {"host", "url", "endpoint", "server", "hostname"};
    int cases = 0, thrown = 0;
    String example = null;
    for (int i = 0; i < 30000; i++) {
      StringBuilder b = new StringBuilder();
      int n = r.nextInt(i % 10 == 0 ? 400 : 40);
      for (int j = 0; j < n; j++) b.append(r.nextInt(5) == 0 ? String.valueOf(r.nextInt(Integer.MAX_VALUE)) : String.valueOf(alphabet.charAt(r.nextInt(alphabet.length()))));
      String typed = b.toString(), detail = prefixes[r.nextInt(prefixes.length)] + typed;
      org.json.JSONObject p = new org.json.JSONObject();
      p.put(keys[r.nextInt(keys.length)], typed);
      Servers.Server s = server(r.nextBoolean() ? "sftp" : "webdav", p.toString());
      try {
        Errors.message(s, err("[network] " + detail), r.nextBoolean(), r::nextBoolean, "The server");
        Errors.message(s, err(detail), r.nextBoolean(), r::nextBoolean, "The server");
      } catch (RuntimeException e) {
        thrown++;
        if (example == null) example = typed + " -> " + e;
      }
      cases++;
    }
    check(thrown == 0, "no hostile string makes the classification throw (" + cases + " generated" + (example == null ? ")" : "; first: " + example + ")"));
    // Something underneath failing anyway: the "anything else" sentence, never a throw.
    Servers.Server broken = new Servers.Server();
    broken.label = "Family photos";
    broken.backend = null;
    broken.params = null;
    for (boolean onForm : new boolean[] {false, true}) {
      int res = -1;
      try {
        res = Errors.message(broken, err("[network] dial tcp 192.168.1.20:22: i/o timeout"), onForm, () -> { throw new IllegalStateException("x"); }, "The server").res;
      } catch (RuntimeException e) {
        res = -2;
      }
      check(res == (onForm ? R.string.err_other_form : R.string.err_other), "a failure inside the classification gives the anything-else sentence" + (onForm ? " on the form" : ""));
    }
  }

  /** refusedSetting(): which setting a refusal names, "" for none, null for anything else. */
  private static void refusedSettings() {
    check("url".equals(Errors.refusedSetting(err("[badsettings] bad settings: the address in url can't be used (unreadable)"))),
        "refusedSetting: the setting an address refusal names");
    check("".equals(Errors.refusedSetting(err("[badsettings] bad settings: secret is empty"))),
        "refusedSetting: a settings refusal that names no address");
    check(Errors.refusedSetting(err("[network] dial tcp: refused")) == null, "refusedSetting: not a settings refusal");
  }

  /** A sign-in that ended on a server that signed in through the browser, on its card: what can bring it back. */
  private static void signInEndedOnACard() throws Exception {
    Throwable auth = err("[auth] token expired");
    String[][] cases = {
        {"dropbox", "{\"token\":\"{}\",\"client_id\":\"x\"}", "err_signin_again", "Driveway's own sign-in: Sign in again"},
        {"pcloud", "{\"token\":\"{}\"}", "err_signin_none", "a service with no other way in: nothing on the form brings it back"},
    };
    for (String[] c : cases) {
      Errors.Message m = Errors.message(server(c[0], c[1]), auth, false, () -> true, "The server");
      check(m.res == R.string.class.getField(c[2]).getInt(null), c[0] + ": " + c[3] + " (got " + m.res + ")");
    }
  }

  private static void userTextNeverCarriesRawDetail() throws Exception {
    Map<Integer, String> text = templates();
    Map<String, Servers.Server> servers = new LinkedHashMap<>();
    servers.put("sftp", server("sftp", "{\"host\":\"nas.local\"}"));
    servers.put("dropbox", server("dropbox", "{\"token\":\"{}\"}"));
    servers.put("none", null);
    List<String> kinds = List.of("network", "auth", "declined", "expired", "background", "nobrowser", "port", "signin",
        "signinfailed", "setup", "setupended", "badsettings", "notfound", "exists", "notempty", "bucketname", "denied", "full", "retry", "nosize",
        "changed", "norename", "bothnames", "partway", "keptold", "short", "samename", "samefolder", "nosave", "shortcut", "changedthere", "other", "unsupported", "credential",
        "a-kind-from-later");
    List<Throwable> errors = new java.util.ArrayList<>();
    for (String k : kinds) errors.add(err("[" + k + "] " + RAW));
    errors.add(err("[auth] knownhosts: key mismatch " + RAW));
    errors.add(err("[auth] knownhosts: key is unknown " + RAW));
    errors.add(err("[auth] mount refused, non-privileged ports " + RAW));
    errors.add(err("[network] dial tcp: lookup nohost.invalid: no such host " + RAW));
    errors.add(err(RAW));
    errors.add(new IllegalStateException(new org.json.JSONException(RAW)));
    errors.add(new IllegalStateException(RAW));
    int shown = 0;
    for (Throwable e : errors) {
      for (Map.Entry<String, Servers.Server> s : servers.entrySet()) {
        for (boolean onForm : new boolean[] {false, true}) {
          for (boolean local : new boolean[] {true, false}) {
            android.util.Log.lastMessage = null;
            Errors.Message m = Errors.message(s.getValue(), e, onForm, () -> local, "The server");
            String template = text.get(m.res);
            String what = s.getKey() + (onForm ? " on the form" : "") + ": " + e.getMessage();
            if (template == null) {
              check(false, "a sentence from strings.xml for " + what);
              continue;
            }
            String said = String.format(template, m.args);
            boolean quotesService = Errors.kind(e).equals("signin");
            if (quotesService != said.contains(RAW)) {
              check(false, "the raw detail " + (quotesService ? "is quoted as the service's" : "stays off screen") + ": " + what + " -> " + said);
            }
            if (!String.valueOf(android.util.Log.lastMessage).contains("zq-raw-detail-7731")) {
              check(false, "the raw detail goes to the log: " + what);
            }
            if (said.contains("%")) check(false, "every placeholder filled: " + said);
            shown++;
          }
        }
      }
    }
    check(shown == errors.size() * 3 * 2 * 2, "user-facing error text never carries the engine's raw detail (" + shown + " cases)");
    // Can't reach: the next step names the port (a server that is on, answering
    // on another) and, for a name that doesn't look up, its spelling.
    Servers.Server sftp = servers.get("sftp");
    for (boolean onForm : new boolean[] {false, true}) {
      String where = onForm ? " on the form" : "";
      Errors.Message m = Errors.message(sftp, err("[network] ssh: handshake failed: EOF"), onForm, () -> true, "The server");
      check(m.res == (onForm ? R.string.err_network_form : R.string.err_network) && text.get(m.res).contains("port"),
          "a server that answers wrongly or not at all" + where + ": the next step names its port");
      m = Errors.message(sftp, err("[network] dial tcp: lookup nohost.invalid: no such host"), onForm, () -> true, "The server");
      check(m.res == (onForm ? R.string.err_no_host_form : R.string.err_no_host) && text.get(m.res).contains("spelling"),
          "a name that doesn't look up" + where + ": the next step is its spelling");
      // A name with no address says so, whatever the permission: Nearby devices is named only when
      // it is what stands in the way (a .local name, an address on the local network, or Android
      // refusing the connection), never for a name that doesn't exist (nas.example, found on a phone).
      Servers.Server made = server("sftp", "{\"host\":\"nas.example\"}");
      for (boolean local : new boolean[] {true, false}) {
        m = Errors.message(made, err("[network] dial tcp: lookup nas.example: no such host"), onForm, () -> local, "The server");
        check(m.res == (onForm ? R.string.err_no_host_form : R.string.err_no_host) && text.get(m.res).contains("spelling")
            && text.get(m.res).contains("address instead"),
            "a name with no address" + where + (local ? "" : ", Nearby devices off") + ": says so, check the spelling or use the address");
      }
      m = Errors.message(sftp, err("[network] dial tcp: lookup nas.local: no such host"), onForm, () -> false, "The server");
      check(m.res == R.string.err_local_network, "a .local name, Nearby devices off" + where + ": the permission is what's missing");
      m = Errors.message(server("sftp", "{\"host\":\"nas.home.arpa\"}"), err("[network] dial tcp [fe80::20%wlan0]:22: connect: network is unreachable"),
          onForm, () -> false, "The server");
      check(m.res == R.string.err_local_network, "a name that leads to a local address, Nearby devices off" + where + ": the permission");
      m = Errors.message(server("sftp", "{\"host\":\"169.254.10.20\"}"), err("[network] dial tcp 169.254.10.20:22: i/o timeout"), onForm, () -> false, "The server");
      check(m.res == R.string.err_local_network, "a local address typed, Nearby devices off" + where + ": the permission");
      m = Errors.message(server("swift", "{\"auth\":\"http://stack.local:5000/v3\"}"),
          err("[network] Post \"http://stack.local:5000/v3/auth/tokens\": context deadline exceeded"), onForm, () -> false, "The server");
      check(m.res == R.string.err_local_network, "a local sign-in address typed, Nearby devices off" + where + ": the permission");
      m = Errors.message(server("sftp", "{\"host\":\"files.example.com\"}"), err("[network] dial tcp 203.0.113.9:22: i/o timeout"), onForm, () -> false, "The server");
      check(m.res == (onForm ? R.string.err_network_form : R.string.err_network), "a server on the internet, Nearby devices off" + where + ": not the permission");
      m = Errors.message(server("sftp", "{\"host\":\"files.example.com\"}"), err("[network] dial tcp 203.0.113.9:22: connect: operation not permitted"), onForm, () -> false, "The server");
      check(m.res == R.string.err_local_network, "Android refusing the connection, Nearby devices off" + where + ": the permission");
      m = Errors.message(sftp, err("[network] dial tcp: lookup nas.local: no such host"), onForm, () -> true, "The server");
      check(m.res == (onForm ? R.string.err_no_host_form : R.string.err_no_host), "a .local name with Nearby devices on" + where + ": not found");
      // A cloud service has no address of its own to check: the internet
      // connection is the next step, whatever the network error, and the
      // local network permission doesn't matter.
      for (String error : new String[] {"[network] ssh: handshake failed: EOF", "[network] dial tcp: lookup api.dropboxapi.com: no such host"}) {
        for (boolean local : new boolean[] {true, false}) {
          m = Errors.message(servers.get("dropbox"), err(error), onForm, () -> local, "The server");
          check(m.res == R.string.err_network_service && text.get(m.res).contains("internet") && !text.get(m.res).contains("address"),
              "Dropbox" + where + (local ? "" : " without Nearby devices") + ": check the internet connection, not an address (" + error + ")");
        }
      }
      m = Errors.message(server("s3", "{\"provider\":\"AWS\"}"), err("[network] dial tcp: i/o timeout"), onForm, () -> true, "The server");
      check(m.res == R.string.err_network_service, "S3 at Amazon" + where + ": the internet connection");
      m = Errors.message(server("s3", "{\"provider\":\"Minio\",\"endpoint\":\"http://nas.local:9000\"}"), err("[network] dial tcp: i/o timeout"),
          onForm, () -> true, "The server");
      check(m.res == (onForm ? R.string.err_network_form : R.string.err_network), "S3 at a typed endpoint" + where + ": its address and port");
      m = Errors.message(server("filescom", "{\"site\":\"nosuchsite\"}"), err("[network] dial tcp: lookup nosuchsite.files.com: no such host"),
          onForm, () -> true, "The server");
      check(m.res == (onForm ? R.string.err_no_site_form : R.string.err_no_site) && text.get(m.res).contains("internet")
          && text.get(m.res).contains("spelling") && !text.get(m.res).contains("address"),
          "a site name that doesn't look up" + where + ": the internet connection, then its spelling, and no address");
      m = Errors.message(server("filescom", "{\"site\":\"mysite\"}"), err("[network] dial tcp 203.0.113.9:443: i/o timeout"),
          onForm, () -> true, "The server");
      check(m.res == R.string.err_network_service, "Files.com out of reach" + where + ": the internet connection, not an address and port");
      m = Errors.message(server("webdav", "{\"url\":\"https://dav.example.com\"}"), err("[network] dial tcp: i/o timeout"), onForm, () -> true, "The server");
      check(m.res == (onForm ? R.string.err_network_form : R.string.err_network), "WebDAV" + where + ": its address and port");
      // The two setup failures that used to say only "couldn't finish connecting":
      // each says what stopped and what to do.
      m = Errors.message(sftp, err("[setupended] No Shared Drives found in your account"), onForm, () -> true, "The server");
      check(m.res == R.string.err_setup_ended, "a service's setup that stopped on an error" + where + ": says so");
      m = Errors.message(sftp, err("[badsettings] bad settings: unexpected end of JSON input"), onForm, () -> true, "The server");
      check(m.res == (onForm ? R.string.err_bad_settings_form : R.string.err_bad_settings),
          "settings the engine couldn't read" + where + ": says so");
      Servers.Server ns = server("netstorage", "{\"host\":\"example-nsu.akamaihd.net/123\",\"account\":\"acct\"}");
      m = Errors.message(ns, err("[badsettings] bad settings: secret is empty"), onForm, () -> true, "The server");
      check(m.res == (onForm ? R.string.err_bad_settings_form : R.string.err_bad_settings),
          "a NetStorage server without its secret" + where + ": settings Driveway can't use, never the engine's words");
      // An address the engine refused (SetRemote): the form's own sentence,
      // naming the field; elsewhere (a card, Files), which setting to
      // correct and where. Never "no longer on the server".
      Servers.Server dav = server("webdav", "{\"url\":\"https://dav.example.com\"}");
      m = Errors.message(dav, err("[badsettings] bad settings: the address in url can't be used (unreadable)"), onForm, () -> true, "The server");
      check(onForm ? m.res == R.string.address_unreadable && "Address".equals(m.args[0])
          : m.res == R.string.err_bad_address && "Address".equals(m.args[1]) && text.get(m.res).contains("choose Edit"),
          "an address the engine refused" + where + ": names Address" + (onForm ? "" : " and the next step"));
      m = Errors.message(dav, err("[badsettings] bad settings: the address in url can't be used (ambiguous)"), true, () -> true, "The server");
      check(m.res == R.string.address_ambiguous_login && "User name".equals(m.args[1]) && "Password".equals(m.args[2]),
          "an address the engine refused, on the form: the same sentence the form shows" + where);
    }
    check(String.format(text.get(Errors.message(null, err("[signin] " + RAW), false, () -> true, "The server").res),
        Errors.message(null, err("[signin] " + RAW), false, () -> true, "The server").args).contains("said: " + RAW),
        "a service's own words are labeled as the service's");
  }

  /**
   * Exceptions' messages in the app's code, line by line: every line that
   * reads one (getMessage(), or the engine's detail) either only logs it or
   * is listed below with why its text is Driveway's own or never shown. So a
   * message kept in a variable and shown a few lines later (String m =
   * e.getMessage(); ... error = m;) is caught where it is read. Errors.java
   * is checked above, case by case.
   */
  private static final java.util.regex.Pattern RAW_SOURCE = java.util.regex.Pattern.compile("getMessage\\(\\)|\\bdetail\\(");
  private static final java.util.regex.Pattern LOGS_ONLY = java.util.regex.Pattern.compile("^((android\\.util\\.)?Log|Logs)\\.[ewid]\\(");
  /**
   * Lines allowed to read a message, each with how many times it appears and
   * why its text is Driveway's own or never shown.
   */
  private static final Map<String, String> ALLOWED_LINES = Map.of(
      "ServerActivity.java: formStatus.setText(e.getMessage());",
      "1: e is collect()'s IllegalArgumentException (refuse(), for Connect, Save and Save anyway), whose message "
          + "is always one of Driveway's strings (needs, needs_login, form_failed, the address problems)",
      "ServerActivity.java: markProblem(field, e.getMessage(), true);",
      "1: the same collect() exception, under the field it names and as that field's state",
      "ServerActivity.java: error = e.getMessage();",
      "1: e is an Errors.Worded (the catch above it), Driveway's own sentence",
      "DrivewayProvider.java: throw new UnsupportedOperationException(Errors.detail(e));",
      "2: Files takes UnsupportedOperationException from a move or copy as a sign to do it itself, and never shows "
          + "its message",
      "Problems.java: String d = Errors.detail(e);",
      "1: only compared with known words to choose which problem to remember, never shown");

  /** The line as an ALLOWED_LINES key when it reads an exception's message for more than the log, else null. */
  static String readsMessage(String file, String line) {
    String t = line.trim();
    if (t.startsWith("//") || t.startsWith("*") || !RAW_SOURCE.matcher(t).find() || LOGS_ONLY.matcher(t).find()) return null;
    return file + ": " + t;
  }

  private static void noScreenTextFromAnExceptionsMessage() throws Exception {
    // The scan itself: the two-line hop is caught where the message is read.
    check(readsMessage("A.java", "        String m = e.getMessage();") != null, "scan: a message kept in a variable is caught");
    check(readsMessage("A.java", "  Log.w(TAG, \"x: \" + e.getMessage());") == null
        && readsMessage("A.java", "android.util.Log.w(\"Driveway\", e.getMessage());") == null, "scan: logging a message is fine");
    check(readsMessage("A.java", "    // e.getMessage() is never shown") == null, "scan: a comment is fine");
    Map<String, Integer> used = new HashMap<>();
    File[] files = new File("src/com/merrimentlabs/driveway").listFiles((d, n) -> n.endsWith(".java"));
    check(files != null && files.length > 20, "the app's code is read");
    for (File f : files) {
      if (f.getName().equals("Errors.java")) continue;
      for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
        String key = readsMessage(f.getName(), line);
        if (key == null) continue;
        if (ALLOWED_LINES.containsKey(key)) used.merge(key, 1, Integer::sum);
        else check(false, "an exception's message read for more than the log: " + key);
      }
    }
    for (Map.Entry<String, String> a : ALLOWED_LINES.entrySet()) {
      String[] countWhy = a.getValue().split(": ", 2);
      check(used.getOrDefault(a.getKey(), 0) == Integer.parseInt(countWhy[0]),
          "allowed line appears exactly " + countWhy[0] + " times: " + a.getKey() + " (" + used.get(a.getKey()) + ")");
      check(!countWhy[1].isBlank(), "allowed line says why: " + a.getKey());
    }
  }
}
