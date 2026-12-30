package com.android.launcher3.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.R
import com.android.settingslib.spa.framework.compose.localNavController
import com.android.settingslib.spa.framework.theme.SettingsTheme
import com.android.settingslib.spa.widget.scaffold.SettingsScaffold

class HiddenAppsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(false)
        }
        setContent {
            SettingsTheme {
                CompositionLocalProvider(rememberNavController().localNavController()) {
                    HiddenAppsDrawer(onLaunch = ::launchApp, onManage = ::manageApps)
                }
            }
        }
    }

    private fun manageApps() {
        startActivity(Intent(this, SettingsActivity::class.java).apply {
            putExtra(SettingsActivity.EXTRA_START_ROUTE, HIDDEN_APPS_ROUTE)
        })
        finish()
    }

    private fun launchApp(entry: HiddenAppEntry) {
        if (isFinishing) return
        if (entry.packageName !in LauncherPrefs.HIDDEN_APPS.get(this)) {
            finish()
            return
        }
        try {
            val launcherApps = getSystemService(LauncherApps::class.java)
                ?: throw ActivityNotFoundException()
            launcherApps.startMainActivity(
                entry.activity.componentName,
                entry.activity.user,
                null,
                null,
            )
            finish()
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.activity_not_found, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, R.string.activity_not_found, Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun HiddenAppsDrawer(
    onLaunch: (HiddenAppEntry) -> Unit,
    onManage: () -> Unit,
) {
    val apps = rememberLaunchableApps(hiddenOnly = true)
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = apps.orEmpty().matching(query)
    val gridState = rememberLazyGridState()
    LaunchedEffect(query) { gridState.scrollToItem(0) }

    SettingsScaffold(title = stringResource(R.string.hidden_apps_title)) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!apps.isNullOrEmpty()) {
                SettingsSearchBar(query, { query = it }, R.string.all_apps_search_bar_hint) {
                    if (query.isNotBlank()) filtered.singleOrNull()?.let(onLaunch)
                }
            }
            if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                ) {
                    if (apps == null) {
                        CircularProgressIndicator()
                    } else {
                        Icon(
                            if (apps.isEmpty()) Icons.Outlined.VisibilityOff
                            else Icons.Outlined.Search,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(
                                if (apps.isEmpty()) R.string.hidden_apps_drawer_empty
                                else R.string.hidden_apps_no_results
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                        if (apps.isEmpty()) {
                            FilledTonalButton(onClick = onManage) {
                                Text(stringResource(R.string.hidden_apps_choose))
                            }
                        }
                    }
                }
            } else {
                val context = LocalContext.current
                val idp = InvariantDeviceProfile.INSTANCE.get(context)
                val profile = idp.getDeviceProfile(context).allAppsProfile
                val density = LocalDensity.current
                val iconSize = with(density) { profile.iconSizePx.toDp() }
                val iconPadding = with(density) { profile.iconDrawablePaddingPx.toDp() }
                val labelSize = with(density) { profile.iconTextSizePx.toSp() }
                val cellHeight = with(density) { profile.cellHeightPx.toDp() }
                val sidePadding = with(density) {
                    (profile.leftRightMargin + profile.padding.left).coerceAtLeast(0).toDp()
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(profile.numShownAllAppsColumns.coerceAtLeast(1)),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = sidePadding, vertical = 12.dp),
                ) {
                    items(filtered, key = { it.packageName }) { app ->
                        Column(
                            modifier = Modifier
                                .heightIn(min = cellHeight)
                                .clip(MaterialTheme.shapes.large)
                                .clickable(role = Role.Button) { onLaunch(app) }
                                .padding(horizontal = 2.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AppIcon(app, iconSize)
                            Text(
                                text = app.label,
                                modifier = Modifier.fillMaxWidth().padding(top = iconPadding),
                                style = MaterialTheme.typography.bodyMedium,
                                fontSize = labelSize,
                                maxLines = if (idp.enableTwoLinesInAllApps) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}
