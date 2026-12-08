package com.zapp.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Picks' "Ask": a question in your own words ("films like Inception, but without the dreaming"),
 * answered by an AI service with your own key. The key is kept encrypted on the box (added from
 * the phone page) and never logged. The answer is only a list of names: each one is looked up on
 * TMDB and dropped if it isn't a real title, so nothing made up ever shows.
 */
class AskAi(private val http: OkHttpClient, private val settings: Settings) {
    /** The services: OpenAI-style ones share one way of asking; Claude has its own. */
    enum class Provider(val label: String, val base: String, val model: String) {
        Claude("Claude", "https://api.anthropic.com/v1/messages", "claude-haiku-5-5"),
        OpenAI("OpenAI", "https://api.openai.com/v1/chat/completions", "gpt-5-mini"),
        Gemini("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", "gemini-2.5-flash"),
        Groq("Groq", "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile"),
        Other("Other (OpenAI-style)", "", ""),
    }

    val provider: Provider get() = Provider.entries.firstOrNull { it.name == settings.secret("aiProvider") } ?: Provider.Claude
    val enabled: Boolean get() = settings.secret("aiKey").isNotBlank()
    private val model get() = settings.secret("aiModel").ifBlank { provider.model }
    private val endpoint get() = if (provider == Provider.Other) settings.secret("aiBase").trimEnd('/').let { if (it.endsWith("/chat/completions")) it else "$it/chat/completions" } else provider.base

    /** Saves the service and key (from the phone page) after checking that they work. */
    suspend fun connect(p: Provider, key: String, model: String, base: String): String? {
        val old = listOf("aiProvider", "aiKey", "aiModel", "aiBase").associateWith { settings.secret(it) }
        settings.setSecret("aiProvider", p.name)
        settings.setSecret("aiKey", key.trim())
        settings.setSecret("aiModel", model.trim())
        settings.setSecret("aiBase", base.trim())
        val problem = runCatching { complete("Reply with the single word: ready", "ping", 10); null }.getOrElse { it.message ?: "Couldn't reach ${p.label}." }
        if (problem != null) old.forEach { (k, v) -> settings.setSecret(k, v) }
        return problem
    }

    fun disconnect() = listOf("aiKey", "aiModel", "aiBase").forEach { settings.setSecret(it, "") }

    /** One suggested title, as the service named it, with its reason. */
    data class Suggestion(val title: String, val year: Int?, val series: Boolean, val why: String)

    /** What will be sent, word for word: shown before anything goes. */
    fun prompt(question: String, tasteLine: String?, seen: List<String>, kids: Boolean): Pair<String, String> {
        val system = "You suggest films and TV series to watch. Answer only with JSON, no other text: " +
            "{\"picks\":[{\"title\":\"…\",\"year\":2010,\"type\":\"movie\" or \"series\",\"why\":\"one short sentence, under 12 words, saying why it fits the request\"}]}. " +
            "Give 14 real, well-known-enough titles that exist on TMDB, best match first. Don't suggest anything they've already seen." +
            if (kids) " This is for children: only titles suitable for kids, rated U or PG." else ""
        val user = buildString {
            append("Request: ").append(question.trim())
            tasteLine?.let { append("\nWhat they like: ").append(it) }
            if (seen.isNotEmpty()) append("\nAlready seen: ").append(seen.take(40).joinToString("; "))
        }
        return system to user
    }

    suspend fun ask(system: String, user: String): List<Suggestion> {
        val text = complete(system, user, 1400)
        val json = text.substring(text.indexOf('{').coerceAtLeast(0), (text.lastIndexOf('}') + 1).coerceAtLeast(0))
        val arr = runCatching { JSONObject(json).optJSONArray("picks") }.getOrNull() ?: throw IllegalStateException("${provider.label} didn't answer in the expected way. Try asking again.")
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = o.optString("title").trim().ifBlank { return@mapNotNull null }
            Suggestion(title, o.optInt("year").takeIf { it > 1900 }, o.optString("type").startsWith("s", true), o.optString("why").trim().take(90))
        }
    }

    /** Sends one question; returns the reply's text. Error messages never include the key. */
    private suspend fun complete(system: String, user: String, maxTokens: Int): String = withContext(Dispatchers.IO) {
        val key = settings.secret("aiKey").ifBlank { throw IllegalStateException("Add an AI service on the phone page first.") }
        val client = http.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()
        val claude = provider == Provider.Claude
        val body = if (claude) {
            JSONObject().put("model", model).put("max_tokens", maxTokens).put("system", system)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", user)))
        } else {
            JSONObject().put("model", model)
                .put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user)))
        }
        if (endpoint.isBlank() || model.isBlank()) throw IllegalStateException("Fill in the service's address and model on the phone page.")
        val req = Request.Builder().url(endpoint)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .apply {
                if (claude) {
                    header("x-api-key", key)
                    header("anthropic-version", "2023-06-01")
                } else {
                    header("Authorization", "Bearer $key")
                }
            }
            .build()
        client.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                throw IllegalStateException(
                    when (r.code) {
                        401, 403 -> "${provider.label} didn't accept the key."
                        404 -> "${provider.label} doesn't know the model \"$model\"."
                        429 -> "${provider.label} says too many requests, or the account is out of credit."
                        else -> "${provider.label} couldn't answer just now (${r.code})."
                    },
                )
            }
            val o = JSONObject(text)
            if (claude) {
                val c = o.optJSONArray("content")
                (0 until (c?.length() ?: 0)).joinToString("") { c!!.optJSONObject(it)?.optString("text").orEmpty() }
            } else {
                o.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
            }
        }
    }
}
