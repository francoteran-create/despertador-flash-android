package com.despertadorflash

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.AtomicFile
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

internal data class AssistantTurn(val query: String, val answer: String = "")
internal enum class AssistantAction { SEND, CLEAR_DRAFT, CONTINUE }

internal sealed interface AssistantDelivery {
    data class Browser(val url: Uri) : AssistantDelivery
    data class Answer(val text: String) : AssistantDelivery
}

internal fun interface AssistantProvider {
    suspend fun deliver(query: String, history: List<AssistantTurn>): AssistantDelivery
}

private val chatGptWeb = AssistantProvider { _, _ ->
    AssistantDelivery.Browser(Uri.parse("https://chatgpt.com/"))
}

class AuroraAssistantActivity : ComponentActivity() {
    companion object { const val IMPORT_ANSWER = "com.despertadorflash.IMPORT_ANSWER" }
    private var imported by mutableStateOf("")
    private val file by lazy { AtomicFile(File(noBackupFilesDir, "assistant-private.json")) }
    private var history by mutableStateOf(emptyList<AssistantTurn>())
    private var shortcuts by mutableStateOf(emptyMap<AssistantAction, String>())
    private var consultation by mutableStateOf("")
    private var confirmation by mutableStateOf<String?>(null)
    private var status by mutableIntStateOf(0)
    private var voice: TextToSpeech? = null
    private var localVoice = false
    private var sending by mutableStateOf(false)
    private var pickingAction = false
    private val signs = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            result.data?.getStringExtra(SignTranslatorActivity.SIGN_TEXT)?.take(4000)?.let {
                if (pickingAction) acceptSign(it) else {
                    consultation = it
                    if (result.data?.getBooleanExtra(SignTranslatorActivity.REVIEW_SEND, false) == true)
                        confirmation = it
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pickingAction = savedInstanceState?.getBoolean("picking_action") ?: false
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        runCatching {
            val data = try {
                file.openRead().bufferedReader().use { JSONObject(it.readText()) }
            } catch (missing: FileNotFoundException) {
                if (file.baseFile.exists()) throw missing
                JSONObject()
            }
            val messages = data.optJSONArray("history") ?: JSONArray()
            history = ((messages.length() - 30).coerceAtLeast(0) until messages.length()).map { index ->
                val item = messages.getJSONObject(index)
                AssistantTurn(item.getString("query").take(4000), item.optString("answer").take(8000))
            }
            val actions = data.optJSONObject("actions") ?: JSONObject()
            shortcuts = AssistantAction.entries.mapNotNull { action ->
                actions.optString(action.name).takeIf(String::isNotBlank)?.let { action to it.take(SignDictionary.maxText) }
            }.toMap()
        }.onFailure { status = R.string.assistant_error }
        takeSharedAnswer(intent)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = cyan, surface = nearBlack)) { AssistantScreen() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeSharedAnswer(intent)
    }

    private fun takeSharedAnswer(intent: Intent) {
        val answer = intent.getStringExtra(IMPORT_ANSWER)?.take(8000)?.trim().orEmpty()
        intent.removeExtra(IMPORT_ANSWER)
        if (answer.isBlank()) return
        if (history.any { it.answer.isEmpty() }) imported = answer
        else status = R.string.assistant_no_pending
    }

    private fun pasteAnswer() {
        val clipboard = getSystemService(ClipboardManager::class.java)?.primaryClip
        imported = if (clipboard != null && clipboard.itemCount > 0)
            clipboard.getItemAt(0).text?.take(8000)?.toString().orEmpty()
        else ""
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("picking_action", pickingAction)
        super.onSaveInstanceState(outState)
    }

    private fun launchSigns(action: Boolean) {
        pickingAction = action
        signs.launch(Intent(this, SignTranslatorActivity::class.java)
            .putExtra(SignTranslatorActivity.PICK_TEXT, true)
            .putExtra(SignTranslatorActivity.PICK_ACTION, action))
    }

    override fun onPause() { voice?.stop(); super.onPause() }

    override fun onDestroy() { voice?.shutdown(); super.onDestroy() }

