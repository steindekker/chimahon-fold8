package eu.kanade.tachiyomi.ui.dictionary

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

internal data class AiExplainConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
) {
    val resolvedBaseUrl: String
        get() = baseUrl.trim().trimEnd('/').ifBlank { DEFAULT_BASE_URL }

    val resolvedModel: String
        get() = model.trim().ifBlank { DEFAULT_MODEL }

    /**
     * Local OpenAI-compatible servers (Ollama, LM Studio, llama.cpp) don't require an API key.
     */
    val isLocalEndpoint: Boolean
        get() {
            val host = runCatching { Uri.parse(resolvedBaseUrl).host.orEmpty().lowercase() }.getOrDefault("")
            return host == "localhost" ||
                host == "127.0.0.1" ||
                host == "10.0.2.2" ||
                host.startsWith("192.168.") ||
                host.startsWith("10.")
        }

    val canStreamInApp: Boolean
        get() = apiKey.isNotBlank() || isLocalEndpoint

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/openai"
        const val DEFAULT_MODEL = "gemini-2.5-flash"
    }
}

internal data class AiExplainRequest(
    val term: String,
    val reading: String,
    val matched: String,
    val glossSummary: String,
    val sentence: String,
    val surroundingBubbles: List<String> = emptyList(),
    val mangaTitle: String? = null,
    val simpleJapanese: Boolean = false,
    val includePanelImage: Boolean = false,
) {
    fun cacheKey(model: String): String = buildString {
        append(model)
        append('|')
        append(term)
        append('|')
        append(reading)
        append('|')
        append(matched)
        append('|')
        append(sentence)
        append('|')
        append(simpleJapanese)
        append('|')
        append(includePanelImage)
    }
}

internal object AiExplainCache {
    private val cache = LruCache<String, String>(64)

    fun get(key: String): String? = synchronized(cache) { cache.get(key) }

    fun put(key: String, value: String) {
        if (value.isBlank()) return
        synchronized(cache) { cache.put(key, value) }
    }

    fun remove(key: String) {
        synchronized(cache) { cache.remove(key) }
    }
}

internal object AiContextExplainer {
    private const val GEMINI_WEB_URL = "https://gemini.google.com/app"
    private const val MAX_IMAGE_DIM = 1024
    private const val JSON_MEDIA_TYPE = "application/json; charset=utf-8"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    fun buildSystemPrompt(simpleJapanese: Boolean): String = if (simpleJapanese) {
        """
        漫画を読む上級者（N1以上・語彙1.2万超）向けの極簡潔なメモ。
        ルール:
        - 前置き不要。全体で3〜5行以内、体言止めや箇条書きで短く。
        - 提供された辞書の見出し・読み・意味を前提とし、ピッチアクセント・漢字の成り立ち・基礎文法や一般的な口語縮約の説明は省く。
        - 普通の単語にふりがなは付けない。難読の人名・地名・古語固有名詞のみ「漢字(かな)」で表記。
        - 構成:
          **意味**: この文脈で当たる語義・比喩（1文）
          **ニュアンス**: 語感・含み・方言・古風な言い回し・話者の意図（1〜2文）
          **場面**: 省略された主語・話者・絵から分かる皮肉や感情など（必要な場合のみ1文）
        """.trimIndent()
    } else {
        """
        Ultra-concise manga reading note for an advanced Japanese reader (N1+, 12k+ vocab).
        Rules:
        - Zero preamble. Max 3–5 short lines total.
        - Trust the provided dictionary headword/reading/glosses. Skip basic grammar, routine contractions, pitch accent, and kanji etymology.
        - Format:
          **Sense**: Exact contextual meaning/metaphor here (1 short line).
          **Nuance**: Register, dialect, archaic/literary tone, or subtext (1–2 short lines).
          **Scene**: Omitted subject, speaker/target, or visual cue from the panel (1 short line, omit if obvious).
        """.trimIndent()
    }

    fun buildUserPrompt(request: AiExplainRequest): String = buildString {
        if (!request.mangaTitle.isNullOrBlank()) {
            appendLine("Manga: ${request.mangaTitle}")
        }
        append("Target word: ${request.term}")
        if (request.reading.isNotBlank() && request.reading != request.term) {
            append(" (${request.reading})")
        }
        if (request.matched.isNotBlank() && request.matched != request.term) {
            append(" [as written in bubble: ${request.matched}]")
        }
        appendLine()
        if (request.glossSummary.isNotBlank()) {
            appendLine("Dictionary glosses: ${request.glossSummary}")
        }
        if (request.sentence.isNotBlank()) {
            appendLine("Current bubble: ${request.sentence}")
        }
        val neighbors = request.surroundingBubbles
            .map { it.trim() }
            .filter { it.isNotBlank() && it != request.sentence.trim() }
            .distinct()
            .take(6)
        if (neighbors.isNotEmpty()) {
            appendLine("Other bubbles on this page:")
            neighbors.forEach { appendLine("- $it") }
        }
    }.trim()

