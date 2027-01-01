/*
 * SPDX-FileCopyrightText: The uwuAOSP Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.views;

import static com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR;

import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.os.UserManager;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.android.launcher3.R;
import com.android.launcher3.util.ScreenOnTracker;

/** Optional first-page status item. IPC does not run on the UI thread or bind a system service. */
final class FirstPageAssistantView extends FrameLayout implements ScreenOnTracker.ScreenOnListener {
    private static final String HOST = "org.uwuaosp.intelligence";
    private static final String ASSISTANT = "org.uwuaosp.assistant";
    private static final Uri CARD = Uri.parse("content://" + HOST + ".assistant/current");

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Runnable mPagesChanged;
    private final Runnable mExpiry = () -> {
        bind(null);
        refresh();
    };
    private final ContentObserver mObserver = new ContentObserver(mMain) {
        @Override
        public void onChange(boolean selfChange) {
            refresh();
        }
    };
    private final BroadcastReceiver mEvents = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (hasCard() || mRefreshPending) refresh();
        }
    };
    private boolean mActive;
    private boolean mScreenOff;
    private boolean mRefreshPending;
    private int mGeneration;
    @Nullable private Card mCurrent;

    FirstPageAssistantView(Context context, Runnable pagesChanged) {
        super(context);
        mPagesChanged = pagesChanged;
        LayoutInflater.from(context).inflate(R.layout.first_page_status_assistant, this, true);
        setFocusable(true);
        setOnClickListener(v -> openCard());
    }

    boolean hasCard() {
        return mCurrent != null;
    }

    void start() {
        if (mActive || !SystemProperties.getBoolean("ro.uwu.test_features", false)) return;
        mActive = true;
        ScreenOnTracker tracker = ScreenOnTracker.INSTANCE.get(getContext());
        tracker.addListener(this);
        mScreenOff = !tracker.isScreenOn();
        IntentFilter filter = new IntentFilter(Intent.ACTION_USER_UNLOCKED);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        getContext().registerReceiver(mEvents, filter, Context.RECEIVER_NOT_EXPORTED);
        try {
            getContext().getContentResolver().registerContentObserver(CARD, false, mObserver);
        } catch (SecurityException | IllegalArgumentException ignored) {
            // Products without the intelligence host keep the standard pages.
        }
        refresh();
    }

    void stop() {
        if (!mActive) return;
        mActive = false;
        ++mGeneration;
        ScreenOnTracker.INSTANCE.get(getContext()).removeListener(this);
        getContext().unregisterReceiver(mEvents);
        getContext().getContentResolver().unregisterContentObserver(mObserver);
        bind(null);
    }

    @Override
    public void onScreenOnChanged(boolean isOn) {
        if (!mActive) return;
        mScreenOff = !isOn;
        if (isOn) {
            if (mRefreshPending) refresh();
        } else {
            mRefreshPending |= hasCard();
            ++mGeneration;
            bind(null);
        }
    }

    @Override
    public void onUserPresent() {
        // A wake can precede keyguard dismissal. Launcher also receives USER_PRESENT from
        // SystemUI through its shared tracker, including on products with a separate UID.
        if (mActive && mRefreshPending) onScreenOnChanged(true);
    }

    private void refresh() {
        if (!mActive) return;
        // Keep observing while the screen is off. A new card invalidates the empty state,
        // so an ordinary unlock without changes need not start either app process.
        mRefreshPending = true;
        if (mScreenOff) return;
        int ticket = ++mGeneration;
        Context app = getContext().getApplicationContext();
        UI_HELPER_EXECUTOR.execute(() -> {
            boolean locked = !app.getSystemService(UserManager.class).isUserUnlocked()
                    || app.getSystemService(KeyguardManager.class).isDeviceLocked();
            Card card = locked ? null : readCard(app);
            mMain.post(() -> {
                if (!mActive || ticket != mGeneration) return;
                mRefreshPending = locked;
                bind(card);
            });
        });
    }

    @Nullable
    private static Card readCard(Context app) {
        try {
            PackageManager pm = app.getPackageManager();
            ProviderInfo provider = pm.resolveContentProvider(CARD.getAuthority(), 0);
            if (provider == null || !HOST.equals(provider.packageName)
                    || pm.checkSignatures("android", HOST) != PackageManager.SIGNATURE_MATCH
                    || pm.checkSignatures(HOST, ASSISTANT) != PackageManager.SIGNATURE_MATCH) {
                return null;
            }
            try (Cursor c = app.getContentResolver().query(CARD, null, null, null, null)) {
                if (c == null || !c.moveToFirst()) return null;
                String title = c.getString(c.getColumnIndexOrThrow("title"));
                String subtitle = c.getString(c.getColumnIndexOrThrow("subtitle"));
                boolean task = c.getInt(c.getColumnIndexOrThrow("task")) == 1;
                long expires = c.getLong(c.getColumnIndexOrThrow("expires"));
                if (TextUtils.isEmpty(title) || expires <= System.currentTimeMillis()) return null;
                return new Card(title, subtitle, task, expires, pm.getApplicationIcon(ASSISTANT));
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            return null;
        }
    }

    private void bind(@Nullable Card card) {
        mMain.removeCallbacks(mExpiry);
        long now = System.currentTimeMillis();
        boolean hadCard = hasCard();
        if (card != null && card.expires <= now) card = null;
        mCurrent = card;
        if (card != null) {
            ((TextView) findViewById(R.id.first_page_assistant_title)).setText(card.title);
            ((TextView) findViewById(R.id.first_page_assistant_subtitle)).setText(card.subtitle);
            ((ImageView) findViewById(R.id.first_page_assistant_icon)).setImageDrawable(card.icon);
            mMain.postDelayed(mExpiry, card.expires - now);
        }
        if (hadCard != hasCard()) mPagesChanged.run();
    }

    private void openCard() {
        Card card = mCurrent;
        if (!mActive || card == null || card.expires <= System.currentTimeMillis()
                || getContext().getSystemService(KeyguardManager.class).isDeviceLocked()) {
            bind(null);
            return;
        }
        Intent open = new Intent(ASSISTANT + (card.task ? ".SHOW_TASK" : ".SHOW_REMINDERS"))
                .setClassName(ASSISTANT, ASSISTANT + ".AssistantActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            getContext().startActivity(open);
        } catch (ActivityNotFoundException | SecurityException ignored) {
            bind(null);
        }
    }

    private record Card(String title, String subtitle, boolean task, long expires, Drawable icon) {}
}
