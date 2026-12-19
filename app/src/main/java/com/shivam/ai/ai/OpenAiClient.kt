package com.shivam.ai.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.shivam.ai.data.Settings
import com.shivam.ai.security.SecretScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.TreeMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class ToolCall(val id: String, val name: String, val arguments: String)
data class ChatMsg(
    val role: String,              // system | user | assistant | tool
    val content: String?,
    val toolCalls: List<ToolCall> = emptyList(),
    val toolCallId: String? = null,
    val images: List<String> = emptyList()   // data: URIs; sent only if the model is configured for vision
)
data class AiResult(val text: String, val toolCalls: List<ToolCall>)
class AiException(message: String, val httpCode: Int? = null, val retryAfterMs: Long? = null) : Exception(message)

/**
 * Client for the documented OpenAI-style `POST {base}/chat/completions` API (messages, tools, SSE streaming).
 * Online only. HTTPS only. The API key is read from the Keystore-backed store for each request and never logged.
 */
class OpenAiClient(private val settings: Settings) {
    /** null = unknown, true = last request succeeded, false = last request failed. */
    var connection by mutableStateOf<Boolean?>(null)
        private set

    private fun endpoint(): String {
        val base = settings.baseUrl.trim().trimEnd('/')
        if (base.isEmpty()) throw AiException("Set the API base URL in Settings first")
        val url = base.toHttpUrlOrNull() ?: throw AiException("API base URL is not a valid URL")
        if (!url.isHttps) throw AiException("API base URL must start with https://")
        if (settings.model.isBlank()) throw AiException("Set the model name in Settings first")
        return "$base/chat/completions"
    }

    private fun msgJson(m: ChatMsg): JsonObject = JsonObject().apply {
        addProperty("role", m.role)
        val c = m.content?.let { if (m.role == "system") it else SecretScanner.redact(it) }
        if (m.images.isNotEmpty() && m.role == "user") {
            add("content", JsonArray().also { a ->
                a.add(JsonObject().apply { addProperty("type", "text"); addProperty("text", c ?: "") })
                m.images.forEach { img ->
                    a.add(JsonObject().apply {
                        addProperty("type", "image_url")
                        add("image_url", JsonObject().apply { addProperty("url", img) })
                    })
                }
            })
        } else if (c == null) add("content", JsonNull.INSTANCE) else addProperty("content", c)
        if (m.toolCalls.isNotEmpty()) add("tool_calls", JsonArray().also { arr ->
            m.toolCalls.forEach { tc ->
                arr.add(JsonObject().apply {
                    addProperty("id", tc.id); addProperty("type", "function")
                    add("function", JsonObject().apply { addProperty("name", tc.name); addProperty("arguments", tc.arguments) })
                })
            }
        })
        m.toolCallId?.let { addProperty("tool_call_id", it) }
    }

    fun buildBody(messages: List<ChatMsg>, tools: JsonArray?, stream: Boolean): String = JsonObject().apply {
        addProperty("model", settings.model)
        add("messages", JsonArray().also { a -> messages.forEach { a.add(msgJson(it)) } })
        addProperty("temperature", settings.temperature)
        addProperty("max_tokens", settings.maxOutputTokens)
        if (stream) addProperty("stream", true)
        if (tools != null && settings.supportsTools && tools.size() > 0) add("tools", tools)
    }.toString()

    suspend fun chat(messages: List<ChatMsg>, tools: JsonArray?, onDelta: (String) -> Unit): AiResult =
        withContext(Dispatchers.IO) {
            val url = endpoint()
            val key = settings.apiKey() ?: throw AiException("Set your API key in Settings first")
            val stream = settings.streaming
            val body = buildBody(messages, tools, stream)
            var last: AiException? = null
            for (attempt in 0..2) {
                try {
                    val r = once(url, key, body, stream, onDelta)
                    connection = true
                    return@withContext r
                } catch (e: AiException) {
                    last = e
                    val retryable = e.httpCode == null || e.httpCode == 429 || e.httpCode >= 500
                    if (!retryable || attempt == 2) { connection = false; throw e }
                    delay(e.retryAfterMs ?: (1000L shl attempt))
                }
            }
            throw last ?: AiException("Request failed")
        }

