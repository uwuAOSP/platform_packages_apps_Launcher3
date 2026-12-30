package com.android.launcher3;

import android.content.ComponentName;
import android.content.Context;

import com.android.launcher3.dagger.ApplicationContext;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import javax.inject.Inject;

/**
 * Utility class to filter out components from various lists
 */
public class AppFilter {

    private final Set<ComponentName> mFilteredComponents;
    private final LauncherPrefs mPrefs;

    @Inject
    public AppFilter(@ApplicationContext Context context) {
        this(context, LauncherPrefs.get(context));
    }

    public AppFilter(Context context, LauncherPrefs prefs) {
        mFilteredComponents = Arrays.stream(
                context.getResources().getStringArray(R.array.filtered_components))
                .map(ComponentName::unflattenFromString)
                .collect(Collectors.toSet());
        mPrefs = prefs;
    }

    public boolean shouldShowApp(ComponentName app) {
        return isComponentAllowed(app) && shouldShowPackage(app.getPackageName());
    }

    public boolean isComponentAllowed(ComponentName app) {
        return app != null && !mFilteredComponents.contains(app);
    }

    public boolean shouldShowPackage(String packageName) {
        return packageName != null
                && !mPrefs.get(LauncherPrefs.HIDDEN_APPS).contains(packageName);
    }
}
