package com.despertadorflash

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Share-sheet entry point. The private assistant still asks before saving external text. */
class AssistantImportActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain")
            runCatching { intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.take(8000)?.toString()?.trim() }.getOrNull()
        else null
        if (!shared.isNullOrBlank()) {
            startActivity(Intent(this, AuroraAssistantActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(AuroraAssistantActivity.IMPORT_ANSWER, shared))
        }
        finish()
    }
}
