package dev.moduled.manager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.moduled.manager.R
import dev.moduled.manager.TModulesApplication
import dev.moduled.manager.storage.SettingsStore
import dev.moduled.ui.ThemeApplier
import dev.moduled.ui.ThemeMode

/** Compose settings content. The host owns the app bar and screen navigation. */
@Composable
fun SettingsScreen(
    onOpenAccess: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onThemeChanged: () -> Unit,
    updateState: UpdateUiState,
    onCheckUpdates: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as TModulesApplication
    val settings = app.settings()
    var theme by remember {
        mutableStateOf(
            ThemeMode.fromStorage(settings.getString(SettingsStore.KEY_THEME, ThemeMode.SYSTEM.name)),
        )
    }
    var privacy by remember { mutableStateOf(settings.logPrivacy()) }
    var autoCopy by remember { mutableStateOf(settings.autoCopyCrashReport()) }
    var autoUpdates by remember { mutableStateOf(settings.autoCheckUpdates()) }
    var autoCatalog by remember { mutableStateOf(settings.autoRefreshCatalog()) }
    var restartAfterApply by remember { mutableStateOf(settings.restartAfterApply()) }
    var startScreen by remember { mutableStateOf(settings.startScreen()) }
    var saveError by remember { mutableStateOf(false) }

    fun saveToggle(key: String, enabled: Boolean, update: (Boolean) -> Unit) {
        val result = settings.setBoolean(key, enabled)
        saveError = !result.isOk
        if (result.isOk) update(enabled)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
    ) {
        ScreenColumn {
            if (saveError) MessageCard(stringResource(R.string.settings_save_failed), true)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge) },
                    supportingContent = { Text(updateState.installedVersion) },
                    leadingContent = { TonalIcon(Icons.Outlined.Extension, prominent = true) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                )
                Column(Modifier.padding(horizontal = ModuledSpacing.card)) {
                    TextButton(onClick = onCheckUpdates, enabled = !updateState.busy) {
                        Text(stringResource(if (updateState.checking) R.string.update_checking else R.string.update_check))
                    }
                    if (updateState.checked && updateState.release == null) {
                        Text(stringResource(R.string.update_current), style = MaterialTheme.typography.bodySmall)
                    }
                    updateState.error?.let { MessageCard(it, true) }
                }
            }

            InfoCard(
                title = stringResource(R.string.settings_theme),
                eyebrow = stringResource(R.string.settings_appearance),
            ) {
                val themes = listOf(
                    ThemeMode.SYSTEM to R.string.settings_theme_system,
                    ThemeMode.LIGHT to R.string.settings_theme_light,
                    ThemeMode.DARK to R.string.settings_theme_dark,
                    ThemeMode.DYNAMIC to R.string.settings_theme_dynamic,
                )
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    themes.forEach { (mode, label) ->
                        SettingChoice(
                            label = stringResource(label),
                            selected = theme == mode,
                            icon = when (mode) {
                                ThemeMode.SYSTEM -> Icons.Outlined.BrightnessAuto
                                ThemeMode.LIGHT -> Icons.Outlined.LightMode
                                ThemeMode.DARK -> Icons.Outlined.DarkMode
                                ThemeMode.DYNAMIC -> Icons.Outlined.Palette
                            },
                            onClick = {
                                if (theme != mode) {
                                    theme = mode
                                    settings.setString(SettingsStore.KEY_THEME, mode.name)
                                    ThemeApplier.apply(app, mode)
                                    onThemeChanged()
                                }
                            },
                        )
                    }
                }
                SupportingText(stringResource(R.string.settings_theme_note))
            }

            InfoCard(title = stringResource(R.string.settings_network)) {
                SettingToggle(
                    title = stringResource(R.string.settings_auto_updates),
                    supporting = stringResource(R.string.update_auto_check_note),
                    checked = autoUpdates,
                    onChange = { saveToggle(SettingsStore.KEY_AUTO_CHECK_UPDATES, it) { autoUpdates = it } },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingToggle(
                    title = stringResource(R.string.settings_auto_catalog),
                    supporting = stringResource(R.string.settings_auto_catalog_note),
                    checked = autoCatalog,
                    onChange = { saveToggle(SettingsStore.KEY_AUTO_REFRESH_CATALOG, it) { autoCatalog = it } },
                )
            }

            InfoCard(title = stringResource(R.string.settings_apply)) {
                SettingToggle(
                    title = stringResource(R.string.settings_restart_after_apply),
                    supporting = stringResource(R.string.settings_restart_after_apply_note),
                    checked = restartAfterApply,
                    onChange = { saveToggle(SettingsStore.KEY_RESTART_AFTER_APPLY, it) { restartAfterApply = it } },
                )
            }

            InfoCard(title = stringResource(R.string.settings_start_screen)) {
                Column(Modifier.selectableGroup()) {
                    listOf(
                        SettingsStore.StartScreen.HOME to R.string.screen_main,
                        SettingsStore.StartScreen.MODULES to R.string.screen_modules,
                        SettingsStore.StartScreen.PATCHER to R.string.screen_patcher,
                    ).forEach { (screen, label) ->
                        SettingChoice(
                            label = stringResource(label),
                            selected = startScreen == screen,
                            onClick = {
                                val result = settings.setString(SettingsStore.KEY_START_SCREEN, screen.name)
                                saveError = !result.isOk
                                if (result.isOk) startScreen = screen
                            },
                        )
                    }
                }
                SupportingText(stringResource(R.string.settings_start_screen_note))
            }

            InfoCard(
                title = stringResource(R.string.settings_log_privacy),
                eyebrow = stringResource(R.string.settings_privacy_eyebrow),
            ) {
                SupportingText(stringResource(R.string.settings_privacy_note))
                Column(Modifier.selectableGroup()) {
                    listOf(
                        SettingsStore.LogPrivacy.MINIMAL to R.string.settings_privacy_minimal,
                        SettingsStore.LogPrivacy.NORMAL to R.string.settings_privacy_normal,
                        SettingsStore.LogPrivacy.VERBOSE to R.string.settings_privacy_verbose,
                    ).forEach { (level, label) ->
                        SettingChoice(
                            label = stringResource(label),
                            selected = privacy == level,
                            onClick = {
                                if (privacy != level) {
                                    privacy = level
                                    settings.setLogPrivacy(level)
                                }
                            },
                        )
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .toggleable(
                            value = autoCopy,
                            role = Role.Switch,
                            onValueChange = { enabled ->
                                autoCopy = enabled
                                settings.setBoolean(SettingsStore.KEY_AUTO_COPY_CRASH, enabled)
                            },
                        )
                        .padding(ModuledSpacing.card),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.settings_auto_copy_crash), style = MaterialTheme.typography.titleMedium)
                        SupportingText(stringResource(R.string.settings_auto_copy_note))
                    }
                    Switch(
                        checked = autoCopy,
                        onCheckedChange = null,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeading(stringResource(R.string.main_explore))
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    SettingsDestination(
                        title = stringResource(R.string.screen_access),
                        supporting = stringResource(R.string.main_access_supporting),
                        icon = Icons.Outlined.Security,
                        onClick = onOpenAccess,
                    )
                    HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    SettingsDestination(
                        title = stringResource(R.string.screen_diagnostics),
                        supporting = stringResource(R.string.main_diagnostics_supporting),
                        icon = Icons.Outlined.BugReport,
                        onClick = onOpenDiagnostics,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggle(title: String, supporting: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            SupportingText(supporting)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingChoice(label: String, selected: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
        }
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.width(12.dp))
        RadioButton(selected = selected, onClick = null)
    }
}

@Composable
private fun SettingsDestination(title: String, supporting: String, icon: ImageVector, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(supporting) },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.ArrowForward, null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.clickable(onClick = onClick),
    )
}
