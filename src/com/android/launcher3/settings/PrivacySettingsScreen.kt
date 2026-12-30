package com.android.launcher3.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherPrefs
import com.android.launcher3.R
import com.android.settingslib.spa.widget.preference.Preference
import com.android.settingslib.spa.widget.preference.PreferenceModel
import com.android.settingslib.spa.widget.preference.SwitchPreference
import com.android.settingslib.spa.widget.preference.SwitchPreferenceModel
import com.android.settingslib.spa.widget.scaffold.SettingsScaffold
import com.android.settingslib.spa.widget.ui.Category

private const val MAX_DIALER_CODE_LENGTH = 16

@Composable
internal fun HiddenAppsSettingsScreen(editCode: Boolean) {
    val context = LocalContext.current
    val prefs = remember(context) { LauncherPrefs.get(context) }
    var hidden by remember { mutableStateOf(prefs.get(LauncherPrefs.HIDDEN_APPS)) }
    var showCode by rememberSaveable { mutableStateOf(editCode) }
    var confirmUnhide by rememberSaveable { mutableStateOf(false) }
    var hiddenOnly by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val apps = rememberLaunchableApps(hiddenOnly = false)
    val hiddenApps = remember(apps, hidden) { apps.orEmpty().filter { it.packageName in hidden } }
    val filtered = (if (hiddenOnly) hiddenApps else apps.orEmpty()).matching(query)
    val listState = rememberLazyListState()

    fun updateHidden(updated: Set<String>) {
        if (hidden == updated) return
        hidden = updated
        prefs.put(LauncherPrefs.HIDDEN_APPS, updated)
        LauncherAppState.getInstance(context).model.reloadIfActive("hidden-apps-changed")
    }

    LaunchedEffect(query, hiddenOnly) {
        if (listState.firstVisibleItemIndex > 0) listState.scrollToItem(1)
    }

    SettingsScaffold(
        title = stringResource(R.string.hidden_apps_title),
        actions = {
            if (hiddenOnly && hidden.isNotEmpty()) {
                TextButton(onClick = { confirmUnhide = true }) {
                    Text(stringResource(R.string.hidden_apps_unhide))
                }
            }
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            item(key = "access") {
                Category {
                    Preference(
                        model = object : PreferenceModel {
                            override val title = context.getString(R.string.dialer_code_title)
                            override val summary = {
                                context.getString(R.string.dialer_code_summary)
                            }
                            override val icon: @Composable () -> Unit = {
                                Icon(
                                    Icons.Outlined.Dialpad,
                                    null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            override val onClick = { showCode = true }
                        }
                    )
                }
            }
            stickyHeader(key = "filters") {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column {
                        SettingsSearchBar(query, { query = it }, R.string.all_apps_search_bar_hint)
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier.fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                        ) {
                            SegmentedButton(
                                selected = !hiddenOnly,
                                onClick = { hiddenOnly = false },
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                            ) { Text(stringResource(R.string.all_apps_label)) }
                            SegmentedButton(
                                selected = hiddenOnly,
                                onClick = { hiddenOnly = true },
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                            ) { Text(stringResource(R.string.hidden_apps_count, hiddenApps.size)) }
                        }
                    }
                }
            }
            if (apps == null || filtered.isEmpty()) {
                item {
                    Text(
                        text = stringResource(when {
                            apps == null -> R.string.all_apps_loading_message
                            query.isNotBlank() -> R.string.hidden_apps_no_results
                            hiddenOnly -> R.string.hidden_apps_drawer_empty
                            else -> R.string.hidden_apps_empty
                        }),
                        modifier = Modifier.padding(24.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                itemsIndexed(filtered, key = { _, app -> app.packageName }) { index, app ->
                    val top = if (index == 0) 24.dp else 4.dp
                    val bottom = if (index == filtered.lastIndex) 24.dp else 4.dp
                    Surface(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 1.dp),
                        shape = RoundedCornerShape(top, top, bottom, bottom),
                        color = MaterialTheme.colorScheme.surfaceBright,
                    ) {
                        SwitchPreference(
                            model = object : SwitchPreferenceModel {
                                override val title = app.label
                                override val icon: @Composable () -> Unit = { AppIcon(app, 40.dp) }
                                override val checked = { app.packageName in hidden }
                                override val onCheckedChange = { hide: Boolean ->
                                    val pkg = app.packageName
                                    updateHidden(if (hide) hidden + pkg else hidden - pkg)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showCode) {
        DialerCodeDialog(
            savedCode = prefs.get(LauncherPrefs.DIALER_SECRET_CODE),
            onDismiss = { showCode = false },
            onSave = { code ->
                prefs.put(LauncherPrefs.DIALER_SECRET_CODE, code)
                showCode = false
                Toast.makeText(context, R.string.dialer_code_saved, Toast.LENGTH_SHORT).show()
            },
        )
    }
    if (confirmUnhide) {
        AlertDialog(
            onDismissRequest = { confirmUnhide = false },
            title = { Text(stringResource(R.string.hidden_apps_unhide_all)) },
            text = { Text(stringResource(R.string.hidden_apps_unhide_confirmation)) },
            confirmButton = {
                TextButton(onClick = {
                    updateHidden(emptySet())
                    hiddenOnly = false
                    confirmUnhide = false
                }) { Text(stringResource(R.string.hidden_apps_unhide)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnhide = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun DialerCodeDialog(savedCode: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var code by rememberSaveable { mutableStateOf(savedCode) }
    var reveal by remember { mutableStateOf(false) }
    val canSave = code.isNotEmpty() && code != savedCode
    val defaultCode = SettingsActivity.DEFAULT_DIALER_SECRET_CODE

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Dialpad, null) },
        title = { Text(stringResource(R.string.dialer_code_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.dialer_code_instructions))
                OutlinedTextField(
                    value = code,
                    onValueChange = { input ->
                        if (
                            input.length <= MAX_DIALER_CODE_LENGTH &&
                                input.all { it in '0'..'9' }
                        ) {
                            code = input
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    singleLine = true,
                    label = { Text(stringResource(R.string.dialer_code_hint)) },
                    prefix = { Text("*#*#") },
                    suffix = { Text("#*#*") },
                    isError = code.isEmpty(),
                    supportingText = if (code.isEmpty()) {
                        { Text(stringResource(R.string.dialer_code_invalid)) }
                    } else null,
                    visualTransformation =
                        if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { if (canSave) onSave(code) }),
                    trailingIcon = {
                        IconButton(onClick = { reveal = !reveal }) {
                            Icon(
                                if (reveal) Icons.Outlined.VisibilityOff
                                else Icons.Outlined.Visibility,
                                stringResource(
                                    if (reveal) R.string.dialer_code_hide
                                    else R.string.dialer_code_show
                                ),
                            )
                        }
                    },
                )
                TextButton(
                    onClick = { code = defaultCode },
                    enabled = code != defaultCode,
                ) { Text(stringResource(R.string.dialer_code_reset, defaultCode)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(code) }, enabled = canSave) {
                Text(stringResource(R.string.dialer_code_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
