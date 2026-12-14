// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Settings: the two permissions Android lets you switch off (so it's clear
 * why a server can't be reached or a failed save went unannounced), then the
 * About block every Merriment Labs app shares, in the same order: the app and
 * its version, Merriment Labs, Source code, Privacy, Open-source notices,
 * License, Check for updates with its weekly switch (one two-target row); then
 * Driveway's Help and Contact; and the copyright line under the card.
 * A check's answer shows in the message bar at the bottom of the page.
 */
public final class SettingsActivity extends Activity {
  static final String HELP = "https://merrimentlabs.com/support/driveway";
  static final String PRIVACY = "https://merrimentlabs.com/privacy/driveway";
  static final String CONTACT = "hello@merrimentlabs.com";
  static final String MAKER = "https://merrimentlabs.com";
  static final String SOURCE = "https://github.com/" + UpdateCheck.REPO;
  static final String LICENSE = SOURCE + "/blob/main/LICENSE";

  private LinearLayout permissions;
  /** The Permissions card's Allow (or Open Settings) buttons, by row, null where a row has none. */
  private final View[] permissionButtons = new View[2];
  /** The first control after the Permissions card (Merriment Labs). */
  private View afterPermissions;
  private TextView updateLine;
  private View updateRow;
  private M3Switch weekly;
  private LinearLayout underUpdates;
  private MessageBar messages;
  private UpdateCheck.Ask ask;
  private UpdateCheck.Store store;
  private boolean checking;
  /** The sentence was just answered: focus goes to what replaces it (UpdateCheck.focusAfter). */
  private boolean answered;
  /** The sentence's Not now and Continue, or the note's action, while they show. */
  private View askNotNow, askFocus, noteAction;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    Ui.Page page = Ui.pageWithBar(this, Ui.PAGE_WIDTH);
    messages = new MessageBar(page);
    LinearLayout col = page.col;
    store = UpdateJob.store(this);
    ask = new UpdateCheck.Ask(store);
    col.addView(Ui.topBar(this, getString(R.string.settings), v -> finish()));

    col.addView(Ui.heading(this, getString(R.string.permissions)));
    permissions = Ui.card(this);
    col.addView(permissions);

    col.addView(Ui.heading(this, getString(R.string.about)));
    LinearLayout about = Ui.card(this);
    String version = version();
    about.addView(Ui.cardRow(this, appIcon(), getString(R.string.about_title, version), getString(R.string.tagline), null, null));
    about.addView(Ui.divider(this));
    // The block every Merriment Labs app shares.
    afterPermissions = leaves(Ui.cardRow(this, Ui.icon(this, R.drawable.ic_person, R.color.muted, 24), getString(R.string.maker),
        getString(R.string.maker_sub), Ui.external(this), v -> open(MAKER)), R.string.maker, getString(R.string.maker_sub), false);
    about.addView(afterPermissions);
    about.addView(Ui.divider(this));
    about.addView(leaves(Ui.cardRow(this, Ui.icon(this, R.drawable.ic_code, R.color.muted, 24), getString(R.string.source),
        getString(R.string.source_sub), Ui.external(this), v -> open(SOURCE)), R.string.source, getString(R.string.source_sub), false));
    about.addView(Ui.divider(this));
    about.addView(leaves(Ui.cardRow(this, Ui.icon(this, R.drawable.ic_shield, R.color.muted, 24), getString(R.string.privacy),
        getString(R.string.privacy_sub), Ui.external(this), v -> open(PRIVACY)), R.string.privacy, getString(R.string.privacy_sub), false));
    about.addView(Ui.divider(this));
    about.addView(Ui.cardRow(this, Ui.icon(this, R.drawable.ic_description, R.color.muted, 24), getString(R.string.licenses),
        getString(R.string.licenses_sub), Ui.chevron(this), v -> startActivity(new Intent(this, LicensesActivity.class))));
    about.addView(Ui.divider(this));
    about.addView(leaves(Ui.cardRow(this, Ui.icon(this, R.drawable.ic_gavel, R.color.muted, 24), getString(R.string.license),
        getString(R.string.license_sub), Ui.external(this), v -> open(LICENSE)), R.string.license, getString(R.string.license_sub), false));
    about.addView(Ui.divider(this));
    about.addView(updatesRow());
    underUpdates = Ui.column(this);
    about.addView(underUpdates);
    // A sentence left unanswered on an earlier visit shows again while Android would still ask.
    ask.resume(weekly.isChecked(), androidWillAsk());
    showUpdates();
    about.addView(Ui.divider(this));
    // Driveway's own rows, below the shared block.
    about.addView(leaves(Ui.cardRow(this, Ui.icon(this, R.drawable.ic_help, R.color.muted, 24), getString(R.string.help),
        getString(R.string.help_sub), Ui.external(this), v -> open(HELP)), R.string.help, getString(R.string.help_sub), false));
    about.addView(Ui.divider(this));
    about.addView(leaves(Ui.cardRow(this, Ui.icon(this, R.drawable.ic_mail, R.color.muted, 24), getString(R.string.contact),
        CONTACT, Ui.external(this), v -> email(version)), R.string.contact, CONTACT, true));
    col.addView(about);

