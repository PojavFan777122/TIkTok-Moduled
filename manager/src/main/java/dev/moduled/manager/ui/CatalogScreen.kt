package dev.moduled.manager.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.moduled.manager.TModulesApplication
import dev.moduled.manager.R
import dev.moduled.manager.repo.OfficialRepository

private data class CatalogInstallSelection(
    val item: CatalogItemUi,
    val choice: CatalogSourceChoice
)

/** Catalog content hosted inside the Modules tab; no nested navigation chrome. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(
    onBack: () -> Unit,
    onOpenModule: (String) -> Unit
) {
    val context = LocalContext.current
    val application = context.applicationContext as TModulesApplication
    val model: CatalogViewModel = viewModel()
    val state by model.state.collectAsState()
    var showSources by remember { mutableStateOf(false) }
    var showAddSource by remember { mutableStateOf(false) }
    var sourceToRemove by remember { mutableStateOf<CatalogSourceUi?>(null) }
    var sourceChoice by remember { mutableStateOf<CatalogItemUi?>(null) }
    var selection by remember { mutableStateOf<CatalogInstallSelection?>(null) }
    var newSource by remember { mutableStateOf("") }
    val bottomPadding = LocalScreenBottomPadding.current
    val chooseInstall: (CatalogItemUi, CatalogSourceChoice) -> Unit = { item, choice ->
        if (OfficialRepository.isOfficial(choice.source.url)) model.requestInstall(item, choice)
        else selection = CatalogInstallSelection(item, choice)
    }

    LaunchedEffect(application) { model.attach(application) }

    Column(
        Modifier.fillMaxSize().padding(horizontal = ModuledSpacing.screen)
            .padding(top = ModuledSpacing.section)
    ) {
        TextField(
            value = state.query,
            onValueChange = model::setQuery,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = if (state.query.isNotEmpty()) {
                { IconButton(onClick = { model.setQuery("") }) { Icon(Icons.Default.Close, stringResource(R.string.catalog_search_clear)) } }
            } else null,
            placeholder = { Text(stringResource(R.string.catalog_search_hint)) },
            shape = androidx.compose.foundation.shape.CircleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        Spacer(Modifier.height(8.dp))
        ActionFlow {
            Button(onClick = { model.refreshSources() }, enabled = !state.busy) {
                Icon(Icons.Default.Refresh, null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (state.busy) R.string.catalog_refreshing else R.string.catalog_refresh))
            }
            OutlinedButton(onClick = { showSources = true }) {
                Icon(Icons.Default.Link, null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.catalog_sources))
            }
        }
        if (state.busy && !state.refreshing) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(end = 8.dp).width(18.dp).height(18.dp), strokeWidth = 2.dp)
                Text(state.busyLabel, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = model::cancel) { Text(stringResource(R.string.action_cancel)) }
            }
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        state.notice?.let { MessageCard(it, false) }
        state.error?.let { MessageCard(it, true) }
        Text(
            stringResource(if (state.query.isBlank()) R.string.catalog_total else R.string.catalog_found_count, state.items.size),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp)
        )
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { if (!state.busy) model.refreshSources() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(ModuledSpacing.section),
                contentPadding = PaddingValues(top = ModuledSpacing.section, bottom = ModuledSpacing.section + bottomPadding)
            ) {
                if (state.items.isEmpty()) item {
                    CatalogEmpty(state.query.isNotBlank(), onRefresh = model::refreshSources, onClear = { model.setQuery("") })
                }
                items(state.items, key = { it.id }) { item ->
                    CatalogItemCard(
                        item = item,
                        onInstall = {
                            if (item.sources.size == 1) chooseInstall(item, item.sources.first())
                            else sourceChoice = item
                        },
                        onDescriptor = { choice -> openUrl(context, choice.manifestUrl) },
                        onOpenModule = { onOpenModule(item.id) }
                    )
                }
                if (state.notes.isNotEmpty()) item { CatalogNotes(state.notes) }
            }
        }
    }

    sourceChoice?.let { item ->
        AlertDialog(
            onDismissRequest = { sourceChoice = null },
            title = { Text(stringResource(R.string.catalog_choose_source)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    item.sources.forEach { choice ->
                        TextButton(
                            onClick = {
                                sourceChoice = null
                                chooseInstall(item, choice)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(choice.source.name.ifBlank { choice.source.url }, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { sourceChoice = null }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
    selection?.let { selected ->
        AlertDialog(
            onDismissRequest = { selection = null },
            title = { Text(stringResource(R.string.catalog_install_title, selected.item.name)) },
            text = {
                Text(stringResource(R.string.catalog_install_verification))
            },
            dismissButton = { TextButton(onClick = { selection = null }) { Text(stringResource(R.string.action_cancel)) } },
            confirmButton = {
                Button(onClick = { selection = null; model.requestInstall(selected.item, selected.choice) }) { Text(stringResource(R.string.catalog_install)) }
            }
        )
    }
    state.installPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = model::dismissPendingInstall,
            title = { Text(stringResource(R.string.catalog_replace_title, prompt.moduleId)) },
            text = {
                Text(stringResource(R.string.catalog_replace_note, prompt.message) +
                    if (prompt.keyChanged) "\n\n" + stringResource(R.string.catalog_key_changed_note) else "")
            },
            dismissButton = { TextButton(onClick = model::dismissPendingInstall) { Text(stringResource(R.string.action_cancel)) } },
            confirmButton = { Button(onClick = model::confirmPendingInstall) { Text(stringResource(R.string.catalog_reinstall)) } }
        )
    }
    if (showSources) {
        AlertDialog(
            onDismissRequest = { showSources = false },
            title = { Text(stringResource(R.string.catalog_sources)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(ModuledSpacing.item),
                ) {
                    if (state.sources.isEmpty()) Text(stringResource(R.string.catalog_no_sources))
                    state.sources.forEach { source ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(source.name.ifBlank { source.url }, style = MaterialTheme.typography.titleSmall)
                                Text(source.url, style = MaterialTheme.typography.bodySmall)
                                if (source.lastError.isNotBlank()) Text(source.lastError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = source.enabled, onCheckedChange = { model.setSourceEnabled(source, it) })
                            IconButton(onClick = { sourceToRemove = source }) { Icon(Icons.Default.Delete, stringResource(R.string.catalog_remove_source)) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAddSource = true }) { Text(stringResource(R.string.action_add)) } },
            dismissButton = { TextButton(onClick = { showSources = false }) { Text(stringResource(R.string.action_close)) } }
        )
    }
    if (showAddSource) {
        AlertDialog(
            onDismissRequest = { showAddSource = false },
            title = { Text(stringResource(R.string.catalog_add_source)) },
            text = { TextField(value = newSource, onValueChange = { newSource = it }, singleLine = true, placeholder = { Text("https://example.org/catalog.json") }) },
            confirmButton = {
                Button(onClick = { showAddSource = false; showSources = true; model.addSource(newSource); newSource = "" }) { Text(stringResource(R.string.action_add)) }
            },
            dismissButton = { TextButton(onClick = { showAddSource = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
    sourceToRemove?.let { source ->
        AlertDialog(
            onDismissRequest = { sourceToRemove = null },
            title = { Text(stringResource(R.string.catalog_remove_source_title)) },
            text = { Text(stringResource(R.string.catalog_remove_source_note, source.url)) },
            confirmButton = { Button(onClick = { sourceToRemove = null; model.removeSource(source) }) { Text(stringResource(R.string.action_delete)) } },
            dismissButton = { TextButton(onClick = { sourceToRemove = null }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
}

@Composable
private fun CatalogItemCard(
    item: CatalogItemUi,
    onInstall: () -> Unit,
    onDescriptor: (CatalogSourceChoice) -> Unit,
    onOpenModule: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(ModuledSpacing.card), verticalArrangement = Arrangement.spacedBy(ModuledSpacing.item)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TonalIcon(if (item.installed) Icons.Default.CheckCircle else Icons.Default.Download, prominent = item.installed)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (item.sources.size > 1) stringResource(R.string.catalog_meta_multiple, item.id, item.sources.size) else item.id,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            StatusBadge(
                text = stringResource(if (item.installed) R.string.catalog_installed else R.string.catalog_not_installed),
                tone = if (item.installed) StatusTone.POSITIVE else StatusTone.NEUTRAL,
            )
            if (item.description.isNotBlank()) Text(
                item.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            ActionFlow {
                Button(onClick = onInstall) { Text(stringResource(if (item.installed) R.string.catalog_reinstall else R.string.catalog_install)) }
                TextButton(onClick = { onDescriptor(item.sources.first()) }) { Text("Descriptor") }
                if (item.installed) TextButton(onClick = onOpenModule) { Text(stringResource(R.string.catalog_open_module)) }
            }
        }
    }
}

@Composable
private fun CatalogEmpty(searching: Boolean, onRefresh: () -> Unit, onClear: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(ModuledSpacing.card), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Explore, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(if (searching) R.string.catalog_empty_search_title else R.string.catalog_empty_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(if (searching) R.string.catalog_empty_search_body else R.string.catalog_empty_body))
            Spacer(Modifier.height(8.dp))
            Button(onClick = if (searching) onClear else onRefresh) { Text(stringResource(if (searching) R.string.catalog_clear_search else R.string.catalog_refresh)) }
        }
    }
}

@Composable
private fun CatalogNotes(notes: List<String>) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(ModuledSpacing.card)) {
            Text(stringResource(R.string.catalog_sources_state), style = MaterialTheme.typography.titleSmall)
            notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 5.dp)) }
        }
    }
}

private fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        android.widget.Toast.makeText(context, R.string.catalog_no_browser, android.widget.Toast.LENGTH_SHORT).show()
    }
}