    private fun persist(items: List<AssistantTurn>, actions: Map<AssistantAction, String> = shortcuts): Boolean {
        val limited = items.takeLast(30)
        val result = runCatching {
            val serialized = JSONObject()
                .put("history", JSONArray().also { list ->
                    limited.forEach { list.put(JSONObject().put("query", it.query).put("answer", it.answer)) }
                }).put("actions", JSONObject().also { data -> actions.forEach { (action, label) -> data.put(action.name, label) } })
            val stream = file.startWrite()
            try {
                stream.write(serialized.toString().toByteArray(Charsets.UTF_8))
                file.finishWrite(stream)
            } catch (error: Exception) {
                file.failWrite(stream)
                throw error
            }
        }
        if (result.isFailure) {
            status = R.string.assistant_error
            return false
        }
        history = limited
        shortcuts = actions
        status = 0
        return true
    }

    private fun acceptSign(text: String) {
        when (shortcuts.entries.firstOrNull { it.value == text }?.key) {
            AssistantAction.SEND -> consultation.trim().takeIf(String::isNotEmpty)?.let { confirmation = it }
            AssistantAction.CLEAR_DRAFT -> consultation = ""
            AssistantAction.CONTINUE -> continueConversation()
            null -> status = R.string.assistant_unassigned_detected
        }
    }

    private fun continueConversation() {
        val turn = history.lastOrNull() ?: return
        consultation = getString(R.string.assistant_continue_context, turn.query.take(1200),
            turn.answer.take(2000), consultation.take(500)).take(4000)
    }

    private fun submit(query: String) {
        if (sending) return
        sending = true
        lifecycleScope.launch {
            try {
                when (val delivery = chatGptWeb.deliver(query, history)) {
                    is AssistantDelivery.Browser -> {
                        if (!persist(history + AssistantTurn(query))) return@launch
                        getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText(getString(R.string.assistant_query), getString(R.string.assistant_spanish_prefix, query)))
                        startActivity(Intent(Intent.ACTION_VIEW, delivery.url))
                        consultation = ""
                    }
                    is AssistantDelivery.Answer -> {
                        if (persist(history + AssistantTurn(query, delivery.text.take(8000)))) consultation = ""
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = R.string.assistant_browser_error
            } finally {
                sending = false
            }
        }
    }

    private fun speak(text: String) {
        OpeningAudio.stop()
        if (voice == null) {
            voice = TextToSpeech(this) { initialized ->
                val engine = voice
                val installed = engine?.voices.orEmpty().firstOrNull { it.locale.language == "es" && !it.isNetworkConnectionRequired }
                localVoice = initialized == TextToSpeech.SUCCESS && installed != null && engine?.setVoice(installed) == TextToSpeech.SUCCESS
                if (localVoice && !isFinishing && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
                    engine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "assistant")
                else status = R.string.sign_local_voice_unavailable
            }
        } else if (localVoice) voice?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "assistant")
        else status = R.string.sign_local_voice_unavailable
    }

