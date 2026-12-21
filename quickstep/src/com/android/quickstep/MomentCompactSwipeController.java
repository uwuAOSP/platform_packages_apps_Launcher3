/*
 * SPDX-FileCopyrightText: 2026 Aura
 * SPDX-FileCopyrightText: 2026 The ArkUI Project
 * SPDX-FileCopyrightText: The uwuAOSP Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.quickstep;

import static com.android.launcher3.util.Executors.MAIN_EXECUTOR;
import static com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR;

import android.app.TaskInfo;
import android.app.WindowConfiguration;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.IRemoteCallback;
import android.os.Looper;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.RemoteAnimationTarget;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.android.launcher3.uioverrides.QuickstepLauncher;
import com.android.systemui.shared.recents.model.ThumbnailData;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Coordinates the swipe-up-to-Moment-Compact gesture with an anchored M3 Expressive drop slot
 * and a seamless live-snapshot crossfade into the 16:9 WM-owned Moment Compact window.
 */
final class MomentCompactSwipeController {
    private static final String TAG = "MomentCompactSwipe";
    private final Context mContext;
    private final float mDensity;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Runnable mRemoveCover = this::removeCover;
    private int mTaskId = -1;
    private int mDisplayId;
    private boolean mAllowed;
    private boolean mRejected;
    private boolean mCandidate;
    private boolean mCommitted;
    private MomentCompactDropTarget mDropTarget;
    private FrameLayout mCover;
    private FrameLayout mCard;
    private int mVeilColor;
    private final RectF mCoverRect = new RectF();
    private float mCoverRadius;
    private boolean mCoverRequested;
    private boolean mCoverFading;
    private final java.util.ArrayList<Runnable> mCoverContinuations = new java.util.ArrayList<>();
    private WindowManager mCoverManager;
    private QuickstepLauncher mLauncher;
    private TaskInfo mTask;
    private final RectF mPreviewTarget = new RectF();
    private final RectF mTarget = new RectF();
    private Insets mSystemBarInsets = Insets.NONE;
    private int mDisplayHeight;

    MomentCompactSwipeController(Context context) {
        mContext = context;
        mDensity = context.getResources().getDisplayMetrics().density;
    }

    void onMotion(MotionEvent event, float downX, float downY, boolean rejected,
            TaskInfo task, QuickstepLauncher launcher) {
        if (mCommitted) return;
        mRejected |= rejected || event.getActionMasked() == MotionEvent.ACTION_CANCEL;
        mLauncher = launcher;
        if (mRejected || !eligible(task) || launcher == null) {
            mCandidate = false;
            dismissHint();
            return;
        }
        if (mTaskId != task.taskId) {
            mTaskId = task.taskId;
            mDisplayId = task.displayId;
            mAllowed = false;
            final int taskId = mTaskId;
            final int displayId = mDisplayId;
            UI_HELPER_EXECUTOR.execute(() -> {
                boolean allowed = false;
                try {
                    allowed = WindowManagerGlobal.getWindowManagerService()
                            .canEnterMomentCompact(taskId, displayId);
                } catch (RemoteException | RuntimeException e) {
                    Log.w(TAG, "Compact availability unavailable", e);
                }
                final boolean result = allowed;
                MAIN_EXECUTOR.execute(() -> {
                    if (!mRejected && mTaskId == taskId) mAllowed = result;
                });
            });
        }
        final View root = launcher.getRootView();
        final int width = root.getWidth(), height = root.getHeight();
        if (width <= 0 || height <= width || downY < height - dp(100)) {
            mCandidate = false;
            dismissHint();
            return;
        }
        final float x = event.getX(), y = event.getY();
        final float up = downY - y;
        final float dx = (x / width - .86f) / .43f;
        final float dy = Math.max(0f, y / height - .14f) / .20f;
        final float distance = (float) Math.hypot(dx, dy);
        final float visibility = Math.max(0f, Math.min(1f, (up / height - .28f) / .12f));
        final boolean wasCandidate = mCandidate;
        mCandidate = mAllowed && x >= 0 && x <= width && y >= 0
                && visibility >= .5f && distance <= (wasCandidate ? 1.12f : 1f);
        if (mCandidate && !wasCandidate) {
            root.performHapticFeedback(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE);
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP && !mCandidate) {
            dismissHint();
        } else if (mAllowed && visibility > 0f) {
            computeTargetBounds(root, mPreviewTarget);
            final float targetCorner = getLogicalCornerRadius() * .25f;
            if (mDropTarget == null) {
                mDropTarget = new MomentCompactDropTarget(root, mPreviewTarget, targetCorner);
            } else {
                mDropTarget.setTargetBounds(mPreviewTarget, targetCorner);
            }
            final float proximity = Math.max(0f, Math.min(1f, (1.5f - distance) / .5f));
            mDropTarget.onMotion(up, proximity * proximity * (3f - 2f * proximity), mCandidate);
        } else if (mDropTarget != null) {
            mDropTarget.onMotion(up, 0f, false);
        }
    }

