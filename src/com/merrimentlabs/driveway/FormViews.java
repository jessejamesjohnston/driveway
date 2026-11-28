// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The building blocks of a server's form, shared by every kind of server: a
 * labeled text field, a field label, a settings card and a section heading
 * over a card. They hold no state; ServerActivity decides what goes where.
 */
final class FormViews {
  private FormViews() {}

  /**
   * A labeled, outlined text field. The label is tied to the field for
   * screen readers. A hint too long to stay readable inside the field at
   * large text sizes is shown below it instead (and still read out with the
   * field).
   */
  static EditText field(Context c, LinearLayout parent, String label, String hint, String value, int inputType) {
    TextView l = label(c, label);
    parent.addView(l);
    EditText e = new EditText(c);
    e.setId(View.generateViewId());
    // The form is carried over by Kept, never into saved state (passwords).
    e.setSaveEnabled(false);
    l.setLabelFor(e.getId());
    e.setSingleLine(true);
    e.setInputType(inputType);
    e.setImeOptions(EditorInfo.IME_ACTION_NEXT);
    // Next and Enter go to the next field in reading order (down the first column, then the
    // second). Android's own choice is the nearest field below, which in two columns can be in
    // the other column (Server to Password, skipping User name). After the last field, Android's.
    e.setOnEditorActionListener((v, action, event) -> {
      boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER;
      if (action != EditorInfo.IME_ACTION_NEXT && !(action == EditorInfo.IME_NULL && enter)) return false;
      EditText to = nextField((EditText) v);
      if (to == null) return false;
      if (event == null || event.getAction() == KeyEvent.ACTION_DOWN) to.requestFocus();
      return true;
    });
    e.setMinHeight(Ui.dp(c, 52));
    e.setTypeface(Ui.face(c, 400));
    // Dimmed, with the outline, while a connection uses the form (lockForm).
    e.setTextColor(Ui.fieldInk(c));
    e.setHintTextColor(Ui.fieldHint(c));
    e.setTextSize(16);
    e.setBackground(Ui.outlined(c));
    e.setPaddingRelative(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0);
    if (value != null) e.setText(value);
    parent.addView(e, Ui.matchWidth());
    // Why the field can't be used, right under it (shown by ServerActivity.markProblem), so the
    // sentence is next to the field it is about on every window size: on a laptop window or
    // above a phone's keyboard the form's own status line can be out of sight.
    TextView problem = Ui.secondary(c, "");
    problem.setTextColor(Ui.color(c, R.color.trust_ink));
    problem.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), 0);
    problem.setVisibility(View.GONE);
    Ui.announces(problem);
    parent.addView(problem);
    e.setTag(problem);
    if (hint != null && hint.length() > LONG_HINT) {
      TextView help = Ui.secondary(c, hint);
      help.setPadding(Ui.dp(c, 4), Ui.dp(c, 4), Ui.dp(c, 4), 0);
      help.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      parent.addView(help);
      e.setAccessibilityDelegate(new View.AccessibilityDelegate() {
        @Override
        public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
          super.onInitializeAccessibilityNodeInfo(host, info);
          info.setHintText(hint);
        }
      });
    } else {
      e.setHint(hint);
    }
    return e;
  }

  /** The line under a field made by field() that says why it can't be used, or null for another field. */
  /** The field after e in its window, in the form's (reading) order: FieldOrder over the usable ones. */
  static EditText nextField(EditText e) {
    java.util.List<EditText> all = new java.util.ArrayList<>();
    collect(e.getRootView(), all);
    boolean[] usable = new boolean[all.size()];
    for (int i = 0; i < usable.length; i++) {
      EditText f = all.get(i);
      usable[i] = f.isShown() && f.isEnabled() && f.isFocusable();
    }
    int i = FieldOrder.after(all.indexOf(e), usable);
    return i < 0 ? null : all.get(i);
  }

  private static void collect(View v, java.util.List<EditText> out) {
    if (v instanceof EditText) out.add((EditText) v);
    if (v instanceof android.view.ViewGroup) {
      android.view.ViewGroup g = (android.view.ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
    }
  }

  static TextView problemLine(EditText e) {
    return e.getTag() instanceof TextView ? (TextView) e.getTag() : null;
  }

  /** Hints longer than this (characters) go below their field. */
  static final int LONG_HINT = 24;

  static TextView label(Context c, String s) {
    TextView t = Ui.text(c, s, 14, 500);
    t.setTextColor(Ui.color(c, R.color.muted));
    t.setPadding(Ui.dp(c, 4), Ui.dp(c, 12), 0, Ui.dp(c, 4));
    return t;
  }

  /** A group's card: fields inside, 16dp in. */
  static LinearLayout group(Context c) {
    LinearLayout card = Ui.card(c);
    card.setPadding(Ui.dp(c, 16), Ui.dp(c, 4), Ui.dp(c, 16), Ui.dp(c, 16));
    return card;
  }

  /** A section label over its card. */
  static LinearLayout section(Context c, int label, LinearLayout card) {
    LinearLayout s = Ui.column(c);
    s.addView(Ui.heading(c, c.getString(label)));
    s.addView(card);
    return s;
  }
}
