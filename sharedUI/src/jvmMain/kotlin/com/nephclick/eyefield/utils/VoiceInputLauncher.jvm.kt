package com.nephclick.eyefield.utils

import androidx.compose.runtime.Composable

@Composable
actual fun rememberVoiceInputLauncher(
    language: String,
    onResult: (String) -> Unit
): () -> Unit = {}
