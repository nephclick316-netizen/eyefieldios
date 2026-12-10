package com.nephclick.eyefield.utils

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

object OpenRouterService {
    private val client = HttpClient()
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun callOpenRouter(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        imageBase64: String? = null
    ): Result<String> {
        return try {
            val requestBody = buildJsonObject {
                put("model", model.ifBlank { "openrouter/free" })
                putJsonArray("messages") {
                    add(buildJsonObject {
                        put("role", "system")
                        put("content", systemPrompt)
                    })
                    add(buildJsonObject {
                        put("role", "user")
                        if (imageBase64 != null) {
                            putJsonArray("content") {
                                add(buildJsonObject {
                                    put("type", "text")
                                    put("text", userPrompt)
                                })
                                add(buildJsonObject {
                                    put("type", "image_url")
                                    put("image_url", buildJsonObject {
                                        put("url", "data:image/jpeg;base64,$imageBase64")
                                    })
                                })
                            }
                        } else {
                            put("content", userPrompt)
                        }
                    })
                }
            }

            val response = client.post("https://openrouter.ai/api/v1/chat/completions") {
                contentType(ContentType.Application.Json)
                header("Authorization", "Bearer ${apiKey.trim()}")
                header("HTTP-Referer", "https://eyefield.pro")
                header("X-Title", "EyeField")
                setBody(requestBody.toString())
            }

            val status = response.status.value
            val responseText = response.bodyAsText()
            if (status !in 200..299) {
                val errMsg = try {
                    json.parseToJsonElement(responseText).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                } catch (_: Exception) { null }
                return Result.failure(Exception("HTTP $status: ${errMsg ?: responseText.take(160)}"))
            }

            val jsonObject = json.parseToJsonElement(responseText).jsonObject
            val choices = jsonObject["choices"]?.jsonArray
            val firstChoice = choices?.firstOrNull()?.jsonObject
            val message = firstChoice?.get("message")?.jsonObject
            val content = message?.get("content")?.jsonPrimitive?.content
            if (!content.isNullOrBlank()) {
                Result.success(content.trim())
            } else {
                Result.failure(Exception("Empty response from $model"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Live API test for the Admin Dashboard "Test API" button.
     */
    suspend fun testApiKey(apiKey: String, model: String): Pair<Boolean, String> {
        if (apiKey.isBlank()) return false to "Please enter an OpenRouter API key first."
        val targetModel = model.ifBlank { "openrouter/free" }
        val res = callOpenRouter(
            apiKey = apiKey,
            model = targetModel,
            systemPrompt = "Reply with a short 5-word confirmation that you are online.",
            userPrompt = "Ping"
        )
        return res.fold(
            onSuccess = { reply -> true to "Connected ($targetModel): $reply" },
            onFailure = { err -> false to "Failed ($targetModel): ${err.message}" }
        )
    }

    /**
     * Smart Free vs Paid OpenRouter routing for Endocard Virtual Companion:
     * - Paid model handles complex shopping comparisons, multi-item recommendations,
     *   Echoes event discovery, and deep reasoning (auto-falling back to Free if unavailable).
     * - Free model handles quick everyday chat, greetings, and simple Q&A.
     */
    suspend fun agenticChat(
        prompt: String,
        apiKey: String,
        freeModel: String = "openrouter/free",
        paidModel: String? = null,
        catalogContext: String = "",
        echoesContext: String = "",
        settingsContext: String = "",
        imageBase64: String? = null,
        language: String = "en"
    ): Pair<String, String> {
        val lower = prompt.lowercase()
        val needsPaidReasoning = imageBase64 != null || listOf(
            "compare", "best", "budget", "recommend", "cheapest", "under ", "worth",
            "plan", "event", "find me", "help me shop", "buy", "product", "deal",
            "setting", "privacy", "dark mode", "currency", "language", "accent"
        ).any { lower.contains(it) }

        val systemPrompt = buildString {
            appendLine("You are Endocard, the intelligent voice-first agentic virtual companion built directly into EyeField.")
            if (language == "fr") {
                appendLine("IMPORTANT: Respond ONLY in natural, clear French.")
            } else {
                appendLine("IMPORTANT: Respond in natural, clear English.")
            }
            appendLine("You help users: (1) find & buy products on Cascadea Marketplace (including from photos or live camera), (2) discover posts & events on Echoes, and (3) navigate & configure EyeField settings.")
            appendLine("When an image is provided, identify the item clearly in 1-2 short sentences and include 2-4 simple product/post search keywords at the end inside [KEYWORDS: word1, word2, word3] so EyeField can match live Cascadea products and Echoes posts.")
            appendLine("Keep responses warm, concise, and natural to listen to aloud (avoid markdown symbols like ** or ##).")
            if (catalogContext.isNotBlank()) {
                appendLine("\nLive Cascadea Products matching user query:")
                appendLine(catalogContext)
            }
            if (echoesContext.isNotBlank()) {
                appendLine("\nLive Echoes Posts / Events matching user query:")
                appendLine(echoesContext)
            }
            if (settingsContext.isNotBlank()) {
                appendLine("\nAvailable EyeField Settings:")
                appendLine(settingsContext)
            }
        }

        val cleanFree = freeModel.ifBlank { "openrouter/free" }
        val cleanPaid = paidModel?.trim()?.takeIf { it.isNotBlank() }

        if (needsPaidReasoning && cleanPaid != null) {
            val paidRes = callOpenRouter(apiKey, cleanPaid, systemPrompt, prompt, imageBase64 = imageBase64)
            if (paidRes.isSuccess) {
                return paidRes.getOrThrow() to "Pro ($cleanPaid)"
            }
        }

        if (imageBase64 != null) {
            val visionFallback = callOpenRouter(apiKey, "google/gemini-2.0-flash-exp:free", systemPrompt, prompt, imageBase64 = imageBase64)
            if (visionFallback.isSuccess) {
                return visionFallback.getOrThrow() to "Vision (Gemini)"
            }
        }

        val freeRes = callOpenRouter(apiKey, cleanFree, systemPrompt, prompt, imageBase64 = imageBase64)
        return freeRes.fold(
            onSuccess = { it to "Free ($cleanFree)" },
            onFailure = { err -> "I had trouble reaching Endocard AI right now (${err.message?.take(80)}). Please check your OpenRouter key in Admin Settings." to "Offline" }
        )
    }

    suspend fun getChatResponse(prompt: String, apiKey: String): String {
        return agenticChat(prompt = prompt, apiKey = apiKey).first
    }
}