    @Composable
    private fun AssistantScreen() {
        var enteredAnswer by rememberSaveable { mutableStateOf("") }
        LaunchedEffect(imported) {
            if (imported.isNotBlank()) {
                enteredAnswer = imported
                imported = ""
            }
        }
        var voiceEnabled by remember { mutableStateOf(false) }
        var settings by remember { mutableStateOf(false) }
        var clear by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 14.dp)) {
            NeonHeader(stringResource(R.string.assistant_title), ::finish)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.assistant_provider))
                Button(onClick = { launchSigns(false) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.assistant_sign)) }
                OutlinedTextField(consultation, { consultation = it.take(4000) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.assistant_query)) }, minLines = 2, maxLines = 5)
                Button(onClick = { confirmation = consultation.trim() }, enabled = consultation.isNotBlank() && !sending,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.assistant_send)) }
                if (status != 0) Text(stringResource(status), color = yellow)
                if (history.isNotEmpty()) TextButton(onClick = ::continueConversation,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.assistant_continue)) }
                if (shortcuts.isNotEmpty()) TextButton(onClick = { launchSigns(true) },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.assistant_run_action)) }
                TextButton(onClick = { settings = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.assistant_actions))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Switch(checked = voiceEnabled, onCheckedChange = { voiceEnabled = it; if (!it) voice?.stop() })
                    Text(stringResource(R.string.assistant_voice), modifier = Modifier.padding(top = 12.dp))
                }
                if (history.any { it.answer.isEmpty() }) {
                    TextButton(onClick = ::pasteAnswer, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.assistant_paste_answer))
                    }
                    OutlinedTextField(enteredAnswer, { enteredAnswer = it.take(8000) }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.assistant_import)) }, minLines = 2, maxLines = 5)
                    FilledTonalButton(onClick = {
                        val index = history.indexOfLast { it.answer.isEmpty() }
                        if (index >= 0 && persist(history.toMutableList().apply {
                            this[index] = this[index].copy(answer = enteredAnswer.trim())
                        })) enteredAnswer = ""
                    }, enabled = enteredAnswer.isNotBlank()) { Text(stringResource(R.string.assistant_store_answer)) }
                }
                history.asReversed().forEach { turn ->
                    HorizontalDivider()
                    Text(turn.query, style = MaterialTheme.typography.titleMedium)
                    Text(if (turn.answer.isBlank()) stringResource(R.string.assistant_waiting_answer) else turn.answer)
                    if (voiceEnabled && turn.answer.isNotBlank()) TextButton(onClick = { speak(turn.answer) }) {
                        Text(stringResource(R.string.sign_speak))
                    }
                }
                if (history.isNotEmpty()) TextButton(onClick = { clear = true }) { Text(stringResource(R.string.assistant_clear_history)) }
            }
        }
        confirmation?.let { query ->
            AlertDialog(onDismissRequest = { confirmation = null },
                title = { Text(stringResource(R.string.assistant_external_title)) },
                text = { Text(stringResource(R.string.assistant_external_detail)) },
                confirmButton = { TextButton(onClick = { confirmation = null; submit(query) }) { Text(stringResource(R.string.assistant_external_open)) } },
                dismissButton = { TextButton(onClick = { confirmation = null }) { Text(stringResource(R.string.sign_cancel)) } })
        }
        if (clear) AlertDialog(onDismissRequest = { clear = false },
            title = { Text(stringResource(R.string.assistant_clear_history)) },
            confirmButton = { TextButton(onClick = { persist(emptyList()); clear = false }) { Text(stringResource(R.string.sign_remove)) } },
            dismissButton = { TextButton(onClick = { clear = false }) { Text(stringResource(R.string.sign_cancel)) } })
        if (settings) {
            val entries = remember {
                runCatching { PrivateSignDictionary(this@AuroraAssistantActivity).load().examples
                    .filterValues { it.size >= PersonalSignPackage.samplesRequired }.keys.sorted() }.getOrDefault(emptyList())
            }
            AlertDialog(onDismissRequest = { settings = false }, title = { Text(stringResource(R.string.assistant_actions)) },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        if (entries.isEmpty()) Text(stringResource(R.string.assistant_no_signs))
                        AssistantAction.entries.forEach { action ->
                            var open by remember { mutableStateOf(false) }
                            val label = when (action) {
                                AssistantAction.SEND -> R.string.assistant_send
                                AssistantAction.CLEAR_DRAFT -> R.string.sign_clear
                                AssistantAction.CONTINUE -> R.string.assistant_continue
                            }
                            Text(stringResource(label))
                            TextButton(onClick = { open = true }) {
                                Text(shortcuts[action] ?: stringResource(R.string.assistant_unassigned))
                            }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.assistant_unassigned)) },
                                    onClick = { persist(history, shortcuts - action); open = false })
                                entries.forEach { name ->
                                    DropdownMenuItem(text = { Text(name) }, onClick = {
                                        persist(history, shortcuts.filterValues { it != name } + (action to name)); open = false
                                    })
                                }
                            }
                        }
                    }
                }, confirmButton = { TextButton(onClick = { settings = false }) { Text(stringResource(R.string.assistant_close)) } })
        }
    }
}
