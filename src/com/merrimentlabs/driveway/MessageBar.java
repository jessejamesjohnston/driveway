// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The page's bottom message bar (consistency rule 35): a bar drawn inside the page, in the pinned
 * slot under the scrolling column, never a system toast and never a dialog. One message at a
 * time; a new one replaces the one showing.
 *
 * <ul>
 *   <li>It shows for Android's recommended time for its content (the person's "time to take
 *       action" setting): from 6 seconds, or 10 with an action (rule 35, UpdateCheck.barMillis).
 *   <li>It is announced to screen readers when it appears.
 *   <li>Its action and its Close button take keyboard focus, and it stays while either has it.
 *   <li>It never takes focus when it appears. Its controls are the next Tab stops after the view
 *       that asked ({@link #between}), before the one after it (FocusChain); when it closes while
 *       one of them has focus, focus goes back to the view that asked.
 * </ul>
 */
final class MessageBar {
  private final Context c;
  private final LinearLayout slot;
  private View showing;
  private final Runnable timeout = this::dismiss;
  private View before, after;

  /** The bar lives in page's pinned slot, which it shows plain (no card strip, no hairline). */
  MessageBar(Ui.Page page) {
    c = page.bar.getContext();
    slot = page.bar;
    View strip = (View) slot.getParent();
    strip.setBackground(null);
    if (strip instanceof ViewGroup && ((ViewGroup) strip).getChildCount() > 1) ((ViewGroup) strip).getChildAt(0).setVisibility(View.GONE);
  }

  /** The view whose answer the bar shows (it comes before the bar for Tab), and the one after the bar. */
  void between(View before, View after) {
    this.before = before;
    this.after = after;
  }

  private static int id(View v) {
    if (v.getId() == View.NO_ID) v.setId(View.generateViewId());
    return v.getId();
  }

  /** Shows text, with an action button when actionLabel and action are given (pressing it also closes the bar). */
  void show(String text, String actionLabel, Runnable action) {
    dismiss();
    LinearLayout bar = Ui.row(c);
    bar.setBackground(Ui.rounded(c, R.color.bar_bg, 12));
    bar.setMinimumHeight(Ui.dp(c, 48));
    bar.setPaddingRelative(Ui.dp(c, 16), 0, Ui.dp(c, 4), 0);
    bar.setGravity(Gravity.CENTER_VERTICAL);
    TextView t = Ui.text(c, text, 14, 400);
    t.setTextColor(Ui.color(c, R.color.bar_ink));
    t.setPadding(0, Ui.dp(c, 12), 0, Ui.dp(c, 12));
    bar.addView(t, Ui.weight());
    boolean hasAction = actionLabel != null && action != null;
    if (hasAction) {
      Button b = Ui.flat(c, actionLabel, v -> {
        dismiss();
        action.run();
      });
      b.setTextColor(Ui.color(c, R.color.bar_action));
      bar.addView(b);
    }
    ImageButton close = Ui.iconButton(c, R.drawable.ic_close, c.getString(R.string.close), v -> dismiss());
    close.setImageTintList(ColorStateList.valueOf(Ui.color(c, R.color.bar_ink)));
    bar.addView(close);
    // Read out when it appears.
    bar.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    // While the keyboard is on the bar (its action or Close), it waits; leaving starts the time again.
    long ms = timeoutMillis(hasAction);
    // A control hears that it lost focus while the bar still counts it as its focused child, so
    // whether the keyboard has left the bar is read after the change is done, not in the callback.
    View.OnFocusChangeListener focus = (v, has) -> {
      bar.removeCallbacks(timeout);
      bar.post(() -> {
        bar.removeCallbacks(timeout);
        if (showing == bar && !bar.hasFocus()) bar.postDelayed(timeout, ms);
      });
    };
    for (int i = 1; i < bar.getChildCount(); i++) bar.getChildAt(i).setOnFocusChangeListener(focus);
    slot.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    showing = bar;
    if (before != null && after != null) {
      int[] controls = new int[bar.getChildCount() - 1];
      for (int i = 1; i < bar.getChildCount(); i++) controls[i - 1] = id(bar.getChildAt(i));
      for (int[] link : FocusChain.links(id(before), controls, id(after))) {
        View from = slot.getRootView().findViewById(link[0]);
        if (from != null) from.setNextFocusForwardId(link[1]);
      }
      // A screen reader reads it in the same place.
      bar.setAccessibilityTraversalAfter(before.getId());
      after.setAccessibilityTraversalAfter(id(bar));
    }
    bar.postDelayed(timeout, ms);
  }

  void dismiss() {
    if (showing == null) return;
    showing.removeCallbacks(timeout);
    boolean hadFocus = showing.hasFocus();
    if (before != null && after != null) {
      before.setNextFocusForwardId(View.NO_ID);
      after.setAccessibilityTraversalAfter(View.NO_ID);
    }
    // Focus on the bar goes back to the view that asked, never lost to the top of the page.
    if (hadFocus && before != null) before.requestFocus();
    slot.removeView(showing);
    showing = null;
  }

  /** Android's recommended time for a bar of text and an icon, with controls when it has an action. */
  private long timeoutMillis(boolean hasAction) {
    AccessibilityManager am = c.getSystemService(AccessibilityManager.class);
    return UpdateCheck.barMillis(hasAction, am == null ? null : (base, action) -> am.getRecommendedTimeoutMillis(base,
        AccessibilityManager.FLAG_CONTENT_TEXT | AccessibilityManager.FLAG_CONTENT_ICONS
            | (action ? AccessibilityManager.FLAG_CONTENT_CONTROLS : 0)));
  }
}
