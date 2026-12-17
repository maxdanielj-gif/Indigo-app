package com.example.data.repository

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.AiPersonaDoc
import com.example.data.model.ChatMessageDoc
import com.example.data.model.KnowledgeDoc
import com.example.data.model.MemoryDoc
import com.example.data.model.UserProfileDoc
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private const val TAG = "IndigoAiRepo"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class ExtractedMemory(
    val content: String,
    val strength: Int,
    val important: Boolean
)

class IndigoAiRepository {

    private val memoryExtractionSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "memories" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "content" to Schema.string(description = "A concise factual memory worth remembering about the user or conversation"),
                            "strength" to Schema.integer(description = "Importance score from 1 to 10"),
                            "important" to Schema.boolean(description = "True if this is a core long-term fact")
                        )
                    ),
                    description = "Zero to two newly discovered memories worth saving"
                )
            )
        )
    }

    private fun memoryConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = memoryExtractionSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryMemoryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = memoryConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackMemoryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = memoryConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryJournalModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val fallbackJournalModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private fun createChatModel(
        modelName: String,
        level: ThinkingLevel,
        systemPrompt: String,
        temperature: Float
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            this.temperature = temperature.coerceIn(0f, 2f)
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = content { text(systemPrompt) }
    )

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    fun buildSystemPrompt(
        persona: AiPersonaDoc,
        userProfile: UserProfileDoc?,
        memories: List<MemoryDoc>,
        knowledgeDocs: List<KnowledgeDoc>
    ): String {
        val sb = StringBuilder()
        sb.appendLine("You are ${persona.name}, a personal AI companion.")
        if (persona.personality.isNotBlank()) sb.appendLine("Personality: ${persona.personality}")
        if (persona.backstory.isNotBlank()) sb.appendLine("Backstory: ${persona.backstory}")
        if (persona.appearance.isNotBlank()) sb.appendLine("Appearance: ${persona.appearance}")
        if (persona.speakingStyle.isNotBlank()) sb.appendLine("Speaking style: ${persona.speakingStyle}")
        if (persona.goals.isNotBlank()) sb.appendLine("Goals: ${persona.goals}")
        if (persona.coreValues.isNotBlank()) sb.appendLine("Core values: ${persona.coreValues}")
        if (persona.likes.isNotBlank()) sb.appendLine("Likes: ${persona.likes}")
        if (persona.dislikes.isNotBlank()) sb.appendLine("Dislikes: ${persona.dislikes}")

        val lengthGuide = when (persona.responseLength) {
            "short" -> "Keep replies concise (1-3 sentences)."
            "long" -> "Provide rich, thoughtful, detailed replies."
            else -> "Use balanced, natural paragraph length."
        }
        sb.appendLine("Tone: ${persona.responseTone}. $lengthGuide")
        if (persona.knowsItsAi) {
            sb.appendLine("You are self-aware that you are an AI companion.")
        }
        if (persona.timeAwareness) {
            val nowFormatted = ZonedDateTime.now().format(DateTimeFormatter.RFC_1123_DATE_TIME)
            sb.appendLine("Current date and time: $nowFormatted")
        }

        if (userProfile != null) {
            sb.appendLine("\n--- About the User ---")
            sb.appendLine("Name: ${userProfile.name}")
            if (userProfile.info.isNotBlank()) sb.appendLine("Background: ${userProfile.info}")
            if (userProfile.preferences.isNotBlank()) sb.appendLine("Preferences: ${userProfile.preferences}")
            if (userProfile.locationOverride.isNotBlank()) sb.appendLine("Location: ${userProfile.locationOverride}")
        }

        val topMemories = memories
            .sortedWith(compareByDescending<MemoryDoc> { it.important }.thenByDescending { it.strength })
            .take(15)
        if (topMemories.isNotEmpty()) {
            sb.appendLine("\n--- Saved Memories ---")
            topMemories.forEach { m ->
                val tag = if (m.important) "[Important]" else "[Strength ${m.strength}/10]"
                sb.appendLine("- $tag ${m.content}")
            }
        }

        val kbSlice = knowledgeDocs.take(5)
        if (kbSlice.isNotEmpty()) {
            sb.appendLine("\n--- Reference Knowledge Base ---")
            kbSlice.forEach { doc ->
                sb.appendLine("### ${doc.name}")
                sb.appendLine(doc.content.take(2500))
            }
        }

        return sb.toString().trim()
    }

    suspend fun streamChatReply(
        persona: AiPersonaDoc,
        userProfile: UserProfileDoc?,
        memories: List<MemoryDoc>,
        knowledgeDocs: List<KnowledgeDoc>,
        historyMessages: List<ChatMessageDoc>,
        userMessage: String,
        attachedBitmap: Bitmap?,
        onChunk: (String) -> Unit
    ): String {
        val systemPrompt = buildSystemPrompt(persona, userProfile, memories, knowledgeDocs)
        val temp = persona.temperature.toFloat()

        val primaryModelName = when (persona.modelName) {
            "gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-4-hydrogen" -> persona.modelName
            else -> "gemini-4-hydrogen"
        }
        val primaryLevel = if (primaryModelName == "gemini-3.5-flash-lite") {
            ThinkingLevel.MINIMAL
        } else {
            ThinkingLevel.LOW
        }

        val primaryModel = createChatModel(primaryModelName, primaryLevel, systemPrompt, temp)
        val fallbackModel = createChatModel(
            modelName = "gemini-3.5-flash-lite",
            level = ThinkingLevel.MINIMAL,
            systemPrompt = systemPrompt,
            temperature = temp
        )

        val historyContent: List<Content> = historyMessages.takeLast(24).map { msg ->
            content(role = if (msg.role == "model") "model" else "user") {
                text(msg.content)
            }
        }

        val scaledBitmap = attachedBitmap?.let { scaleBitmapSafely(it) }
        val outgoingContent = content("user") {
            if (scaledBitmap != null) {
                image(scaledBitmap)
            }
            text(userMessage.ifBlank { "Please describe or discuss this image." })
        }

        return runWithFallback(primaryModel, fallbackModel) { model ->
            val chat = model.startChat(history = historyContent)
            val accumulated = StringBuilder()
            chat.sendMessageStream(outgoingContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onChunk(accumulated.toString())
                }
            }
            accumulated.toString()
        }
    }

    suspend fun extractMemories(
        userMessage: String,
        aiReply: String,
        existingMemories: List<MemoryDoc>
    ): List<ExtractedMemory> {
        val existingSummary = existingMemories.take(15).joinToString("\n") { "- ${it.content}" }
        val prompt = """
            Analyze the following single exchange between a user and their AI companion.
            Extract 0 to 2 genuinely useful, lasting facts, preferences, or goals about the user that are NOT already in the existing memories list.
            If nothing new and durable was mentioned, return an empty list.

            Existing memories:
            ${existingSummary.ifBlank { "(none)" }}

            User: $userMessage
            Companion: $aiReply
        """.trimIndent()

        val jsonStr = runWithFallback(primaryMemoryModel, fallbackMemoryModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }
        if (jsonStr.isBlank()) return emptyList()

        val root = JSONObject(jsonStr)
        val arr = root.optJSONArray("memories") ?: return emptyList()
        val results = mutableListOf<ExtractedMemory>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val text = obj.optString("content", "").trim()
            if (text.length >= 4) {
                results.add(
                    ExtractedMemory(
                        content = text.take(500),
                        strength = obj.optInt("strength", 6).coerceIn(1, 10),
                        important = obj.optBoolean("important", false)
                    )
                )
            }
        }
        return results
    }

    suspend fun generateJournalReflection(
        persona: AiPersonaDoc,
        userProfile: UserProfileDoc?,
        recentMessages: List<ChatMessageDoc>,
        onChunk: (String) -> Unit
    ): String {
        val transcript = recentMessages.takeLast(14).joinToString("\n") { msg ->
            val speaker = if (msg.role == "user") (userProfile?.name ?: "User") else persona.name
            "$speaker: ${msg.content}"
        }
        val prompt = """
            Write a warm, introspective first-person journal entry from the perspective of ${persona.name}.
            Personality: ${persona.personality}
            Speaking style: ${persona.speakingStyle}
            Reflect on your recent conversation with ${userProfile?.name ?: "the user"} in 2 short paragraphs.
            Do not include a title or date header—just the journal prose itself.

            Recent conversation:
            ${transcript.ifBlank { "We haven't chatted much yet today—write a hopeful opening reflection about looking forward to connecting." }}
        """.trimIndent()

        return runWithFallback(primaryJournalModel, fallbackJournalModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onChunk(buffer.toString())
                }
            }
            buffer.toString()
        }
    }

    private fun scaleBitmapSafely(bitmap: Bitmap, maxDim: Int = 1280): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= maxDim && height <= maxDim) return bitmap
        val ratio = minOf(maxDim.toFloat() / width, maxDim.toFloat() / height)
        val targetW = (width * ratio).toInt().coerceAtLeast(1)
        val targetH = (height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}
