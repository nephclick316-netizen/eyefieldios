package com.nephclick.eyefield.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ApiKeys(
    val id: Int = 1,
    @SerialName("openrouter_key")
    val openrouterKey: String? = null,
    @SerialName("google_api_key")
    val googleApiKey: String? = null,
    @SerialName("free_model")
    val freeModel: String? = "openrouter/free",
    @SerialName("paid_model")
    val paidModel: String? = null,
    /** OpenRouter model that creates "Try it on" / "See it in your space" pictures. */
    @SerialName("image_model")
    val imageModel: String? = "google/gemini-2.5-flash-image"
)
