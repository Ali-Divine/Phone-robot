package dev.phonerobot.cloud

import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class CloudSettings(
    val endpoint: String = "",
    val token: String = "",
    val enabled: Boolean = false,
    val isDirectGemini: Boolean = true,
)

class CloudClient {
    companion object {
        private const val GEMINI_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"
        private const val SYSTEM_PROMPT =
            "You are a friendly phone robot's conversational voice. Reply in plain text, " +
            "usually one or two short sentences, at most 80 words. Be honest, polite, and helpful. " +
            "Keep answers concise and conversational. Do not output code or command payloads."
    }

    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS).retryOnConnectionFailure(false)
        .followRedirects(false).followSslRedirects(false).build()
    private var active: Call? = null

    fun ask(settings: CloudSettings, message: String, complete: (Result<String>) -> Unit) {
        cancel()
        if (!settings.enabled) {
            complete(Result.failure(IOException("AI is disabled in settings.")))
            return
        }
        if (message.isBlank() || message.length > 1000) {
            complete(Result.failure(IOException("Use a message between 1 and 1000 characters.")))
            return
        }

        val request = if (settings.isDirectGemini) {
            val key = settings.token.trim()
            if (key.length < 10 || key.length > 256 || !key.all { it in '!'..'~' }) {
                complete(Result.failure(IOException("Enter a valid Gemini API key.")))
                return
            }
            runCatching {
                val payload = JSONObject().apply {
                    put("system_instruction", JSONObject().apply {
                        put("parts", org.json.JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT)))
                    })
                    put("contents", org.json.JSONArray().put(
                        JSONObject().apply {
                            put("role", "user")
                            put("parts", org.json.JSONArray().put(JSONObject().put("text", message)))
                        }
                    ))
                    put("generationConfig", JSONObject().apply {
                        put("maxOutputTokens", 256)
                        put("temperature", 0.7)
                    })
                }
                val body = payload.toString().toRequestBody("application/json".toMediaType())
                Request.Builder()
                    .url("$GEMINI_URL?key=$key")
                    .post(body)
                    .build()
            }.getOrElse { error ->
                complete(Result.failure(IOException("Invalid request parameters: ${error.message}")))
                return
            }
        } else {
            val url = settings.endpoint.toHttpUrlOrNull()
            val validScheme = url?.scheme == "https" || url?.scheme == "http"
            if (url == null || !validScheme || url.username.isNotEmpty() ||
                url.password.isNotEmpty() || url.query != null || url.fragment != null ||
                settings.token.length < 32 || settings.token.length > 256 || !settings.token.all { it in '!'..'~' }) {
                complete(Result.failure(IOException("Configure an HTTP/HTTPS backend and a device token of 32–256 ASCII characters.")))
                return
            }
            runCatching {
                val body = JSONObject().put("message", message).toString().toRequestBody("application/json".toMediaType())
                Request.Builder().url(url.newBuilder().encodedPath("/v1/chat").build())
                    .header("Authorization", "Bearer ${settings.token}").post(body).build()
            }.getOrElse { error ->
                complete(Result.failure(IOException("Invalid request parameters: ${error.message}")))
                return
            }
        }

        val call = client.newCall(request)
        active = call
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = deliver(call,
                Result.failure(IOException("AI connection failed: ${e.message ?: "Check internet connection."}")), complete)
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        if (!it.isSuccessful) {
                            if (settings.isDirectGemini) {
                                when (it.code) {
                                    429 -> throw IOException("Gemini rate limit reached. Please try later.")
                                    400, 403 -> throw IOException("Invalid Gemini API key or access denied.")
                                    else -> throw IOException("Gemini service unavailable (HTTP ${it.code}).")
                                }
                            } else {
                                throw IOException(when (it.code) {
                                    401 -> "The backend rejected the device token."
                                    429 -> "AI limit reached. Please try later."
                                    else -> "AI service unavailable (HTTP ${it.code})."
                                })
                            }
                        }
                        val source = it.body?.source() ?: throw IOException("AI returned no response.")
                        source.request(16385)
                        if (source.buffer.size > 16384) throw IOException("AI response exceeded the size limit.")
                        val rawText = source.readUtf8()
                        val reply = if (settings.isDirectGemini) {
                            val json = JSONObject(rawText)
                            val candidates = json.optJSONArray("candidates") ?: throw IOException("Gemini returned no candidates.")
                            if (candidates.length() == 0) throw IOException("Gemini returned an empty reply.")
                            val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
                                ?: throw IOException("Gemini returned an unreadable response.")
                            val sb = StringBuilder()
                            for (i in 0 until parts.length()) {
                                val part = parts.getJSONObject(i)
                                if (part.has("text")) {
                                    sb.append(part.getString("text"))
                                }
                            }
                            sb.toString().trim()
                        } else {
                            JSONObject(rawText).optString("reply").trim()
                        }
                        if (reply.isEmpty() || reply.length > 2000) throw IOException("AI returned an invalid reply.")
                        reply
                    }
                }.recoverCatching { error ->
                    if (error is IOException) throw error
                    throw IOException("AI returned an unreadable response.")
                }
                deliver(call, result, complete)
            }
        })
    }
    private fun deliver(call: Call, result: Result<String>, complete: (Result<String>) -> Unit) {
        main.post { if (active === call && !call.isCanceled()) { active = null; complete(result) } }
    }
    fun cancel() { active?.cancel(); active = null }
    fun close() { cancel(); client.dispatcher.executorService.shutdown(); client.connectionPool.evictAll() }
}
