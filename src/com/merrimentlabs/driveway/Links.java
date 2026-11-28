// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * Where a link that leaves Driveway opens, decided in one place for every link. On a
 * laptop-class device (one that reports PackageManager.FEATURE_PC, as Chromebooks and
 * Googlebooks do) Driveway is one window among several, so a link opens in the default browser
 * as a normal tab. On phones, foldables and tablets it opens in an in-app browser tab (a Custom
 * Tab), or in the browser when no app on the device offers one.
 *
 * The Custom Tab is asked for with the protocol's plain intent (ACTION_VIEW, the provider's
 * package and the session extra), not the androidx.browser library: Driveway has no Gradle,
 * and the plain intent is all the library would send for a tab with no customization.
 */
final class Links {
  private Links() {}

  /** The service a browser offers when it can show Custom Tabs. */
  static final String CUSTOM_TABS_SERVICE = "android.support.customtabs.action.CustomTabsService";
  /** The extra that makes an ACTION_VIEW intent a Custom Tab; a null binder means no session. */
  static final String EXTRA_SESSION = "android.support.customtabs.extra.SESSION";

  /**
   * The package to open a link in as a Custom Tab, or null for a normal browser tab: always null
   * on a laptop-class device (pc); otherwise the default browser when it offers Custom Tabs, else
   * the first app that does, else null.
   */
  static String customTabPackage(boolean pc, String defaultBrowser, List<String> providers) {
    if (pc || providers == null || providers.isEmpty()) return null;
    return defaultBrowser != null && providers.contains(defaultBrowser) ? defaultBrowser : providers.get(0);
  }

  /**
   * A plain browser link to url, for an intent made now and opened later (a notification's): a
   * Custom Tab names its browser's package when it is made, and opens nothing if that browser is
   * uninstalled before the tap, while a plain link opens whatever browser there is then.
   */
  static Intent browserIntent(String url) {
    return new Intent(Intent.ACTION_VIEW, Uri.parse(url));
  }

  /** The intent that opens url where customTabPackage decides, for a link opened now. */
  static Intent intent(Context c, String url) {
    Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
    PackageManager pm = c.getPackageManager();
    String pkg = customTabPackage(pm.hasSystemFeature(PackageManager.FEATURE_PC), defaultBrowser(pm, view), providers(pm));
    if (pkg == null) return view;
    Bundle session = new Bundle();
    session.putBinder(EXTRA_SESSION, null);
    return new Intent(view).setPackage(pkg).putExtras(session);
  }

  /**
   * Opens url where customTabPackage decides, from an activity or (in a new task) from any other
   * context. A Custom Tab that can't start falls back to the browser; with no browser at all it
   * throws ActivityNotFoundException.
   */
  static void open(Context c, String url) {
    int task = c instanceof android.app.Activity ? 0 : Intent.FLAG_ACTIVITY_NEW_TASK;
    Intent i = intent(c, url).addFlags(task);
    startOrFallBack(i, i.getPackage() != null, () -> new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(task),
        c::startActivity, e -> e instanceof ActivityNotFoundException);
  }

  /** Starts an intent (or anything that stands for one). */
  interface Starter<T> {
    void start(T intent);
  }

  /**
   * Starts first; when it is an in-app tab (tab) and starting it fails as notFound says (no
   * activity takes it: its browser went away), starts browser instead. Any other failure, and a
   * failed browser start, reach the caller.
   */
  static <T> void startOrFallBack(T first, boolean tab, java.util.function.Supplier<T> browser, Starter<T> starter,
      java.util.function.Predicate<RuntimeException> notFound) {
    try {
      starter.start(first);
    } catch (RuntimeException e) {
      if (!tab || !notFound.test(e)) throw e;
      Logs.w("can't open an in-app tab, opening the browser", e);
      starter.start(browser.get());
    }
  }

  /**
   * Opens an email to address with subject in the person's mail app. Returns false when no app
   * takes it, so the caller can show the address instead.
   */
  static boolean email(Context c, String address, String subject) {
    Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + address)).putExtra(Intent.EXTRA_SUBJECT, subject);
    try {
      c.startActivity(i);
      return true;
    } catch (ActivityNotFoundException e) {
      return false;
    }
  }

  private static String defaultBrowser(PackageManager pm, Intent view) {
    ResolveInfo r = pm.resolveActivity(view, PackageManager.MATCH_DEFAULT_ONLY);
    return r == null || r.activityInfo == null ? null : r.activityInfo.packageName;
  }

  private static List<String> providers(PackageManager pm) {
    List<String> out = new ArrayList<>();
    for (ResolveInfo r : pm.queryIntentServices(new Intent(CUSTOM_TABS_SERVICE), 0)) {
      if (r.serviceInfo != null && !out.contains(r.serviceInfo.packageName)) out.add(r.serviceInfo.packageName);
    }
    return out;
  }
}