    // What Android's backup leaves behind (backups are off: servers and sign-ins stay on this
    // device), then the copyright line.
    TextView backup = Ui.secondary(this, getString(R.string.backup_note));
    backup.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4), 0);
    col.addView(backup);
    TextView copyright = Ui.secondary(this, getString(R.string.copyright));
    copyright.setTextSize(12);
    copyright.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4), 0);
    col.addView(copyright);
  }

  /**
   * The updates row, two targets as Android's Settings draws its Wi-Fi row:
   * the row, "Check for updates", checks now when selected; a switch at its far end, behind a thin
   * divider, turns the weekly check on or off. Selecting the switch never starts a check, and
   * selecting the row never flips the switch. The row's line explains the row; the answer goes to
   * the message bar. A screen reader hears the row as a button, "Check for updates, <line>", and
   * the switch as its own stop, "Check weekly".
   */
  private View updatesRow() {
    LinearLayout r = Ui.row(this);
    r.setGravity(Gravity.CENTER_VERTICAL);
    r.setPaddingRelative(0, 0, Ui.dp(this, SwitchSpec.ROW_END_PADDING), 0);
    LinearLayout check = Ui.cardRow(this, Ui.icon(this, R.drawable.ic_system_update, R.color.muted, 24),
        getString(R.string.update_check), getString(R.string.update_idle_off), null, v -> checkForUpdates());
    check.setPaddingRelative(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
    updateRow = check;
    updateLine = (TextView) ((LinearLayout) check.getChildAt(1)).getChildAt(1);
    Ui.announces(updateLine);
    check.setAccessibilityDelegate(new View.AccessibilityDelegate() {
      @Override
      public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(host, info);
        info.setClassName(android.widget.Button.class.getName());
      }
    });
    r.addView(check, Ui.weight());
    View divider = new View(this);
    divider.setBackgroundColor(Ui.color(this, R.color.line));
    LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(Ui.dp(this, 1), Ui.dp(this, 32));
    dl.setMarginEnd(Ui.dp(this, 12));
    r.addView(divider, dl);
    // A Material 3 switch (M3Switch), its drawn end on the trailing icons' drawn edge (SwitchSpec).
    weekly = new M3Switch(this);
    weekly.setChecked(UpdateCheck.weekly(store));
    weekly.setContentDescription(getString(R.string.update_weekly));
    weekly.setOnChange(this::switchWeekly);
    LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT);
    sl.setMarginEnd(Math.round(SwitchSpec.endMargin() * getResources().getDisplayMetrics().density));
    r.addView(weekly, sl);
    // While the message bar shows, its controls come right after this row for Tab, before the switch.
    messages.between(check, weekly);
    return r;
  }

  /**
   * The switch: turning it on schedules the weekly job and, when notifications can't show yet,
   * explains first (the sentence with Not now and Continue; Android's question only from
   * Continue), or, once they are off for good, shows the note with Open Settings.
   */
  private void switchWeekly(boolean on) {
    UpdateCheck.setWeekly(store, on);
    UpdateJob.sync(this);
    if (on) {
      ask.switchedOn(notificationsShow(), androidWillAsk());
    } else {
      ask.switchedOff();
    }
    showUpdates();
  }

  /**
   * Check for updates: one question to GitHub, its answer in the message bar. A second press
   * while a check runs does nothing. The release page opens only from the bar's View release.
   */
  private void checkForUpdates() {
    if (checking) return;
    String version = version();
    checking = true;
    showUpdates();
    new Thread(() -> {
      UpdateCheck.Result r = UpdateCheck.check(version, UpdateCheck.API);
      runOnUiThread(() -> {
        checking = false;
        if (isDestroyed()) return;
        showUpdates();
        if (r.outcome == UpdateCheck.Outcome.AVAILABLE) {
          messages.show(getString(R.string.update_available, r.version), getString(R.string.update_view_release),
              () -> open(UpdateCheck.RELEASES_PAGE));
        } else {
          messages.show(getString(UpdateCheck.answer(r.outcome)), null, null);
        }
      });
    }).start();
  }

  /** The row's line (and what a screen reader reads for it), and what shows under the row. */
  private void showUpdates() {
    String line = getString(UpdateCheck.line(checking, weekly.isChecked()));
    if (!line.contentEquals(updateLine.getText())) updateLine.setText(line);
    updateRow.setContentDescription(getString(R.string.update_check) + ", " + line);
    boolean focusWasUnder = underUpdates.hasFocus();
    boolean onNotNow = askNotNow != null && askNotNow.hasFocus();
    underUpdates.removeAllViews();
    askNotNow = null;
    askFocus = null;
    noteAction = null;
    if (ask.asking()) {
      underUpdates.addView(askNotifications());
    } else if (ask.offNote(weekly.isChecked(), notificationsShow())) {
      underUpdates.addView(notificationsOffNote());
    }
    switch (UpdateCheck.focusAfter(focusWasUnder, answered, ask.asking(), noteAction != null)) {
      case SENTENCE: (onNotNow ? askNotNow : askFocus).requestFocus(); break;
      case NOTE: noteAction.requestFocus(); break;
      case SWITCH: weekly.requestFocus(); break;
      default: break;
    }
    answered = false;
  }

  /** The sentence before Android's question, with Not now and Continue at the end. */
  private View askNotifications() {
    LinearLayout box = Ui.column(this);
    box.setPaddingRelative(Ui.dp(this, 56), 0, Ui.dp(this, 16), Ui.dp(this, 8));
    box.addView(Ui.secondary(this, getString(R.string.update_ask)));
    LinearLayout row = Ui.row(this);
    row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    row.setPadding(0, Ui.dp(this, 8), 0, 0);
    askNotNow = Ui.flat(this, getString(R.string.not_now), v -> {
      ask.notNow();
      answered = true;
      showUpdates();
    });
    row.addView(askNotNow);
    LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT);
    gap.setMarginStart(Ui.dp(this, 8));
    Button go = Ui.button(this, getString(R.string.continue_), v -> {
      if (ask.continued()) Permissions.request(this, new String[] {PermissionWhy.NOTIFICATIONS}, ASK_NOTIFY);
      // Focus waits on the note behind Android's dialog, and stays there after its answer.
      answered = true;
      showUpdates();
    });
    askFocus = go;
    row.addView(go, gap);
    box.addView(row);
    return box;
  }

  /**
   * Whenever the switch is on and a notification can't show: what won't happen, and the way to
   * fix it: Allow notifications brings up Android's question while it would still ask,
   * Open Settings opens Driveway's notification settings once it no longer does.
   */
  private View notificationsOffNote() {
    LinearLayout note = Ui.row(this);
    note.setGravity(Gravity.CENTER_VERTICAL);
    note.setBackground(Ui.rounded(this, R.color.accent_container, 12));
    note.setPaddingRelative(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
    TextView t = Ui.text(this, getString(R.string.update_notifications_off), 14, 400);
    t.setTextColor(Ui.color(this, R.color.on_accent_container));
    note.addView(t, Ui.weight());
    boolean willAsk = androidWillAsk();
    noteAction = Ui.flat(this, getString(UpdateCheck.noteAction(willAsk)), v -> {
      if (willAsk) {
        Permissions.request(this, new String[] {PermissionWhy.NOTIFICATIONS}, ASK_NOTIFY);
      } else {
        Permissions.notificationSettings(this);
      }
    });
    note.addView(noteAction);
    FrameLayout wrap = new FrameLayout(this);
    wrap.setPaddingRelative(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 12));
    wrap.addView(note);
    return wrap;
  }

  /**
   * Whether Driveway's notifications are on at the app level: the permission granted and
   * notifications on. A blocked App updates channel alone shows no note; it only stops
   * the weekly job (UpdateCheck.canNotify).
   */
  private boolean notificationsShow() {
    NotificationManager nm = getSystemService(NotificationManager.class);
    return Permissions.granted(this, PermissionWhy.NOTIFICATIONS) && nm != null && nm.areNotificationsEnabled();
  }

  /** Whether Android would show its notification question: not granted, and not refused for good. */
  private boolean androidWillAsk() {
    return !Permissions.granted(this, PermissionWhy.NOTIFICATIONS) && Permissions.canAsk(this, PermissionWhy.NOTIFICATIONS);
  }

  private View appIcon() {
    FrameLayout f = new FrameLayout(this);
    f.setBackground(Ui.rounded(this, R.color.icon_background, 12));
    ImageView v = new ImageView(this);
    v.setImageResource(R.drawable.ic_launcher_foreground);
    f.addView(v, new FrameLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
    f.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    f.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
    return f;
  }

  private String version() {
    try {
      return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
    } catch (PackageManager.NameNotFoundException e) {
      return "";
    }
  }

  @Override
  protected void onResume() {
    super.onResume();
    showPermissions();
    showUpdates();
  }

  // In a desktop window, Android's Settings opens beside Driveway, which
  // stays resumed: look again whenever the window comes forward.
  @Override
  public void onWindowFocusChanged(boolean focused) {
    super.onWindowFocusChanged(focused);
    if (focused) {
      showPermissions();
      showUpdates();
    }
  }

  /**
   * The Permissions card, rebuilt after Android answers and whenever the window comes back. Focus
   * on one of its buttons stays in the card (FocusChain.inCard), never dropped to the top of the page.
   */
  private void showPermissions() {
    int focusedRow = -1;
    for (int i = 0; i < permissionButtons.length; i++) {
      if (permissionButtons[i] != null && permissionButtons[i].hasFocus()) focusedRow = i;
    }
    permissions.removeAllViews();
    boolean nearby = MainActivity.hasLocalNetwork(this);
    boolean notify = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    permissions.addView(permissionRow(0, R.drawable.ic_wifi, R.string.nearby_devices,
        nearby ? R.string.nearby_on : R.string.nearby_off, nearby));
    permissions.addView(Ui.divider(this));
    permissions.addView(permissionRow(1, R.drawable.ic_notifications, R.string.notifications,
        notify ? R.string.notifications_on : R.string.notifications_off, notify));
    int to = FocusChain.inCard(focusedRow, new boolean[] {permissionButtons[0] != null, permissionButtons[1] != null});
    if (to >= 0) permissionButtons[to].requestFocus();
    else if (to == FocusChain.AFTER_CARD) afterPermissions.requestFocus();
  }

  private static final int ASK_NEARBY = 1, ASK_NOTIFY = 2;

  /**
   * A permission and its state; when it's off, an Allow button under the words
   * (they keep the width at large text): Android's dialog while it still asks,
   * Android's settings once the permission was refused for good (Permissions.allow). index is
   * the row's place in the card, where permissionButtons keeps its button.
   */
  private View permissionRow(int index, int icon, int name, int state, boolean on) {
    LinearLayout r = Ui.cardRow(this, Ui.icon(this, icon, R.color.muted, 24), getString(name), getString(state), null, null);
    permissionButtons[index] = null;
    if (!on) {
      boolean nearby = name == R.string.nearby_devices;
      String p = nearby ? MainActivity.LOCAL_NETWORK : Manifest.permission.POST_NOTIFICATIONS;
      View b = Ui.flat(this, getString(Permissions.allowLabel(this, p, nearby ? R.string.allow_nearby : R.string.allow_notifications)), v -> {
        if (nearby) Permissions.allow(this, ASK_NEARBY, MainActivity.LOCAL_NETWORK);
        else Permissions.allow(this, ASK_NOTIFY, Manifest.permission.POST_NOTIFICATIONS);
      });
      LinearLayout texts = (LinearLayout) r.getChildAt(1);
      texts.addView(b, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
          LinearLayout.LayoutParams.WRAP_CONTENT));
      permissionButtons[index] = b;
    }
    return r;
  }

  @Override
  public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
    Permissions.recordAnswer(this, permissions, results);
    showPermissions();
    showUpdates();
  }


  private void open(String url) {
    try {
      Links.open(this, url);
    } catch (ActivityNotFoundException e) {
      say(getString(R.string.no_browser_title), getString(R.string.no_browser, url));
    }
  }

  private void email(String version) {
    if (!Links.email(this, CONTACT, getString(R.string.about_title, version))) {
      say(getString(R.string.contact), getString(R.string.no_email, CONTACT));
    }
  }

  private void say(String title, String message) {
    TextView t = Ui.text(this, message, 15, 400);
    t.setTextIsSelectable(true);
    int pad = Ui.dp(this, 24);
    t.setPadding(pad, Ui.dp(this, 8), pad, 0);
    new AlertDialog.Builder(this).setTitle(title).setView(t).setPositiveButton(R.string.close, null).show();
  }

  @Override
  public boolean onKeyUp(int keyCode, KeyEvent event) {
    // Escape closes the page, as Back does.
    if (keyCode == KeyEvent.KEYCODE_ESCAPE && event.hasNoModifiers()) {
      finish();
      return true;
    }
    return super.onKeyUp(keyCode, event);
  }

  /**
   * A row that leaves the app says so to a screen reader, in the words every Merriment Labs app
   * uses: "<title>, <subtitle>, opens in browser", or "..., opens email".
   */
  private LinearLayout leaves(LinearLayout row, int title, String subtitle, boolean email) {
    row.setContentDescription(getString(email ? R.string.about_row_email : R.string.about_row_browser, getString(title), subtitle));
    return row;
  }
}
