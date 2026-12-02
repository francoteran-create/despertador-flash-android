package com.despertadorflash

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SignPackagesDialog(close: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { SignPackageStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var configured by remember { mutableStateOf(false) }
    var packages by remember { mutableStateOf(emptyList<DownloadableSignPackage>()) }
    var installed by remember { mutableStateOf(emptyMap<String, Int>()) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }

    suspend fun perform(action: () -> Unit = {}) {
        busy = true
        failed = false
        try {
            val state = withContext(Dispatchers.IO) {
                action()
                Triple(store.configured, store.cached(), store.installed())
            }
            configured = state.first
            packages = state.second
            installed = state.third
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            busy = false
        }
    }

    LaunchedEffect(store) { perform() }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text(stringResource(R.string.sign_packages_title)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (busy) CircularProgressIndicator()
                if (failed) Text(stringResource(R.string.sign_packages_error),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (!busy && !configured && !failed) Text(stringResource(R.string.sign_packages_no_catalog))
                if (configured) {
                    TextButton(enabled = !busy, onClick = { scope.launch { perform { store.refresh() } } },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.sign_packages_refresh))
                    }
                }
                packages.forEach { entry ->
                    val current = installed[entry.id] ?: 0
                    val language = when (entry.language.substringBefore('-').lowercase()) {
                        "aed" -> stringResource(R.string.sign_id_lsa)
                        "ase" -> stringResource(R.string.sign_id_asl)
                        "csg" -> stringResource(R.string.sign_package_chile)
                        "csn" -> stringResource(R.string.sign_package_colombia)
                        "mfs" -> stringResource(R.string.sign_package_mexico)
                        "bzs" -> stringResource(R.string.sign_id_libras)
                        else -> entry.language
                    }
                    val task = when (entry.kind) {
                        "isolated-sign" -> R.string.sign_package_isolated_sign
                        "isolated-letter" -> R.string.sign_package_isolated_letter
                        "fingerspelling-ctc" -> R.string.sign_package_fingerspelling
                        else -> R.string.sign_package_translation
                    }
                    Text(stringResource(R.string.sign_packages_entry, entry.name, language,
                        stringResource(task), entry.license, entry.bytes))
                    if (current < entry.version) {
                        TextButton(enabled = !busy, onClick = { scope.launch { perform { store.install(entry) } } },
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(if (current == 0) R.string.sign_packages_download else R.string.sign_packages_update))
                        }
                    }
                }
                installed.forEach { (id, version) ->
                    val name = packages.firstOrNull { it.id == id }?.name ?: id
                    Text(stringResource(R.string.sign_packages_installed, name, version))
                    TextButton(enabled = !busy, onClick = { scope.launch { perform { store.remove(id) } } },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.sign_packages_remove))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = close, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(android.R.string.ok))
            }
        }
    )
}
