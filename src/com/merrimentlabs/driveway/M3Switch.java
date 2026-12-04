// SPDX-License-Identifier: Apache-2.0
package com.merrimentlabs.driveway;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Checkable;

/**
 * A Material 3 switch drawn by Driveway itself (the app has no Material library, and the
 * platform Switch draws the older, smaller style): the track and thumb of {@link SwitchSpec}, in
 * Driveway's colors. Off: an outlined track (switch_track_off, outline) with a small outline
 * thumb. On: an accent track with a larger on_accent thumb. Pressed: the thumb grows to 28dp. A
 * hover or focus halo sits behind the thumb, and the focus ring is the app's own (Ui.focusRing).
 *
 * <p>In a right-to-left layout it mirrors, as the platform switch does: off at the right, on at
 * the left; its margin is an end margin, so its drawn start edge meets the trailing icons there.
 *
 * <p>It is one focus stop that Space, Enter and a tap flip, and a screen reader hears it as a
 * switch with its on or off state and its content description. The view is exactly the track's
 * width, so its drawn end edge is its box's end edge.
 */
final class M3Switch extends View implements Checkable {
  /** Called when the person flips the switch (not when the app sets it). */
  interface OnChange {
    void changed(boolean on);
  }

  private boolean checked;
  private float position;
  private ValueAnimator anim;
  private OnChange onChange;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF rect = new RectF();

  M3Switch(Context c) {
    super(c);
    setClickable(true);
    setFocusable(true);
    Ui.focusRing(this, 24);
    setOnClickListener(v -> {
      setChecked(!checked);
      if (onChange != null) onChange.changed(checked);
    });
  }

  void setOnChange(OnChange l) {
    onChange = l;
  }

  @Override
  public void setChecked(boolean on) {
    if (on == checked) return;
    checked = on;
    float to = on ? 1 : 0;
    if (anim != null) anim.cancel();
    if (isAttachedToWindow() && Ui.motion()) {
      anim = ValueAnimator.ofFloat(position, to).setDuration(150);
      anim.setInterpolator(Ui.EASE_OUT);
      anim.addUpdateListener(a -> {
        position = (float) a.getAnimatedValue();
        invalidate();
      });
      anim.start();
    } else {
      position = to;
      invalidate();
    }
    refreshDrawableState();
  }

  @Override
  public boolean isChecked() {
    return checked;
  }

  @Override
  public void toggle() {
    setChecked(!checked);
  }

  @Override
  protected void onMeasure(int widthSpec, int heightSpec) {
    setMeasuredDimension(Ui.dp(getContext(), SwitchSpec.VIEW_WIDTH), Ui.dp(getContext(), SwitchSpec.VIEW_HEIGHT));
  }

  @Override
  public boolean onHoverEvent(MotionEvent e) {
    invalidate();
    return super.onHoverEvent(e);
  }

  @Override
  protected void drawableStateChanged() {
    super.drawableStateChanged();
    invalidate();
  }

  private float px(float dp) {
    return dp * getResources().getDisplayMetrics().density;
  }

  @Override
  protected void onDraw(Canvas canvas) {
    Context c = getContext();
    float d = getResources().getDisplayMetrics().density;
    float w = getWidth() / d, h = getHeight() / d;
    float[] t = SwitchSpec.track(w, h);
    rect.set(px(t[0]), px(t[1]), px(t[2]), px(t[3]));
    float r = px(SwitchSpec.TRACK_HEIGHT / 2);
    int accent = Ui.color(c, R.color.accent), outline = Ui.color(c, R.color.outline);
    // The track: the off fill and outline fade into the accent as the thumb travels.
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(blend(Ui.color(c, R.color.switch_track_off), accent, position));
    canvas.drawRoundRect(rect, r, r, paint);
    if (position < 1) {
      float o = px(SwitchSpec.OUTLINE);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(o);
      paint.setColor(Ui.withAlpha(outline, 1 - position));
      rect.inset(o / 2, o / 2);
      canvas.drawRoundRect(rect, r - o / 2, r - o / 2, paint);
      paint.setStyle(Paint.Style.FILL);
    }
    // Mirrored in a right-to-left layout: on is at the left. The halo and the pressed thumb follow cx.
    boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
    float cx = px(SwitchSpec.thumbCenterX(w, position, rtl)), cy = getHeight() / 2f;
    // The hover or focus halo: a 40dp circle in the thumb's color at a low alpha.
    if (isHovered() || isFocused() || isPressed()) {
      int halo = checked ? accent : Ui.color(c, R.color.ink);
      paint.setColor(Ui.withAlpha(halo, isPressed() ? 0.10f : 0.08f));
      canvas.drawCircle(cx, cy, px(20), paint);
    }
    float size = SwitchSpec.THUMB_OFF + (SwitchSpec.THUMB_ON - SwitchSpec.THUMB_OFF) * position;
    if (isPressed()) size = SwitchSpec.THUMB_PRESSED;
    paint.setColor(blend(outline, Ui.color(c, R.color.on_accent), position));
    canvas.drawCircle(cx, cy, px(size / 2), paint);
  }

  private static int blend(int a, int b, float f) {
    int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF, aa = (a >>> 24);
    int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF, ba = (b >>> 24);
    return (Math.round(aa + (ba - aa) * f) << 24) | (Math.round(ar + (br - ar) * f) << 16)
        | (Math.round(ag + (bg - ag) * f) << 8) | Math.round(ab + (bb - ab) * f);
  }

  @Override
  public CharSequence getAccessibilityClassName() {
    return android.widget.Switch.class.getName();
  }

  @Override
  @SuppressWarnings("deprecation") // setChecked(boolean) is the only form before Android 16 (API 36)
  public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
    super.onInitializeAccessibilityNodeInfo(info);
    info.setCheckable(true);
    if (android.os.Build.VERSION.SDK_INT >= 36) {
      info.setChecked(checked ? AccessibilityNodeInfo.CHECKED_STATE_TRUE : AccessibilityNodeInfo.CHECKED_STATE_FALSE);
    } else {
      info.setChecked(checked);
    }
    info.setStateDescription(getContext().getString(checked ? R.string.on : R.string.off));
  }

  @Override
  public void onInitializeAccessibilityEvent(AccessibilityEvent event) {
    super.onInitializeAccessibilityEvent(event);
    event.setChecked(checked);
  }
}
