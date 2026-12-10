package com.nephclick.eyefield.utils

import com.nephclick.eyefield.Supabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Something Endocard can do in the app. [parameters] is a JSON Schema object.
 * [confirmText] != null means the action affects other people or the user's account (sending a
 * message, posting, calling, following...): the user must approve it first.
 */
class AgentTool(
    val name: String,
    val description: String,
    val parameters: JsonObject = emptyParameters(),
    val confirmText: ((JsonObject) -> String)? = null,
    val run: suspend (JsonObject) -> String
) {
    companion object {
        fun emptyParameters() = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {})
        }

        /** Small helper for a schema with string / number properties. */
        fun params(required: List<String>, vararg props: Pair<String, Pair<String, String>>) = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                props.forEach { (name, typeAndDesc) ->
                    put(name, buildJsonObject {
                        put("type", typeAndDesc.first)
                        put("description", typeAndDesc.second)
                    })
                }
            })
            put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
        }
    }
}

/** Result of one user turn. */
data class AgentResult(
    val text: String,
    val model: String,
    /** Conversation to send next time (user, assistant and tool messages; no system prompt). */
    val history: List<JsonObject>,
    val error: String? = null
)

/**
 * Runs Endocard as an agent: the model (through the endocard-ai Edge Function, which holds the
 * OpenRouter key) decides which tools to call; the app runs them on the phone and sends the
 * results back, until the model gives its final answer.
 */
object EndocardAgent {
    private val json = Json { ignoreUnknownKeys = true }
    private const val MAX_STEPS = 6

    private fun toolSpec(tool: AgentTool) = buildJsonObject {
        put("type", "function")
        put("function", buildJsonObject {
            put("name", tool.name)
            put("description", tool.description)
            put("parameters", tool.parameters)
        })
    }

    fun textMessage(role: String, text: String) = buildJsonObject {
        put("role", role)
        put("content", text)
    }

    /** A user message with a photo (base64 JPEG). */
    fun imageMessage(text: String, imageBase64: String) = buildJsonObject {
        put("role", "user")
        put("content", buildJsonArray {
            add(buildJsonObject { put("type", "text"); put("text", text) })
            add(buildJsonObject {
                put("type", "image_url")
                put("image_url", buildJsonObject { put("url", "data:image/jpeg;base64,$imageBase64") })
            })
        })
    }

    /** One request to the server. Returns (assistant message, model) or an error code. */
    private suspend fun ask(task: String, messages: List<JsonObject>, tools: List<AgentTool>): Result<Pair<JsonObject, String>> {
        val body = buildJsonObject {
            put("task", task)
            put("messages", JsonArray(messages))
            if (tools.isNotEmpty()) put("tools", JsonArray(tools.map { toolSpec(it) }))
        }
        val (status, text) = Supabase.invokeFunction("endocard-ai", body)
        val obj = try { json.parseToJsonElement(text).jsonObject } catch (_: Exception) { null }
        if (status !in 200..299 || obj == null) {
            val code = obj?.get("error")?.jsonPrimitive?.contentOrNull ?: if (status == -1) "network" else "http_$status"
            return Result.failure(Exception(code))
        }
        val message = obj["message"]?.jsonObject ?: return Result.failure(Exception("empty"))
        val model = obj["model"]?.jsonPrimitive?.contentOrNull ?: ""
        return Result.success(message to model)
    }

    /**
     * Runs one user turn.
     * @param confirm shows the user what is about to happen and returns whether they approved.
     * @param onToolStarted lets the screen show progress ("Searching products...").
     */
    suspend fun run(
        systemPrompt: String,
        history: List<JsonObject>,
        userMessage: JsonObject,
        tools: List<AgentTool>,
        task: String = "chat",
        confirm: suspend (String) -> Boolean = { false },
        onToolStarted: (String) -> Unit = {}
    ): AgentResult {
        val conversation = (history.takeLast(20) + userMessage).toMutableList()
        var model = ""
        repeat(MAX_STEPS) {
            val result = ask(task, listOf(textMessage("system", systemPrompt)) + conversation, tools)
            val (message, usedModel) = result.getOrElse { e ->
                return AgentResult("", model, conversation, error = e.message ?: "error")
            }
            model = usedModel
            val toolCalls = (message["tool_calls"] as? JsonArray).orEmpty()
            if (toolCalls.isEmpty()) {
                val text = message["content"]?.let { contentText(it) }.orEmpty().trim()
                conversation += textMessage("assistant", text)
                return AgentResult(text, model, conversation)
            }
            // Keep the assistant's tool request in the conversation, then answer each call
            conversation += buildJsonObject {
                put("role", "assistant")
                put("content", message["content"]?.let { contentText(it) } ?: "")
                put("tool_calls", JsonArray(toolCalls))
            }
            for (call in toolCalls) {
                val callObj = call.jsonObject
                val id = callObj["id"]?.jsonPrimitive?.contentOrNull ?: ""
                val fn = callObj["function"]?.jsonObject
                val name = fn?.get("name")?.jsonPrimitive?.contentOrNull ?: ""
                val args = try {
                    json.parseToJsonElement(fn?.get("arguments")?.jsonPrimitive?.contentOrNull ?: "{}").jsonObject
                } catch (_: Exception) {
                    JsonObject(emptyMap())
                }
                val tool = tools.firstOrNull { it.name == name }
                val output = when {
                    tool == null -> "Unknown tool $name."
                    tool.confirmText != null && !confirm(tool.confirmText.invoke(args)) ->
                        "The user declined this action. Do not try it again unless they ask."
                    else -> try {
                        onToolStarted(name)
                        tool.run(args)
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        "Failed: ${e.message}"
                    }
                }
                conversation += buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", id)
                    put("content", output.take(6000))
                }
            }
        }
        return AgentResult("", model, conversation, error = "too_many_steps")
    }

    /** A single answer without tools (photo questions, business report). */
    suspend fun complete(systemPrompt: String, userMessage: JsonObject, task: String): AgentResult =
        run(systemPrompt, emptyList(), userMessage, emptyList(), task)

    private fun contentText(content: JsonElement): String = when (content) {
        is JsonPrimitive -> content.contentOrNull.orEmpty()
        is JsonArray -> content.joinToString("") { part ->
            (part as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
        }
        else -> ""
    }

    /** Arg helpers for tools. */
    fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
    fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.contentOrNull == "true"
}
