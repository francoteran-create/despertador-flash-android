package com.despertadorflash

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
internal fun SignLibrary(
    labels: Map<String, Int>,
    favorites: List<String>,
    draft: String,
    enabled: Boolean,
    showDictionary: Boolean,
    onTrain: (String) -> Unit,
    onPractice: (String) -> Unit,
    onManage: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onClear: () -> Unit,
    onAddFavorite: (String) -> Unit,
    onInsertFavorite: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit
) {
    var shortcuts by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    TextButton(onClick = { shortcuts = !shortcuts }, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.sign_favorites))
    }
    if (shortcuts) {
        OutlinedTextField(message, { message = it.take(SignDictionary.maxText) }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.sign_favorite_label)) }, maxLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            TextButton(enabled = enabled && message.isNotBlank(), onClick = { onAddFavorite(message); message = "" }) {
                Text(stringResource(R.string.sign_save))
            }
            TextButton(enabled = enabled && draft.isNotBlank() && draft.length <= SignDictionary.maxText,
                onClick = { onAddFavorite(draft) }) { Text(stringResource(R.string.sign_use_current)) }
        }
        favorites.forEach { favorite ->
            HorizontalDivider()
            Text(favorite, modifier = Modifier.padding(vertical = 4.dp))
            Row {
                TextButton(onClick = { onInsertFavorite(favorite) }) { Text(stringResource(R.string.sign_insert)) }
                TextButton(onClick = { onRemoveFavorite(favorite) }, enabled = enabled) {
                    Text(stringResource(R.string.sign_remove))
                }
            }
        }
    }
    if (showDictionary) {
        if (labels.isEmpty()) Text(stringResource(R.string.sign_dictionary_empty))
        labels.forEach { (label, samples) ->
            HorizontalDivider()
            Text(stringResource(R.string.sign_sample_count, label, samples, PersonalSignPackage.samplesRequired),
                modifier = Modifier.padding(top = 5.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(onClick = { onPractice(label) },
                    enabled = enabled && samples >= PersonalSignPackage.samplesRequired) {
                    Text(stringResource(R.string.sign_practice))
                }
                TextButton(onClick = { onManage(label) }, enabled = enabled) {
                    Text(stringResource(R.string.sign_manage_samples))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(onClick = { onTrain(label) }, enabled = enabled) { Text(stringResource(R.string.sign_more_samples)) }
                TextButton(onClick = { rename = label }, enabled = enabled) { Text(stringResource(R.string.sign_edit)) }
                TextButton(onClick = { remove = label }, enabled = enabled) { Text(stringResource(R.string.sign_remove)) }
            }
        }
        TextButton(onClick = { clear = true }, enabled = enabled) {
            Text(stringResource(R.string.sign_clear_library))
        }
    }
    rename?.let { old ->
        var replacement by remember(old) { mutableStateOf(old) }
        AlertDialog(onDismissRequest = { rename = null }, title = { Text(stringResource(R.string.sign_edit)) },
            text = {
                OutlinedTextField(replacement, { replacement = it.take(SignDictionary.maxText) },
                    label = { Text(stringResource(R.string.sign_teach_label)) }, maxLines = 4)
            },
            confirmButton = {
                TextButton(onClick = { rename = null; onRename(old, replacement) },
                    enabled = replacement.isNotBlank() && (replacement.trim() == old || replacement.trim() !in labels)) {
                    Text(stringResource(R.string.sign_save))
                }
            }, dismissButton = { TextButton(onClick = { rename = null }) { Text(stringResource(R.string.sign_cancel)) } })
    }
    val target = remove
    if (target != null || clear) {
        AlertDialog(onDismissRequest = { remove = null; clear = false },
            title = { Text(stringResource(if (clear) R.string.sign_clear_library else R.string.sign_remove)) },
            text = {
                Text(if (clear) stringResource(R.string.sign_clear_library_detail)
                    else stringResource(R.string.sign_remove_entry, target.orEmpty()),
                    Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()))
            },
            confirmButton = { TextButton(onClick = {
                if (clear) onClear() else target?.let(onDelete)
                remove = null
                clear = false
            }) { Text(stringResource(R.string.sign_remove)) } },
            dismissButton = { TextButton(onClick = { remove = null; clear = false }) { Text(stringResource(R.string.sign_cancel)) } })
    }
}
