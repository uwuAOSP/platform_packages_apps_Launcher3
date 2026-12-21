/*
 * SPDX-FileCopyrightText: 2026 The ArkUI Project
 * SPDX-FileCopyrightText: The uwuAOSP Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.quickstep;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.WindowManager;

import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import com.android.internal.graphics.drawable.BackgroundBlurDrawable;

import java.util.function.Consumer;

/**
 * Material 3 Expressive corner drop slot for Moment Compact.
 * Anchors a frosted dynamic-color circular badge at the upper-right target position and morphs it
 * in-place into a 1:1 16:9 landing preview slot when the swipe enters the activation zone.
 */
final class MomentCompactDropTarget extends Drawable {
    private static final float TARGET_SLOT_INSET_DP = 4f;
    private static final float MAX_BLUR_RADIUS_DP = 28f;

    private final View mHost;
    private final WindowManager mWindowManager;
    private final Consumer<Boolean> mBlurListener;
    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mIconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArgbEvaluator mColorEvaluator = new ArgbEvaluator();
    private final RectF mBounds = new RectF();
    private final RectF mCircle = new RectF();
    private final RectF mTargetBounds = new RectF();
    private final RectF mSlotBounds = new RectF();
    private final Rect mRoundedBounds = new Rect();
    private final BackgroundBlurDrawable mBlur;
    private final float mDensity;
    private final SpringAnimation mRevealSpring;
    private final int[] mHostLocation = new int[2];

    private final int mIdleFillColor;
    private final int mActiveFillColor;
    private final int mIdleStrokeColor;
    private final int mActiveStrokeColor;
    private final int mIconColor;

    private float mTargetCornerRadius;
    private float mVisibility;
    private float mReveal;
    private float mProximity;
    private float mRadius;
    private float mIconX;
    private float mIconY;
    private float mIconAlpha;
    private float mReleaseVisibility;
    private float mReleaseOutset;
    private boolean mBlurEnabled;
    private boolean mReleasing;
    private boolean mClosed;
    private boolean mSelected;
    private ValueAnimator mFade;

    MomentCompactDropTarget(View host, RectF targetBounds, float targetCornerRadius) {
        mHost = host;
        mDensity = host.getResources().getDisplayMetrics().density;
        mTargetBounds.set(targetBounds);
        mTargetCornerRadius = targetCornerRadius;

        final Context context = host.getContext();
        final boolean dark = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        mIdleFillColor = context.getColor(dark
                ? android.R.color.system_neutral1_800
                : android.R.color.system_neutral1_100);
        mActiveFillColor = context.getColor(dark
                ? android.R.color.system_accent1_800
                : android.R.color.system_accent1_100);
        mIdleStrokeColor = context.getColor(dark
                ? android.R.color.system_neutral2_600
                : android.R.color.system_neutral2_300);
        mActiveStrokeColor = context.getColor(dark
                ? android.R.color.system_accent1_200
                : android.R.color.system_accent1_600);
        mIconColor = context.getColor(dark
                ? android.R.color.system_neutral1_100
                : android.R.color.system_neutral1_900);

        mFillPaint.setStyle(Paint.Style.FILL);
        mStrokePaint.setStyle(Paint.Style.STROKE);
        mIconPaint.setStyle(Paint.Style.STROKE);
        mIconPaint.setStrokeCap(Paint.Cap.ROUND);
        mIconPaint.setStrokeJoin(Paint.Join.ROUND);

        mWindowManager = context.getSystemService(WindowManager.class);
        mBlur = host.getViewRootImpl() == null ? null
                : host.getViewRootImpl().createBackgroundBlurDrawable();
        if (mBlur != null) {
            mBlur.setAlpha(0);
            mBlur.setBlurRadius(0);
            mBlur.setVisible(false, false);
        }
        // Material 3 Expressive spatial spring with restrained bounce for in-place slot reveal.
        mRevealSpring = new SpringAnimation(new FloatValueHolder(0f));
        mRevealSpring.setSpring(new SpringForce(0f)
                .setStiffness(500f)
                .setDampingRatio(0.74f));
        mRevealSpring.setMinimumVisibleChange(.001f);
        mRevealSpring.addUpdateListener((animation, value, velocity) -> {
            if (mClosed || mReleasing) return;
            mReveal = Math.max(0f, value);
            update();
        });
        mBlurListener = enabled -> {
            if (mClosed) return;
            mBlurEnabled = enabled;
            update();
        };
        setBounds(0, 0, host.getWidth(), host.getHeight());
        host.getOverlay().add(this);
        mWindowManager.addCrossWindowBlurEnabledListener(
                context.getMainExecutor(), mBlurListener);
    }

