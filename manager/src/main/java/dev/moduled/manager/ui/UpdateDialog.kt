package dev.moduled.manager.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.moduled.manager.R

@Composable
fun UpdateDialog(model: UpdateViewModel) {
    val state by model.state.collectAsState()
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        model.dismissPermission()
        if (context.packageManager.canRequestPackageInstalls()) model.install()
    }
    LaunchedEffect(model) {
        model.installs.collect { intent ->
            try { context.startActivity(intent) }
            catch (_: ActivityNotFoundException) { model.installFailed(context.getString(R.string.update_no_installer)) }
            catch (_: SecurityException) { model.installFailed(context.getString(R.string.update_no_installer)) }
        }
    }
    if (state.permissionRequired) {
        AlertDialog(
            onDismissRequest = model::dismissPermission,
            title = { Text(stringResource(R.string.update_install_permission)) },
            text = { Text(stringResource(R.string.update_install_permission_note)) },
            confirmButton = {
                Button(onClick = {
                    try {
                        permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${context.packageName}")))
                    } catch (_: ActivityNotFoundException) {
                        model.dismissPermission()
                        model.installFailed(context.getString(R.string.update_no_installer))
                    }
                }) { Text(stringResource(R.string.update_open_settings)) }
            },
            dismissButton = { TextButton(onClick = model::dismissPermission) { Text(stringResource(R.string.action_cancel)) } },
        )
    } else if (state.showDialog) {
        val release = state.release ?: return
        AlertDialog(
            onDismissRequest = model::dismiss,
            title = { Text(stringResource(R.string.update_available, release.versionName)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.update_description))
                    if (release.notes.isNotBlank()) Text(release.notes)
                    if (state.downloading || state.verifying) {
                        CircularProgressIndicator()
                        Text(stringResource(if (state.downloading) R.string.update_downloading else R.string.update_verifying))
                    }
                    state.error?.let { MessageCard(it, true) }
                }
            },
            confirmButton = {
                Button(onClick = { if (state.downloaded) model.install() else model.download() }, enabled = !state.busy) {
                    Text(stringResource(if (state.downloaded) R.string.update_install else R.string.update_download_install))
                }
            },
            dismissButton = { TextButton(onClick = model::dismiss, enabled = !state.verifying) {
                Text(stringResource(if (state.downloading) R.string.action_cancel else R.string.update_later))
            } },
        )
    }
}