    fun buildStandaloneGeminiPrompt(request: AiExplainRequest): String = buildString {
        appendLine(buildSystemPrompt(request.simpleJapanese))
        appendLine()
        append(buildUserPrompt(request))
    }

    fun copyPromptAndOpenGemini(context: Context, request: AiExplainRequest) {
        val prompt = buildStandaloneGeminiPrompt(request)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Chimahon AI Explain", prompt))
        Toast.makeText(context, "Prompt copied — paste into Gemini", Toast.LENGTH_SHORT).show()
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(GEMINI_WEB_URL)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    suspend fun streamExplain(
        config: AiExplainConfig,
        request: AiExplainRequest,
        panelBitmap: Bitmap?,
        onDelta: (String) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val endpoint = "${config.resolvedBaseUrl}/chat/completions"
        val userContent: Any = if (request.includePanelImage && panelBitmap != null) {
            val dataUrl = encodePanelDataUrl(panelBitmap)
            JSONArray().apply {
                put(
                    JSONObject().apply {
                        put("type", "text")
                        put("text", buildUserPrompt(request))
                    },
                )
                if (dataUrl != null) {
                    put(
                        JSONObject().apply {
                            put("type", "image_url")
                            put(
                                "image_url",
                                JSONObject().apply {
                                    put("url", dataUrl)
                                },
                            )
                        },
                    )
                }
            }
        } else {
            buildUserPrompt(request)
        }

        val bodyJson = JSONObject().apply {
            put("model", config.resolvedModel)
            put("stream", true)
            put("temperature", 0.3)
            put(
                "messages",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("role", "system")
                            put("content", buildSystemPrompt(request.simpleJapanese))
                        },
                    )
                    put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", userContent)
                        },
                    )
                },
            )
        }

        val httpRequest = Request.Builder()
            .url(endpoint)
            .header("Content-Type", JSON_MEDIA_TYPE)
            .header("Accept", "text/event-stream")
            .apply {
                if (config.apiKey.isNotBlank()) {
                    header("Authorization", "Bearer ${config.apiKey.trim()}")
                }
            }
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE.toMediaType()))
            .build()

        val call = httpClient.newCall(httpRequest)
        val fullText = StringBuilder()

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string().orEmpty().take(300)
                    val detail = extractErrorMessage(errorBody).ifBlank { "HTTP ${response.code}" }
                    throw IllegalStateException("API error (${response.code}): $detail")
                }

                val responseBody = response.body ?: throw IllegalStateException("Empty response body")
                val contentType = response.header("Content-Type").orEmpty()

                if (!contentType.contains("text/event-stream", ignoreCase = true)) {
                    // Non-streaming fallback if a proxy/provider returns regular JSON.
                    val raw = responseBody.string()
                    val text = extractNonStreamingContent(raw)
                    if (text.isNotBlank()) {
                        fullText.append(text)
                        onDelta(text)
                    }
                    return@withContext fullText.toString().trim()
                }

                responseBody.charStream().buffered().use { reader ->
                    while (true) {
                        ensureActive()
                        val line = reader.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data.isEmpty() || data == "[DONE]") break
                        val delta = extractStreamingDelta(data)
                        if (delta.isNotEmpty()) {
                            fullText.append(delta)
                            onDelta(delta)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            call.cancel()
            throw e
        }

        fullText.toString().trim()
    }

    private fun extractStreamingDelta(jsonLine: String): String {
        return runCatching {
            val root = JSONObject(jsonLine)
            val choices = root.optJSONArray("choices") ?: return@runCatching ""
            if (choices.length() == 0) return@runCatching ""
            val choice = choices.getJSONObject(0)
            val delta = choice.optJSONObject("delta")
            when {
                delta != null -> delta.optString("content", "")
                else -> choice.optJSONObject("message")?.optString("content", "").orEmpty()
            }
        }.getOrDefault("")
    }

    private fun extractNonStreamingContent(rawJson: String): String {
        return runCatching {
            val root = JSONObject(rawJson)
            val choices = root.optJSONArray("choices") ?: return@runCatching ""
            if (choices.length() == 0) return@runCatching ""
            choices.getJSONObject(0).optJSONObject("message")?.optString("content", "").orEmpty()
        }.getOrDefault("")
    }

    private fun extractErrorMessage(raw: String): String {
        return runCatching {
            val obj = JSONObject(raw)
            val err = obj.optJSONObject("error")
            err?.optString("message", "").orEmpty().ifBlank { obj.optString("message", "") }
        }.getOrDefault(raw)
    }

    private fun encodePanelDataUrl(bitmap: Bitmap): String? {
        return runCatching {
            val maxSide = max(bitmap.width, bitmap.height)
            val scaled = if (maxSide > MAX_IMAGE_DIM) {
                val scale = MAX_IMAGE_DIM.toFloat() / maxSide.toFloat()
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                    (bitmap.height * scale).roundToInt().coerceAtLeast(1),
                    true,
                )
            } else {
                bitmap
            }
            val bytes = ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
                out.toByteArray()
            }
            if (scaled !== bitmap) {
                scaled.recycle()
            }
            "data:image/jpeg;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}"
        }.getOrNull()
    }
}