    void setTargetBounds(RectF targetBounds, float targetCornerRadius) {
        if (mClosed || mReleasing) return;
        mTargetBounds.set(targetBounds);
        mTargetCornerRadius = targetCornerRadius;
        update();
    }

    void onMotion(float distance, float proximity, boolean selected) {
        if (mClosed || mReleasing) return;
        mVisibility = smoothstep((distance / Math.max(1, mHost.getHeight()) - .28f) / .12f);
        mProximity = proximity;
        if (mSelected != selected) {
            mSelected = selected;
            mRevealSpring.animateToFinalPosition(selected ? 1f : 0f);
        }
        update();
    }

    private void update() {
        if (mClosed) return;
        final float width = mHost.getWidth();
        final float height = mHost.getHeight();
        if (width <= 0 || height <= 0 || mTargetBounds.isEmpty()) return;

        final float slotInset = TARGET_SLOT_INSET_DP * mDensity;
        mSlotBounds.set(mTargetBounds);
        mSlotBounds.inset(-slotInset, -slotInset);

        if (!mReleasing) {
            final float baseRadius = 24f * mDensity;
            final float circleRadius = baseRadius * (0.86f + 0.14f * mVisibility + 0.12f * mProximity);
            mIconX = mTargetBounds.centerX();
            mIconY = mTargetBounds.top + Math.min(mTargetBounds.height() * 0.42f, 44f * mDensity);
            mCircle.set(
                    mIconX - circleRadius,
                    mIconY - circleRadius,
                    mIconX + circleRadius,
                    mIconY + circleRadius);

            // Allow subtle M3E spring overshoot on bounds, clamped non-negative on corner radius.
            interpolate(mCircle, mSlotBounds, mReveal, mBounds);
            final float slotCorner = mTargetCornerRadius + slotInset;
            mRadius = Math.max(0f, circleRadius + (slotCorner - circleRadius) * clamp(mReveal));
            mIconAlpha = mVisibility * (1f - clamp(mReveal * 2.4f));
        } else {
            mBounds.set(mSlotBounds);
            mBounds.inset(-mReleaseOutset, -mReleaseOutset);
            mRadius = mTargetCornerRadius + slotInset + mReleaseOutset;
            mIconAlpha = 0f;
        }
        updateBlur();
        invalidateSelf();
    }

    void beginRelease() {
        if (mClosed || mReleasing) return;
        mReleasing = true;
        mRevealSpring.cancel();
        mReveal = 1f;
        mReleaseVisibility = mVisibility;
        mReleaseOutset = 0f;
        mIconAlpha = 0f;
    }

    void updateRelease(float progress) {
        if (mClosed) return;
        beginRelease();
        // Keep the 1:1 drop slot steady while the card flies in, then dissolve cleanly on landing.
        final float fadePhase = clamp((progress - 0.65f) / 0.35f);
        mReleaseOutset = 3f * mDensity * fadePhase;
        mVisibility = mReleaseVisibility * (1f - smoothstep(fadePhase));
        update();
    }

