// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import android.content.Context;

import java.util.function.BooleanSupplier;

/**
 * Turns the engine's errors into sentences. The engine starts each message
 * with a category in brackets ([network], [auth], [notfound], [exists],
 * [notempty], [other]...). Only Driveway's own sentences reach the screen.
 */
final class Errors {
  private Errors() {}

  static String kind(Throwable e) {
    String m = e.getMessage();
    if (m != null && m.startsWith("[")) {
      int end = m.indexOf(']');
      if (end > 0) return m.substring(1, end);
    }
    return "other";
  }

  static String detail(Throwable e) {
    String m = e.getMessage() == null ? e.toString() : e.getMessage();
    if (m.startsWith("[")) {
      int end = m.indexOf(']');
      if (end > 0) m = m.substring(end + 1).trim();
    }
    return m;
  }

  /**
   * A one-sentence message (which has no closing period on its own) as the
   * last sentence of a longer block: with its period.
   */
  static String closed(String sentence) {
    String t = sentence.trim();
    return !t.isEmpty() && Character.isLetterOrDigit(t.charAt(t.length() - 1)) ? t + "." : t;
  }

  /**
   * The engine's file check's own sentence (tagged [credential]): what the
   * chosen file is not and where to get the right one, the one engine text
   * shown as it is. Null for anything else, which goes to the log.
   */
  static String credential(Throwable e) {
    if (!(e instanceof org.json.JSONException) && kind(e).equals("credential") && !detail(e).isEmpty()) return detail(e);
    Logs.w("can't check the chosen file", e);
    return null;
  }

  /**
   * The setting an engine refusal names (SetRemote's "the address in url
   * can't be used"), "" for a refusal that names none, or null when e isn't
   * a refusal of the settings.
   */
  static String refusedSetting(Throwable e) {
    if (!kind(e).equals("badsettings")) return null;
    java.util.regex.Matcher m = ADDRESS_REFUSED.matcher(detail(e));
    return m.find() ? m.group(1) : "";
  }

  static boolean isNotFound(Throwable e) {
    return kind(e).equals("notfound");
  }

  private static String service(Servers.Server s, String fallback) {
    Kinds.Kind k = s == null ? null : Kinds.of(s.backend);
    return k != null ? k.label : fallback;
  }

  /**
   * Text Driveway wrote itself, from its own strings, for the person to read:
   * the one kind of error whose message explain() shows as it is.
   */
  static final class Worded extends IllegalStateException {
    private static final long serialVersionUID = 1L;

    Worded(String sentence) {
      super(sentence);
    }
  }

  /** A sentence from strings.xml and what fills it in. */
  static final class Message {
    final int res;
    final Object[] args;

    Message(int res, Object... args) {
      this.res = res;
      this.args = args;
    }
  }

  /**
   * A host the engine dialed or looked up, in its error ("dial tcp 192.0.2.1:22", "dial tcp
   * [fe80::1%wlan0]:22", "lookup nas.local"), with the port when there is one. Bounded, so a long
   * or hostile error is read in linear time.
   */
  private static final java.util.regex.Pattern DIALED = java.util.regex.Pattern.compile(
      "(?:dial (?:tcp|udp)[46]? |lookup )(?:\\[([^\\]\\s]{1,64})\\]|([0-9a-z._-]{1,253}))(?::([0-9]{1,5}))?");
  private static final java.util.regex.Pattern IPV4 =
      java.util.regex.Pattern.compile("([0-9]{1,3})\\.([0-9]{1,3})\\.([0-9]{1,3})\\.([0-9]{1,3})");

  /**
   * Whether a failed connection is one the Nearby devices permission blocks (with it off): Android
   * refused it ("operation not permitted", "permission denied"), or the server is on the local
   * network, by the address typed or the one the engine dialed or looked up. A resolver's address
   * (port 53) doesn't count: Android lets DNS through without the permission.
   */
  static boolean localTarget(Servers.Server s, String detail) {
    String d = detail.toLowerCase(java.util.Locale.ROOT);
    if (d.contains("operation not permitted") || d.contains("permission denied")) return true;
    java.util.regex.Matcher m = DIALED.matcher(d);
    while (m.find()) {
      if ("53".equals(m.group(3))) continue;
      if (localHost(m.group(1) != null ? m.group(1) : m.group(2))) return true;
    }
    if (s != null && s.params != null) {
      for (String k : Kinds.ADDRESS_KEYS) if (localHost(hostOf(s.params.optString(k)))) return true;
    }
    return false;
  }

  /** The host in a typed address: no scheme, sign-in, path or port. */
  static String hostOf(String address) {
    String a = address.trim().toLowerCase(java.util.Locale.ROOT);
    int scheme = a.indexOf("://");
    if (scheme >= 0) a = a.substring(scheme + 3);
    int slash = a.indexOf('/');
    if (slash >= 0) a = a.substring(0, slash);
    int at = a.lastIndexOf('@');
    if (at >= 0) a = a.substring(at + 1);
    if (a.startsWith("[")) {
      int close = a.indexOf(']');
      return close > 0 ? a.substring(1, close) : a.substring(1);
    }
    int colon = a.indexOf(':');
    if (colon >= 0 && colon == a.lastIndexOf(':')) a = a.substring(0, colon);
    return a;
  }

