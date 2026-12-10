package com.nephclick.eyefield.utils

import androidx.compose.runtime.Composable

@Composable
expect fun rememberVoiceInputLauncher(
    language: String = "en",
    onResult: (String) -> Unit
): () -> Unit