    void dismiss() {
        if (mClosed || mFade != null) return;
        mReleasing = true;
        mRevealSpring.cancel();
        mFade = ValueAnimator.ofFloat(mVisibility, 0f);
        mFade.setDuration(120);
        mFade.addUpdateListener(animation -> {
            mVisibility = (float) animation.getAnimatedValue();
            updateBlur();
            invalidateSelf();
        });
        mFade.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) { close(); }
        });
        mFade.start();
    }

    private int currentFillColor() {
        return (int) mColorEvaluator.evaluate(clamp(mReveal), mIdleFillColor, mActiveFillColor);
    }

    private int currentStrokeColor() {
        return (int) mColorEvaluator.evaluate(clamp(mReveal), mIdleStrokeColor, mActiveStrokeColor);
    }

    private void updateBlur() {
        if (mBlur == null) return;
        final float vis = clamp(mVisibility);
        mHost.getLocationOnScreen(mHostLocation);
        final boolean show = vis > 0.01f && mBlurEnabled;
        mBlur.setVisible(show, false);
        if (!show) {
            mBlur.setAlpha(0);
            mBlur.setBlurRadius(0);
            return;
        }
        // Progressive blur radius ramping smoothly from 0 as the badge/slot appears.
        final int blurRadius = Math.round(MAX_BLUR_RADIUS_DP * mDensity * vis);
        final float tintAlpha = (0.64f - 0.10f * clamp(mReveal)) * vis;
        final int tint = withAlpha(currentFillColor(), tintAlpha);
        mBlur.setAlpha(Math.round(255 * vis));
        mBlur.setBlurRadius(blurRadius);
        mBlur.setColor(tint);
        mBlur.setCornerRadius(mRadius);
        mBounds.roundOut(mRoundedBounds);
        mRoundedBounds.offset(mHostLocation[0], mHostLocation[1]);
        mBlur.setBounds(mRoundedBounds);
    }

    @Override
    public void draw(Canvas canvas) {
        final float vis = clamp(mVisibility);
        if (mClosed || vis <= 0.005f || mBounds.isEmpty()) return;

        if (mBlur != null && mBlurEnabled && canvas.isHardwareAccelerated()) {
            canvas.save();
            canvas.translate(-mHostLocation[0], -mHostLocation[1]);
            mBlur.draw(canvas);
            canvas.restore();
        } else {
            final float fallbackAlpha = (0.86f - 0.08f * clamp(mReveal)) * vis;
            mFillPaint.setColor(withAlpha(currentFillColor(), fallbackAlpha));
            canvas.drawRoundRect(mBounds, mRadius, mRadius, mFillPaint);
        }

        // Crisp M3 border: subtle outlineVariant at rest -> bold 3.2dp primary when active.
        final float rev = clamp(mReveal);
        final float strokeAlpha = (0.48f + 0.48f * rev) * vis;
        mStrokePaint.setColor(withAlpha(currentStrokeColor(), strokeAlpha));
        mStrokePaint.setStrokeWidth((1.5f + 1.7f * rev) * mDensity);
        canvas.drawRoundRect(mBounds, mRadius, mRadius, mStrokePaint);

        if (mIconAlpha > 0.01f) {
            mIconPaint.setColor(withAlpha(mIconColor, mIconAlpha));
            mIconPaint.setStrokeWidth(1.8f * mDensity);
            // Clean M3 floating-window glyph (outer frame + upper-right mini window).
            final float halfW = 8.5f * mDensity;
            final float halfH = 7f * mDensity;
            final RectF outer = new RectF(
                    mIconX - halfW, mIconY - halfH,
                    mIconX + halfW, mIconY + halfH);
            canvas.drawRoundRect(outer, 3f * mDensity, 3f * mDensity, mIconPaint);
            mFillPaint.setColor(withAlpha(mIconColor, mIconAlpha));
            final RectF pip = new RectF(
                    mIconX + 0.5f * mDensity, mIconY - halfH + 2.2f * mDensity,
                    mIconX + halfW - 2.2f * mDensity, mIconY + 0.5f * mDensity);
            canvas.drawRoundRect(pip, 1.5f * mDensity, 1.5f * mDensity, mFillPaint);
        }
    }

    void close() {
        if (mClosed) return;
        mClosed = true;
        mRevealSpring.cancel();
        if (mFade != null) mFade.cancel();
        mWindowManager.removeCrossWindowBlurEnabledListener(mBlurListener);
        if (mBlur != null) {
            mBlur.setAlpha(0);
            mBlur.setBlurRadius(0);
            mBlur.setVisible(false, false);
        }
        mHost.getOverlay().remove(this);
    }

    private static int withAlpha(int color, float alpha) {
        final int a = Math.round(255f * clamp(alpha));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private static float clamp(float value) { return Math.max(0f, Math.min(1f, value)); }

    private static float smoothstep(float value) {
        final float p = clamp(value);
        return p * p * (3f - 2f * p);
    }

    private static void interpolate(RectF from, RectF to, float p, RectF out) {
        out.set(from.left + (to.left - from.left) * p,
                from.top + (to.top - from.top) * p,
                from.right + (to.right - from.right) * p,
                from.bottom + (to.bottom - from.bottom) * p);
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter filter) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
