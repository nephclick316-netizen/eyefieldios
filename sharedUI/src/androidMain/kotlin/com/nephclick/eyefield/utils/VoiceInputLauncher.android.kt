package com.nephclick.eyefield.utils

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberVoiceInputLauncher(
    language: String,
    onResult: (String) -> Unit
): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim()
            if (!spoken.isNullOrBlank()) {
                onResult(spoken)
            }
        }
    }

    return {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (language == "fr") "fr-FR" else "en-US")
                putExtra(
                    RecognizerIntent.EXTRA_PROMPT,
                    if (language == "fr") "Parlez à Endocard..." else "Speak to Endocard..."
                )
            }
            launcher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Voice input unavailable on this device", Toast.LENGTH_SHORT).show()
        }
    }
}