    private void computeTargetBounds(View root, RectF out) {
        final Insets bars = root.getRootWindowInsets() == null ? Insets.NONE
                : root.getRootWindowInsets().getInsetsIgnoringVisibility(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        mSystemBarInsets = bars;
        mDisplayHeight = root.getHeight();
        final float width = (root.getWidth() - bars.left - bars.right) * .25f;
        final float height = Math.min(width * 16f / 9f,
                root.getHeight() - bars.top - bars.bottom);
        final float left = root.getWidth() - bars.right - width - dp(16);
        final float top = bars.top + dp(12);
        out.set(left, top, left + width, top + height);
    }

    Insets getSystemBarInsets() { return mSystemBarInsets; }

    private boolean eligible(TaskInfo task) {
        return task != null && task.displayId == 0 && task.userId == UserHandle.myUserId()
                && task.getActivityType() == WindowConfiguration.ACTIVITY_TYPE_STANDARD
                && task.getWindowingMode() == WindowConfiguration.WINDOWING_MODE_FULLSCREEN
                && task.isResizeable && task.supportsMultiWindow && task.topActivity != null
                && (task.pictureInPictureParams == null
                        || !task.pictureInPictureParams.isAutoEnterEnabled());
    }

    boolean isCandidate() { return mCandidate && !mRejected; }
    boolean isCommitted() { return mCommitted; }
    RectF getTarget() { return new RectF(mTarget); }
    float getLogicalCornerRadius() { return dp(28); }

    boolean commit(RemoteAnimationTarget target, QuickstepLauncher launcher) {
        if (!isCandidate() || target == null || target.taskId != mTaskId
                || !eligible(target.taskInfo) || launcher == null) return false;
        final View root = launcher.getRootView();
        computeTargetBounds(root, mTarget);
        mCoverRadius = getLogicalCornerRadius() * .25f;
        mTask = target.taskInfo;
        mVeilColor = veilFallbackColor(mTask);
        mCommitted = true;
        mCoverRect.set(mTarget);
        if (mDropTarget != null) mDropTarget.beginRelease();
        return true;
    }

    private int dp(float value) { return Math.round(value * mDensity); }

    private GradientDrawable background(int color) {
        final GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(mCoverRadius);
        return drawable;
    }

    void updateTaskBounds(RectF bounds) {
        // The drop slot stays anchored at the 1:1 target rect rather than chasing the card.
    }

    private void dismissHint() {
        if (mDropTarget != null) {
            mDropTarget.dismiss();
            mDropTarget = null;
        }
    }

    private int veilFallbackColor(TaskInfo task) {
        final int color = task != null && task.taskDescription != null
                ? task.taskDescription.getBackgroundColor() : Color.TRANSPARENT;
        if (Color.alpha(color) == 255) return color;
        final int uiMode = task == null ? mContext.getResources().getConfiguration().uiMode
                : task.configuration.uiMode;
        return (uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                ? 0xff202124 : 0xfffafafa;
    }

    /** Keeps the live app surface unobstructed during flight; dissolves the drop slot on arrival. */
    void updateCover(RectF rect, float progress, float radius) {
        if (!mCommitted || mCoverFading) return;
        if (mDropTarget != null) {
            mDropTarget.updateRelease(progress);
            if (progress >= 1f) {
                mDropTarget.close();
                mDropTarget = null;
            }
        }
        mCoverRect.set(rect);
        mCoverRadius = radius;
    }

    private void applyCoverPose() {
        if (mCard == null) return;
        mCard.setPivotX(0f);
        mCard.setPivotY(0f);
        mCard.setTranslationX(mCoverRect.left);
        mCard.setTranslationY(mCoverRect.top);
        final float sx = mCoverRect.width() / Math.max(1f, mTarget.width());
        final float sy = mCoverRect.height() / Math.max(1f, mTarget.height());
        mCard.setScaleX(sx);
        mCard.setScaleY(sy);
        mCard.setAlpha(1f);
    }

    /**
     * Captures a pixel-identical top-cropped snapshot of the landed task at mTarget so the
     * 21:9 -> 16:9 WM relayout crossfades invisibly without an opaque icon veil.
     */
    void captureCover(RecentsAnimationController controller, Runnable finish) {
        mCoverRect.set(mTarget);
        mCoverRadius = getLogicalCornerRadius() * .25f;
        if (mCover != null) {
            applyCoverPose();
            afterCoverDraw(finish);
            return;
        }
        mCoverContinuations.add(finish);
        if (mCoverRequested) return;
        mCoverRequested = true;
        mMain.postDelayed(mRemoveCover, 4500);
        final int taskId = mTaskId;
        if (controller != null) {
            UI_HELPER_EXECUTOR.execute(() -> {
                Bitmap snapshot = null;
                try {
                    final ThumbnailData data = controller.screenshotTask(taskId);
                    if (data != null) snapshot = data.getThumbnail();
                } catch (RuntimeException e) {
                    Log.w(TAG, "Unable to capture live task snapshot", e);
                }
                final Bitmap captured = snapshot;
                MAIN_EXECUTOR.execute(() -> {
                    if (!mCommitted || taskId != mTaskId) {
                        finishCoverPreparation();
                        return;
                    }
                    createLaunchCover(captured);
                });
            });
        } else {
            createLaunchCover(null);
        }
    }

    private void createLaunchCover(Bitmap snapshot) {
        if (!mCommitted || mLauncher == null || mLauncher.isDestroyed()) {
            finishCoverPreparation();
            return;
        }
        try {
            final Context context = mLauncher.createWindowContext(
                    WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG, null);
            mCoverManager = context.getSystemService(WindowManager.class);
            mCover = new FrameLayout(context);
            mCard = new FrameLayout(context);
            final float cornerRadius = mCoverRadius;
            mCard.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cornerRadius);
                }
            });
            mCard.setClipToOutline(true);
            final int targetW = Math.max(1, Math.round(mTarget.width()));
            final int targetH = Math.max(1, Math.round(mTarget.height()));
            if (snapshot != null && !snapshot.isRecycled()
                    && snapshot.getWidth() > 0 && snapshot.getHeight() > 0) {
                final ImageView image = new ImageView(context);
                image.setImageBitmap(snapshot);
                image.setScaleType(ImageView.ScaleType.MATRIX);
                // Match SwipeUpAnimationLogic's exact system-bar-stripped 16:9 uniform crop.
                final float snapW = snapshot.getWidth();
                final float snapH = snapshot.getHeight();
                final float scaleY = mDisplayHeight > 0 ? snapH / (float) mDisplayHeight : 1f;
                final float insetTop = Math.min(mSystemBarInsets.top * scaleY, snapH * 0.5f);
                final float insetBottom = Math.min(mSystemBarInsets.bottom * scaleY,
                        Math.max(0f, snapH - insetTop));
                final float availH = Math.max(1f, snapH - insetTop - insetBottom);
                final float scale = Math.max((float) targetW / snapW, (float) targetH / availH);
                final float dx = (targetW - snapW * scale) * 0.5f;
                final float dy = -insetTop * scale;
                final Matrix matrix = new Matrix();
                matrix.setScale(scale, scale);
                matrix.postTranslate(dx, dy);
                image.setImageMatrix(matrix);
                mCard.addView(image, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            } else {
                mCard.setBackground(background(mVeilColor));
            }
            mCover.addView(mCard, new FrameLayout.LayoutParams(targetW, targetH));
            applyCoverPose();
            final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            lp.setFitInsetsTypes(0);
            lp.setTrustedOverlay();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            lp.setTitle("Moment Compact handoff " + mTaskId);
            mCoverManager.addView(mCover, lp);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to prepare handoff cover", e);
            removeCover();
        }
        finishCoverPreparation();
    }

    private void finishCoverPreparation() {
        final var callbacks = new java.util.ArrayList<>(mCoverContinuations);
        mCoverContinuations.clear();
        for (Runnable callback : callbacks) afterCoverDraw(callback);
    }

    private void afterCoverDraw(Runnable finish) {
        if (mCover == null) {
            finish.run();
            return;
        }
        final FrameLayout cover = mCover;
        final AtomicBoolean resumed = new AtomicBoolean();
        final Runnable proceed = () -> {
            if (resumed.compareAndSet(false, true)) finish.run();
        };
        mMain.postDelayed(proceed, 160);
        cover.postOnAnimation(() -> cover.postOnAnimation(() -> {
            mMain.removeCallbacks(proceed);
            proceed.run();
        }));
    }

    void launch() {
        if (!mCommitted || mRejected) {
            removeCover();
            return;
        }
        final Rect bounds = new Rect();
        mTarget.round(bounds);
        UI_HELPER_EXECUTOR.execute(() -> {
            boolean accepted = false;
            try {
                accepted = WindowManagerGlobal.getWindowManagerService().enterMomentCompact(
                        mTaskId, mDisplayId, bounds, new IRemoteCallback.Stub() {
                            @Override
                            public void sendResult(Bundle result) {
                                MAIN_EXECUTOR.execute(() -> {
                                    if (mCard != null) {
                                        final Rect ready = result.getParcelable("bounds", Rect.class);
                                        if (ready != null) {
                                            mCoverRect.set(ready);
                                            applyCoverPose();
                                        }
                                        fadeCover();
                                    }
                                });
                            }
                        });
            } catch (RemoteException | RuntimeException e) {
                Log.w(TAG, "Compact handoff failed", e);
            }
            if (!accepted) MAIN_EXECUTOR.execute(this::cancel);
        });
    }

    void cancel() {
        mRejected = true;
        mCandidate = false;
        mCommitted = false;
        if (mDropTarget != null) {
            mDropTarget.close();
            mDropTarget = null;
        }
        removeCover();
    }

    private void fadeCover() {
        if (mCover == null || mCoverFading) return;
        mCoverFading = true;
        mMain.removeCallbacks(mRemoveCover);
        final FrameLayout cover = mCover;
        cover.postOnAnimation(() -> {
            if (mCover != cover) return;
            cover.animate().alpha(0f).setDuration(120).setStartDelay(0)
                    .setInterpolator(new PathInterpolator(.4f, 0f, .2f, 1f))
                    .withEndAction(() -> { if (mCover == cover) removeCover(); }).start();
        });
    }

    private void removeCover() {
        mMain.removeCallbacks(mRemoveCover);
        if (mCover != null) {
            mCover.animate().cancel();
            if (mCard != null) mCard.animate().cancel();
            try {
                mCoverManager.removeViewImmediate(mCover);
            } catch (RuntimeException e) {
                Log.d(TAG, "Handoff cover already detached", e);
            }
        }
        mCover = null;
        mCard = null;
        mCoverManager = null;
        mCoverRequested = false;
        mCoverFading = false;
    }
}
