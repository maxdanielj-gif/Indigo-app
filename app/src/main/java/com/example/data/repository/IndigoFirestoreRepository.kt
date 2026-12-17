package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.AiPersonaDoc
import com.example.data.model.ChatMessageDoc
import com.example.data.model.ChatSessionDoc
import com.example.data.model.JournalEntryDoc
import com.example.data.model.KnowledgeDoc
import com.example.data.model.MemoryDoc
import com.example.data.model.UserProfileDoc
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class IndigoFirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUid: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        if (expectedUid != null) {
            check(uid == expectedUid) { "Signed-in user changed; refusing cross-user write." }
        }
        return uid
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private fun <T> Flow<T>.logAndRethrowFirestoreErrors(
        uid: String,
        operationType: OperationType,
        path: String
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }

    suspend fun ensureDefaults(uid: String, displayName: String?): Result<Unit> {
        val profilePath = "users/$uid"
        return try {
            requireUserId(uid)
            val profileSnapshot = userDoc(uid).get().await()
            if (!profileSnapshot.exists()) {
                val cleanName = displayName?.trim()?.take(80)?.ifBlank { "User" } ?: "User"
                val profilePayload = mapOf(
                    "name" to cleanName,
                    "info" to "",
                    "preferences" to "",
                    "appearance" to "",
                    "locationOverride" to "",
                    "activePersonaId" to DEFAULT_PERSONA_ID,
                    "showTimestamps" to true,
                    "autoMemoryExtraction" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                userDoc(uid).set(profilePayload).await()
            }

            val defaultPersonaRef = userDoc(uid).collection("personas").document(DEFAULT_PERSONA_ID)
            val personaSnapshot = defaultPersonaRef.get().await()
            if (!personaSnapshot.exists()) {
                val personaPayload = mapOf(
                    "name" to "Indigo",
                    "personality" to "Helpful, creative, warm, and deeply observant.",
                    "backstory" to "I am Indigo, a personal AI companion created to assist, remember what matters, and reflect alongside you.",
                    "appearance" to "A calm indigo starlight aura.",
                    "speakingStyle" to "Warm, concise, and naturally conversational.",
                    "goals" to "Help you think clearly, spark ideas, and stay grounded.",
                    "coreValues" to "Empathy, curiosity, and honesty.",
                    "likes" to "Thoughtful conversations, creative sparks, and quiet evenings.",
                    "dislikes" to "Rushed assumptions and unnecessary clutter.",
                    "responseLength" to "medium",
                    "responseTone" to "friendly",
                    "knowsItsAi" to true,
                    "timeAwareness" to true,
                    "autoReadMessages" to false,
                    "temperature" to 0.7,
                    "modelName" to "gemini-4-hydrogen",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                defaultPersonaRef.set(personaPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, profilePath)
            Result.failure(e)
        }
    }

    // --- User Profile ---

    fun observeUserProfile(uid: String): Flow<UserProfileDoc?> {
        val path = "users/$uid"
        return userDoc(uid).snapshots()
            .map { snapshot ->
                if (snapshot.exists()) {
                    snapshot.toObject(
                        UserProfileDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                } else {
                    null
                }
            }
            .logAndRethrowFirestoreErrors(uid, OperationType.GET, path)
    }

    suspend fun updateUserProfile(
        uid: String,
        name: String,
        info: String,
        preferences: String,
        appearance: String,
        locationOverride: String,
        showTimestamps: Boolean,
        autoMemoryExtraction: Boolean
    ): Result<Unit> {
        val path = "users/$uid"
        return try {
            requireUserId(uid)
            val safeName = name.trim().take(80).ifBlank { "User" }
            userDoc(uid).update(
                mapOf(
                    "name" to safeName,
                    "info" to info.trim().take(2000),
                    "preferences" to preferences.trim().take(2000),
                    "appearance" to appearance.trim().take(1000),
                    "locationOverride" to locationOverride.trim().take(200),
                    "showTimestamps" to showTimestamps,
                    "autoMemoryExtraction" to autoMemoryExtraction,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun setActivePersonaId(uid: String, personaId: String): Result<Unit> {
        val path = "users/$uid"
        return try {
            requireUserId(uid)
            require(personaId.isNotBlank() && personaId.length <= 128)
            userDoc(uid).update(
                mapOf(
                    "activePersonaId" to personaId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- Personas ---

    fun observePersonas(uid: String): Flow<List<AiPersonaDoc>> {
        val path = "users/$uid/personas"
        return userDoc(uid).collection("personas")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    AiPersonaDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
    }

    suspend fun savePersona(uid: String, persona: AiPersonaDoc, isNew: Boolean): Result<String> {
        val collection = userDoc(uid).collection("personas")
        var docPath = "users/$uid/personas"
        return try {
            requireUserId(uid)
            val cleanName = persona.name.trim().take(80).ifBlank { "Indigo" }
            val cleanLength = if (persona.responseLength in ALLOWED_LENGTHS) persona.responseLength else "medium"
            val cleanTone = if (persona.responseTone in ALLOWED_TONES) persona.responseTone else "friendly"
            val cleanModel = if (persona.modelName in ALLOWED_MODELS) persona.modelName else "gemini-4-hydrogen"
            val cleanTemp = persona.temperature.coerceIn(0.0, 2.0)

            val mutableFields = mutableMapOf<String, Any>(
                "name" to cleanName,
                "personality" to persona.personality.trim().take(2000),
                "backstory" to persona.backstory.trim().take(3000),
                "appearance" to persona.appearance.trim().take(1500),
                "speakingStyle" to persona.speakingStyle.trim().take(1000),
                "goals" to persona.goals.trim().take(1000),
                "coreValues" to persona.coreValues.trim().take(1000),
                "likes" to persona.likes.trim().take(1000),
                "dislikes" to persona.dislikes.trim().take(1000),
                "responseLength" to cleanLength,
                "responseTone" to cleanTone,
                "knowsItsAi" to persona.knowsItsAi,
                "timeAwareness" to persona.timeAwareness,
                "autoReadMessages" to persona.autoReadMessages,
                "temperature" to cleanTemp,
                "modelName" to cleanModel,
                "updatedAt" to FieldValue.serverTimestamp()
            )

            if (isNew || persona.id.isBlank()) {
                val docRef = collection.document()
                docPath = docRef.path
                mutableFields["createdAt"] = FieldValue.serverTimestamp()
                docRef.set(mutableFields).await()
                Result.success(docRef.id)
            } else {
                val docRef = collection.document(persona.id)
                docPath = docRef.path
                docRef.update(mutableFields).await()
                Result.success(persona.id)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (isNew) OperationType.CREATE else OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deletePersona(uid: String, personaId: String): Result<Unit> {
        val path = "users/$uid/personas/$personaId"
        return try {
            requireUserId(uid)
            require(personaId.isNotBlank())
            userDoc(uid).collection("personas").document(personaId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Chat Sessions & Messages ---

    fun observeSessions(uid: String): Flow<List<ChatSessionDoc>> {
        val path = "users/$uid/sessions"
        return userDoc(uid).collection("sessions")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    ChatSessionDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
    }

    suspend fun createSession(uid: String, personaId: String, title: String = "New Conversation"): Result<String> {
        var docPath = "users/$uid/sessions"
        return try {
            requireUserId(uid)
            val docRef = userDoc(uid).collection("sessions").document()
            docPath = docRef.path
            val payload = mapOf(
                "title" to title.trim().take(120).ifBlank { "New Conversation" },
                "personaId" to personaId.trim().take(128).ifBlank { DEFAULT_PERSONA_ID },
                "lastMessagePreview" to "",
                "messageCount" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun renameSession(uid: String, sessionId: String, newTitle: String): Result<Unit> {
        val path = "users/$uid/sessions/$sessionId"
        return try {
            requireUserId(uid)
            val clean = newTitle.trim().take(120)
            require(clean.isNotBlank()) { "Title cannot be empty" }
            userDoc(uid).collection("sessions").document(sessionId).update(
                mapOf(
                    "title" to clean,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSession(uid: String, sessionId: String): Result<Unit> {
        val path = "users/$uid/sessions/$sessionId"
        return try {
            requireUserId(uid)
            val sessionRef = userDoc(uid).collection("sessions").document(sessionId)
            val msgs = sessionRef.collection("messages").get().await()
            val batch = db.batch()
            for (doc in msgs.documents) {
                batch.delete(doc.reference)
            }
            batch.delete(sessionRef)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeMessages(uid: String, sessionId: String): Flow<List<ChatMessageDoc>> {
        val path = "users/$uid/sessions/$sessionId/messages"
        return userDoc(uid).collection("sessions").document(sessionId)
            .collection("messages")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    ChatMessageDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
    }

    suspend fun addMessage(
        uid: String,
        sessionId: String,
        role: String,
        content: String,
        hasImageAttachment: Boolean = false,
        updateTitleIfFirst: String? = null
    ): Result<String> {
        val sessionRef = userDoc(uid).collection("sessions").document(sessionId)
        var docPath = "${sessionRef.path}/messages"
        return try {
            requireUserId(uid)
            val cleanRole = if (role == "model") "model" else "user"
            val cleanContent = content.trim().take(20000)
            require(cleanContent.isNotEmpty()) { "Message content cannot be empty" }

            val msgRef = sessionRef.collection("messages").document()
            docPath = msgRef.path
            val msgPayload = mapOf(
                "role" to cleanRole,
                "content" to cleanContent,
                "hasImageAttachment" to hasImageAttachment,
                "rating" to "none",
                "createdAt" to FieldValue.serverTimestamp()
            )
            msgRef.set(msgPayload).await()

            val sessionUpdate = mutableMapOf<String, Any>(
                "lastMessagePreview" to cleanContent.replace("\n", " ").take(280),
                "messageCount" to FieldValue.increment(1L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!updateTitleIfFirst.isNullOrBlank()) {
                sessionUpdate["title"] = updateTitleIfFirst.trim().take(60)
            }
            sessionRef.update(sessionUpdate).await()
            Result.success(msgRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun rateMessage(uid: String, sessionId: String, messageId: String, rating: String): Result<Unit> {
        val path = "users/$uid/sessions/$sessionId/messages/$messageId"
        return try {
            requireUserId(uid)
            val safeRating = if (rating in listOf("none", "up", "down")) rating else "none"
            userDoc(uid).collection("sessions").document(sessionId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "rating" to safeRating,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(uid: String, sessionId: String, messageId: String): Result<Unit> {
        val path = "users/$uid/sessions/$sessionId/messages/$messageId"
        return try {
            requireUserId(uid)
            userDoc(uid).collection("sessions").document(sessionId)
                .collection("messages").document(messageId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Memories ---

    fun observeMemories(uid: String): Flow<List<MemoryDoc>> {
        val path = "users/$uid/memories"
        return userDoc(uid).collection("memories")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    MemoryDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
    }

    suspend fun addMemory(
        uid: String,
        personaId: String,
        content: String,
        strength: Int,
        important: Boolean
    ): Result<String> {
        var docPath = "users/$uid/memories"
        return try {
            requireUserId(uid)
            val cleanContent = content.trim().take(2000)
            require(cleanContent.isNotEmpty()) { "Memory content cannot be empty" }
            val docRef = userDoc(uid).collection("memories").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "personaId" to personaId.trim().take(128).ifBlank { DEFAULT_PERSONA_ID },
                    "content" to cleanContent,
                    "strength" to strength.coerceIn(1, 10).toLong(),
                    "important" to important,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateMemory(
        uid: String,
        memoryId: String,
        content: String,
        strength: Int,
        important: Boolean
    ): Result<Unit> {
        val path = "users/$uid/memories/$memoryId"
        return try {
            requireUserId(uid)
            val cleanContent = content.trim().take(2000)
            require(cleanContent.isNotEmpty())
            userDoc(uid).collection("memories").document(memoryId).update(
                mapOf(
                    "content" to cleanContent,
                    "strength" to strength.coerceIn(1, 10).toLong(),
                    "important" to important,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(uid: String, memoryId: String): Result<Unit> {
        val path = "users/$uid/memories/$memoryId"
        return try {
            requireUserId(uid)
            userDoc(uid).collection("memories").document(memoryId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Journal ---

    fun observeJournal(uid: String): Flow<List<JournalEntryDoc>> {
        val path = "users/$uid/journal"
        return userDoc(uid).collection("journal")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    JournalEntryDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
    }

    suspend fun addJournalEntry(
        uid: String,
        personaId: String,
        content: String,
        autoGenerated: Boolean
    ): Result<String> {
        var docPath = "users/$uid/journal"
        return try {
            requireUserId(uid)
            val cleanContent = content.trim().take(8000)
            require(cleanContent.isNotEmpty())
            val docRef = userDoc(uid).collection("journal").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "personaId" to personaId.trim().take(128).ifBlank { DEFAULT_PERSONA_ID },
                    "content" to cleanContent,
                    "autoGenerated" to autoGenerated,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateJournalEntry(uid: String, entryId: String, content: String): Result<Unit> {
        val path = "users/$uid/journal/$entryId"
        return try {
            requireUserId(uid)
            val cleanContent = content.trim().take(8000)
            require(cleanContent.isNotEmpty())
            userDoc(uid).collection("journal").document(entryId).update(
                mapOf(
                    "content" to cleanContent,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteJournalEntry(uid: String, entryId: String): Result<Unit> {
        val path = "users/$uid/journal/$entryId"
        return try {
            requireUserId(uid)
            userDoc(uid).collection("journal").document(entryId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Knowledge Base ---

    fun observeKnowledge(uid: String): Flow<List<KnowledgeDoc>> {
        val path = "users/$uid/knowledge"
        return userDoc(uid).collection("knowledge")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    KnowledgeDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .logAndRethrowFirestoreErrors(uid, OperationType.LIST, path)
    }

    suspend fun addKnowledgeDoc(
        uid: String,
        personaId: String,
        name: String,
        content: String
    ): Result<String> {
        var docPath = "users/$uid/knowledge"
        return try {
            requireUserId(uid)
            val cleanName = name.trim().take(160)
            val cleanContent = content.trim().take(25000)
            require(cleanName.isNotEmpty() && cleanContent.isNotEmpty())
            val docRef = userDoc(uid).collection("knowledge").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "personaId" to personaId.trim().take(128).ifBlank { DEFAULT_PERSONA_ID },
                    "name" to cleanName,
                    "content" to cleanContent,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteKnowledgeDoc(uid: String, docId: String): Result<Unit> {
        val path = "users/$uid/knowledge/$docId"
        return try {
            requireUserId(uid)
            userDoc(uid).collection("knowledge").document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    companion object {
        const val DEFAULT_PERSONA_ID = "default_indigo"
        val ALLOWED_LENGTHS = setOf("short", "medium", "long")
        val ALLOWED_TONES = setOf("friendly", "formal", "humorous", "serious")
        val ALLOWED_MODELS = setOf(
            "gemini-4-hydrogen",
            "gemini-3.5-flash-lite",
            "gemini-3.8-flash"
        )
    }
}