    private suspend fun once(url: String, key: String, body: String, stream: Boolean, onDelta: (String) -> Unit): AiResult {
        val t = settings.timeoutSeconds.toLong().coerceIn(10, 600)
        val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(t, TimeUnit.SECONDS).callTimeout(t * 5, TimeUnit.SECONDS).build()
        val call = client.newCall(
            Request.Builder().url(url).header("Authorization", "Bearer $key")
                .post(body.toRequestBody("application/json".toMediaType())).build()
        )
        val handle = coroutineContext[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val raw = resp.body?.string()?.take(2000).orEmpty()
                    val ra = resp.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 20)?.times(1000)
                    throw AiException(errorMessage(resp.code, raw), resp.code, ra)
                }
                val rb = resp.body ?: throw AiException("Empty response from provider")
                val isSse = resp.header("Content-Type")?.contains("text/event-stream") == true
                if (!stream || !isSse) {
                    val r = parseFull(rb.string()); if (r.text.isNotEmpty()) onDelta(r.text); return r
                }
                val text = StringBuilder()
                val calls = TreeMap<Int, Array<StringBuilder>>() // index -> [id, name, args]
                val src = rb.source()
                while (!src.exhausted()) {
                    coroutineContext.ensureActive()
                    val line = src.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val d = line.removePrefix("data:").trim()
                    if (d == "[DONE]") break
                    val obj = try { JsonParser.parseString(d).asJsonObject } catch (e: Exception) { continue }
                    val choice = obj.getAsJsonArray("choices")?.firstOrNull()?.asJsonObject ?: continue
                    val delta = choice.getAsJsonObject("delta") ?: continue
                    str(delta.get("content"))?.let { text.append(it); onDelta(it) }
                    delta.getAsJsonArray("tool_calls")?.forEach { e ->
                        val o = e.asJsonObject
                        val idx = o.get("index")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                        val slot = calls.getOrPut(idx) { arrayOf(StringBuilder(), StringBuilder(), StringBuilder()) }
                        str(o.get("id"))?.let { slot[0].append(it) }
                        o.getAsJsonObject("function")?.let { f ->
                            str(f.get("name"))?.let { slot[1].append(it) }
                            str(f.get("arguments"))?.let { slot[2].append(it) }
                        }
                    }
                }
                return AiResult(text.toString(), calls.values.map { ToolCall(it[0].toString().ifEmpty { "call_${it[1]}" }, it[1].toString(), it[2].toString().ifEmpty { "{}" }) })
            }
        } catch (e: IOException) {
            coroutineContext.ensureActive()
            throw AiException("Network error: ${e.javaClass.simpleName}${e.message?.let { ": " + it.take(120) } ?: ""}")
        } finally {
            handle?.dispose()
        }
    }

    /** Plain one-shot completion (no tools) used for summaries. */
    suspend fun complete(system: String, user: String): String =
        chat(listOf(ChatMsg("system", system), ChatMsg("user", user)), null) {}.text

    /** POST {base}/embeddings (OpenAI-style). Inputs are redacted; the result keeps input order. */
    suspend fun embed(inputs: List<String>): List<FloatArray> = withContext(Dispatchers.IO) {
        val base = settings.baseUrl.trim().trimEnd('/')
        val u = base.toHttpUrlOrNull() ?: throw AiException("API base URL is invalid")
        if (!u.isHttps) throw AiException("API base URL must start with https://")
        if (settings.embeddingModel.isBlank()) throw AiException("Set an embedding model in Settings first")
        val key = settings.apiKey() ?: throw AiException("Set your API key in Settings first")
        val body = JsonObject().apply {
            addProperty("model", settings.embeddingModel)
            add("input", JsonArray().also { a -> inputs.forEach { a.add(SecretScanner.redact(it)) } })
        }.toString()
        val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
        val call = client.newCall(Request.Builder().url("$base/embeddings").header("Authorization", "Bearer $key")
            .post(body.toRequestBody("application/json".toMediaType())).build())
        val handle = coroutineContext[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
        try {
            call.execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw AiException(errorMessage(resp.code, raw.take(2000)), resp.code)
                val data = try { JsonParser.parseString(raw).asJsonObject.getAsJsonArray("data") } catch (e: Exception) { null }
                    ?: throw AiException("Embeddings response has no data array")
                val sorted = data.map { it.asJsonObject }.sortedBy { it.get("index")?.takeIf { x -> x.isJsonPrimitive }?.asInt ?: 0 }
                val out = sorted.map { o -> o.getAsJsonArray("embedding").map { it.asFloat }.toFloatArray() }
                if (out.size != inputs.size) throw AiException("Embeddings count mismatch (${out.size} for ${inputs.size})")
                out
            }
        } catch (e: IOException) {
            coroutineContext.ensureActive()
            throw AiException("Network error: ${e.javaClass.simpleName}")
        } finally { handle?.dispose() }
    }

    private fun str(e: JsonElement?): String? = if (e != null && e.isJsonPrimitive) e.asString else null

    fun parseFull(raw: String): AiResult {
        val obj = try { JsonParser.parseString(raw).asJsonObject } catch (e: Exception) { throw AiException("Provider returned a non-JSON response") }
        val msg = obj.getAsJsonArray("choices")?.firstOrNull()?.asJsonObject?.getAsJsonObject("message")
            ?: throw AiException("Provider response has no choices[0].message")
        val calls = msg.getAsJsonArray("tool_calls")?.mapNotNull { e ->
            val o = e.asJsonObject; val f = o.getAsJsonObject("function") ?: return@mapNotNull null
            ToolCall(str(o.get("id")) ?: "call_${str(f.get("name"))}", str(f.get("name")) ?: return@mapNotNull null, str(f.get("arguments")) ?: "{}")
        } ?: emptyList()
        return AiResult(str(msg.get("content")).orEmpty(), calls)
    }

    private fun errorMessage(code: Int, raw: String): String {
        val api = try { JsonParser.parseString(raw).asJsonObject.getAsJsonObject("error")?.get("message")?.asString } catch (e: Exception) { null }
        val hint = when (code) {
            401, 403 -> "Authentication failed - check the API key"
            404 -> "Endpoint or model not found - check base URL and model name"
            429 -> "Rate limited or quota exceeded"
            else -> "Provider error"
        }
        return "HTTP $code: $hint" + (api?.let { " - ${it.take(300)}" } ?: "")
    }
}