  /**
   * A host on the local network: a .local name, or a private or link-local address (IPv4 10/8,
   * 172.16/12, 192.168/16, 169.254/16; IPv6 fe80::/10, fc00::/7, and IPv4 ones written as
   * ::ffff:a.b.c.d). Not loopback: a server on the device itself needs no permission.
   */
  static boolean localHost(String host) {
    if (host == null) return false;
    String h = host.trim().toLowerCase(java.util.Locale.ROOT);
    if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
    if (h.endsWith(".local") && h.length() > ".local".length()) return true;
    int[] v4 = ipv4(h);
    if (v4 != null) return private4(v4);
    if (h.indexOf(':') < 0) return false;
    int zone = h.indexOf('%');
    if (zone >= 0) h = h.substring(0, zone);
    if (h.startsWith("::ffff:")) {
      int[] mapped = ipv4(h.substring("::ffff:".length()));
      return mapped != null && private4(mapped);
    }
    String first = h.startsWith(":") ? "0" : h.substring(0, h.indexOf(':'));
    if (!first.matches("[0-9a-f]{1,4}")) return false;
    int v = Integer.parseInt(first, 16);
    return (v >= 0xfe80 && v <= 0xfebf) || (v >= 0xfc00 && v <= 0xfdff);
  }

  /** The four parts of a dotted IPv4 address (each 0 to 255), or null. */
  private static int[] ipv4(String h) {
    java.util.regex.Matcher m = IPV4.matcher(h);
    if (!m.matches()) return null;
    int[] o = new int[4];
    for (int i = 0; i < 4; i++) {
      o[i] = Integer.parseInt(m.group(i + 1));
      if (o[i] > 255) return null;
    }
    return o;
  }

  private static boolean private4(int[] o) {
    return o[0] == 10 || (o[0] == 192 && o[1] == 168) || (o[0] == 172 && o[1] >= 16 && o[1] <= 31) || (o[0] == 169 && o[1] == 254);
  }

  /** The engine's refusal of an address: the setting, and why (engine/address.go, settingsError). */
  private static final java.util.regex.Pattern ADDRESS_REFUSED =
      java.util.regex.Pattern.compile("the address in ([a-z0-9_]+) can't be used \\(([a-z]+)\\)");

  static String explain(Context ctx, Servers.Server s, Throwable e) {
    return explain(ctx, s, e, false);
  }

  /** onForm: shown on the server's own form, whose checklist offers the fix itself. */
  static String explain(Context ctx, Servers.Server s, Throwable e, boolean onForm) {
    if (e instanceof Worded) return e.getMessage();
    Message m = message(s, e, onForm, () -> MainActivity.hasLocalNetwork(ctx), ctx.getString(R.string.the_server));
    return ctx.getString(m.res, m.args);
  }

  /**
   * What the person reads about an error: one of Driveway's own sentences.
   * The engine's or a library's own words go to the log, never on screen;
   * the one exception is a service's answer to a sign-in, quoted as the
   * service's ("Dropbox said: ...").
   */
  static Message message(Servers.Server s, Throwable e, boolean onForm, BooleanSupplier localNetwork, String theServer) {
    // Runs on threads with no handler (a connection, a Files listing, an upload), where a throw
    // would end the app: anything going wrong in here gives the "anything else" sentence.
    try {
      return classify(s, e, onForm, localNetwork, theServer);
    } catch (RuntimeException failed) {
      Logs.w("couldn't classify an error: " + failed);
      String name = s == null || s.label == null ? theServer : s.label;
      return new Message(onForm ? R.string.err_other_form : R.string.err_other, name);
    }
  }

