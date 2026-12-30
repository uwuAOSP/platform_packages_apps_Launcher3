package com.android.launcher3.settings

import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Process
import android.widget.ImageView
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.android.launcher3.AppFilter
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.icons.BitmapInfo
import com.android.launcher3.icons.cache.CacheLookupFlag
import com.android.launcher3.icons.iconpack.IconOverrideRepository
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.Executors
import com.android.launcher3.util.LabelComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.uwuaosp.pinyin.PinyinSearch

internal class HiddenAppEntry(val activity: LauncherActivityInfo, val label: String) {
    val packageName: String get() = activity.componentName.packageName
}

@Composable
internal fun rememberLaunchableApps(hiddenOnly: Boolean): List<HiddenAppEntry>? {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val apps by produceState<List<HiddenAppEntry>?>(null, lifecycle, hiddenOnly) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val packages = if (hiddenOnly) LauncherPrefs.HIDDEN_APPS.get(context) else null
            value = withContext(Dispatchers.IO) {
                if (packages?.isEmpty() == true) return@withContext emptyList()
                val filter = AppFilter(context)
                val user = Process.myUserHandle()
                context.getSystemService(LauncherApps::class.java)
                    ?.getActivityList(null, user).orEmpty().asSequence()
                    .filter { activity ->
                        val component = activity.componentName
                        component.packageName != context.packageName &&
                            (packages == null || component.packageName in packages) &&
                            filter.isComponentAllowed(component)
                    }
                    .distinctBy { it.componentName.packageName }
                    .map { activity ->
                        val key = ComponentKey(activity.componentName, user)
                        val label = IconOverrideRepository.getLabel(context, key)
                            ?: activity.label?.toString()?.takeIf { it.isNotBlank() }
                            ?: activity.componentName.packageName
                        HiddenAppEntry(activity, label)
                    }
                    .sortedWith(compareBy(LabelComparator()) { it.label })
                    .toList()
            }
        }
    }
    return apps
}

@Composable
internal fun List<HiddenAppEntry>.matching(query: String): List<HiddenAppEntry> {
    val context = LocalContext.current
    val search = query.trim().lowercase()
    return remember(this, search) {
        if (search.isEmpty()) return@remember this
        val t9 = LauncherPrefs.APP_SEARCH_INPUT_MODE.get(context) == "t9"
        val pinyin = PinyinSearch.prepare(search, t9)
        filter { app ->
            app.label.contains(search, ignoreCase = true) ||
                app.packageName.contains(search, ignoreCase = true) ||
                pinyin.matches(app.label)
        }
    }
}

@Composable
internal fun AppIcon(entry: HiddenAppEntry, size: Dp) {
    val context = LocalContext.current
    val icon by produceState<Drawable?>(null, entry) {
        val themed = LauncherPrefs.THEMED_ICONS_IN_DRAWER.get(context)
        val cache = LauncherAppState.getInstance(context).iconCache
        val app = withContext(Executors.MODEL_EXECUTOR.asCoroutineDispatcher()) {
            val info = AppInfo(context, entry.activity, entry.activity.user)
            cache.getTitleAndIcon(
                info, entry.activity, CacheLookupFlag.DEFAULT_LOOKUP_FLAG.withThemeIcon(themed)
            )
            info
        }
        value = app.newIcon(context, if (themed) BitmapInfo.FLAG_THEMED else 0)
    }
    AndroidView(
        modifier = Modifier.size(size),
        factory = { ImageView(it) },
        update = { it.setImageDrawable(icon) },
    )
}