  private static Message classify(Servers.Server s, Throwable e, boolean onForm, BooleanSupplier localNetwork, String theServer) {
    Logs.w((s == null ? "" : s.label + ": ") + (e.getMessage() == null ? e : e.getMessage()));
    String name = s == null ? theServer : s.label;
    switch (kind(e)) {
      case "network":
        // A cloud service at its own address: the internet connection is
        // the only thing to check (no address, port or spelling of its own,
        // and no local network).
        if (s != null && !Kinds.typedAddress(Kinds.of(s.backend), s.params)) return new Message(R.string.err_network_service, name);
        // Nearby devices only when it is what stands in the way: the
        // server is on the local network (a .local name, a local address
        // typed or reached) or Android refused the connection itself. A name
        // that doesn't exist is that, whatever the permission.
        if (!localNetwork.getAsBoolean() && localTarget(s, detail(e))) return new Message(R.string.err_local_network, name);
        // A hosted service told by the name of the person's site there: that
        // name can be wrong, but there is no address or port to check.
        if (s != null && Kinds.hostedSite(Kinds.of(s.backend))) {
          if (!detail(e).contains("no such host")) return new Message(R.string.err_network_service, name);
          return new Message(onForm ? R.string.err_no_site_form : R.string.err_no_site, name);
        }
        // A name that doesn't look up: misspelled, or a name that only works
        // on another network. Anything else may also be the wrong port (a
        // server that is on, answering on another).
        if (detail(e).contains("no such host")) return new Message(onForm ? R.string.err_no_host_form : R.string.err_no_host, name);
        return new Message(onForm ? R.string.err_network_form : R.string.err_network, name);
      case "auth":
        if (detail(e).contains("knownhosts: key mismatch") || detail(e).contains("host key mismatch")) {
          return new Message(R.string.err_host_key, name);
        }
        if (detail(e).contains("knownhosts: key is unknown")) return new Message(R.string.err_host_unknown, name);
        if (detail(e).contains("non-privileged ports")) return new Message(R.string.err_nfs_ports, name);
        Kinds.Kind kind = s == null ? null : Kinds.of(s.backend);
        if (s != null && Kinds.browser(kind, s.params)) {
          if (onForm) return new Message(R.string.err_signin_ended, name);
          if (Kinds.signsInAgain(kind, s.params)) return new Message(R.string.err_signin_again, name);
          if (!Kinds.changeRestores(kind)) return new Message(R.string.err_signin_none, name);
          return new Message(R.string.err_signin_change, name);
        }
        return new Message(onForm ? R.string.err_auth_form : R.string.err_auth, name);
      // Driveway's own sign-in (Dropbox, OneDrive): named by the service.
      case "declined":
        return new Message(R.string.err_signin_declined, service(s, name));
      case "expired":
        return new Message(R.string.err_signin_expired, service(s, name));
      // The sign-in page couldn't open (Servers.browserProblem).
      case "background":
        return new Message(R.string.err_signin_background, service(s, name));
      case "nobrowser":
        return new Message(R.string.err_signin_nobrowser, service(s, name));
      // Another app holds the port the sign-in comes back to (the engine's
      // errV6Taken), so the sign-in didn't start.
      case "port":
        return new Message(R.string.err_signin_port, service(s, name));
      // The service refused the sign-in and said why: its words, labeled as its own.
      case "signin":
        return new Message(R.string.err_signin_failed, service(s, name), detail(e));
      // The sign-in failed without the service saying why.
      case "signinfailed":
        return new Message(R.string.err_signin_plain, service(s, name));
      // Signed in, but the service's setup didn't finish (Driveway's own
      // sign-ins never show the service's own setup words or errors).
      case "setup":
        return new Message(R.string.err_setup, service(s, name));
      // rclone's own setup steps (a service's questions) stopped on an error,
      // such as no shared drive to choose.
      case "setupended":
        return new Message(R.string.err_setup_ended, service(s, name));
      // The settings handed to the engine weren't readable: an address
      // the engine refused names its setting and why (engine/address.go),
      // in the same sentence the form shows; on a card or in Files, which
      // setting to correct, and where.
      case "badsettings": {
        java.util.regex.Matcher m = ADDRESS_REFUSED.matcher(detail(e));
        if (m.find()) {
          Kinds.Kind k = s == null ? null : Kinds.of(s.backend);
          String field = Kinds.fieldLabel(k, m.group(1));
          if (onForm) return new Message(Kinds.addressProblem(k, m.group(2)), field, Kinds.fieldLabel(k, "user"), Kinds.fieldLabel(k, "pass"));
          return new Message(R.string.err_bad_address, name, field);
        }
        return new Message(onForm ? R.string.err_bad_settings_form : R.string.err_bad_settings, name);
      }
      case "notfound":
        return new Message(R.string.err_not_found);
      case "exists":
        return new Message(R.string.err_exists);
      case "notempty":
        return new Message(R.string.err_not_empty);
      case "bucketname":
        return new Message(R.string.err_bucket_name, name);
      case "denied":
        return new Message(R.string.err_denied, name);
      case "full":
        return new Message(R.string.err_full, name);
      // The engine's own cases that each need their own next step.
      case "retry":
        return new Message(R.string.err_retry, name);
      case "nosize":
        return new Message(R.string.err_no_size);
      case "changed":
        return new Message(R.string.err_changed);
      // Services where two files can share a name (engine/samename.go).
      case "samename":
        return new Message(R.string.err_same_name);
      case "samefolder":
        return new Message(R.string.err_same_folder);
      case "nosave":
        return new Message(R.string.err_no_save);
      case "shortcut":
        return new Message(R.string.err_shortcut);
      case "changedthere":
        return new Message(R.string.err_changed_there, name);
      case "norename":
        return new Message(R.string.err_no_rename, name);
      case "bothnames":
        return new Message(R.string.err_both_names);
      case "partway":
        return new Message(R.string.err_part_way);
      case "keptold":
        return new Message(R.string.err_kept_old, name);
      case "short":
        return new Message(R.string.err_short, name);
      default:
        return new Message(onForm ? R.string.err_other_form : R.string.err_other, name);
    }
  }
}
