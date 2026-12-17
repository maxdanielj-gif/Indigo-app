package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AiPersonaDoc
import com.example.data.model.ChatMessageDoc
import com.example.data.model.ChatSessionDoc
import com.example.data.model.JournalEntryDoc
import com.example.data.model.KnowledgeDoc
import com.example.data.model.MemoryDoc
import com.example.data.model.UiState
import com.example.data.model.UserProfileDoc
import com.example.data.repository.IndigoAiRepository
import com.example.data.repository.IndigoFirestoreRepository
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "IndigoViewModel"
private const val STOP_TIMEOUT_MS = 5_000L

sealed interface AiStreamState {
    data object Idle : AiStreamState
    data object Thinking : AiStreamState
    data class Streaming(val text: String) : AiStreamState
    data class Error(val message: String) : AiStreamState
}

@OptIn(ExperimentalCoroutinesApi::class)
class IndigoViewModel(
    private val firestoreRepo: IndigoFirestoreRepository,
    private val aiRepo: IndigoAiRepository,
    val currentUserId: String,
    initialDisplayName: String?
) : ViewModel() {

    private fun <T> Flow<T>.toUiState(errorLabel: String): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, errorLabel, root)
                emit(UiState.Error(root.localizedMessage ?: errorLabel))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val userProfileState: StateFlow<UiState<UserProfileDoc?>> =
        firestoreRepo.observeUserProfile(currentUserId)
            .toUiState("Failed to load user profile")

    val personasState: StateFlow<UiState<List<AiPersonaDoc>>> =
        firestoreRepo.observePersonas(currentUserId)
            .map { list ->
                list.sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
            }
            .toUiState("Failed to load personas")

    val activePersona: StateFlow<AiPersonaDoc> = combine(
        userProfileState,
        personasState
    ) { profileState, personasUi ->
        val activeId = (profileState as? UiState.Success)?.data?.activePersonaId
            ?: IndigoFirestoreRepository.DEFAULT_PERSONA_ID
        val list = (personasUi as? UiState.Success)?.data.orEmpty()
        list.firstOrNull { it.id == activeId }
            ?: list.firstOrNull()
            ?: AiPersonaDoc(id = IndigoFirestoreRepository.DEFAULT_PERSONA_ID)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = AiPersonaDoc(id = IndigoFirestoreRepository.DEFAULT_PERSONA_ID)
    )

    val allSessionsState: StateFlow<UiState<List<ChatSessionDoc>>> =
        firestoreRepo.observeSessions(currentUserId)
            .map { list ->
                list.sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
            }
            .toUiState("Failed to load chat sessions")

    val personaSessions: StateFlow<List<ChatSessionDoc>> = combine(
        allSessionsState,
        activePersona
    ) { sessionsUi, persona ->
        val all = (sessionsUi as? UiState.Success)?.data.orEmpty()
        all.filter { it.personaId == persona.id }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = emptyList()
    )

    private val _selectedSessionId = MutableStateFlow<String?>(null)

    val activeSessionId: StateFlow<String?> = combine(
        _selectedSessionId,
        personaSessions
    ) { selected, sessions ->
        if (selected != null && sessions.any { it.id == selected }) {
            selected
        } else {
            sessions.firstOrNull()?.id
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = null
    )

    val messagesState: StateFlow<UiState<List<ChatMessageDoc>>> =
        activeSessionId.flatMapLatest { sessionId ->
            if (sessionId.isNullOrBlank()) {
                flowOf(emptyList())
            } else {
                firestoreRepo.observeMessages(currentUserId, sessionId)
            }
        }.toUiState("Failed to load messages")

    val allMemoriesState: StateFlow<UiState<List<MemoryDoc>>> =
        firestoreRepo.observeMemories(currentUserId)
            .map { list ->
                list.sortedWith(
                    compareByDescending<MemoryDoc> { it.important }
                        .thenByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                )
            }
            .toUiState("Failed to load memories")

    val personaMemories: StateFlow<List<MemoryDoc>> = combine(
        allMemoriesState,
        activePersona
    ) { memUi, persona ->
        (memUi as? UiState.Success)?.data.orEmpty().filter { it.personaId == persona.id }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = emptyList()
    )

    val allJournalState: StateFlow<UiState<List<JournalEntryDoc>>> =
        firestoreRepo.observeJournal(currentUserId)
            .map { list ->
                list.sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
            }
            .toUiState("Failed to load journal entries")

    val personaJournal: StateFlow<List<JournalEntryDoc>> = combine(
        allJournalState,
        activePersona
    ) { jUi, persona ->
        (jUi as? UiState.Success)?.data.orEmpty().filter { it.personaId == persona.id }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = emptyList()
    )

    val allKnowledgeState: StateFlow<UiState<List<KnowledgeDoc>>> =
        firestoreRepo.observeKnowledge(currentUserId)
            .map { list ->
                list.sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
            }
            .toUiState("Failed to load knowledge base")

    val personaKnowledge: StateFlow<List<KnowledgeDoc>> = combine(
        allKnowledgeState,
        activePersona
    ) { kbUi, persona ->
        (kbUi as? UiState.Success)?.data.orEmpty().filter { it.personaId == persona.id }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = emptyList()
    )

    private val _chatStreamState = MutableStateFlow<AiStreamState>(AiStreamState.Idle)
    val chatStreamState: StateFlow<AiStreamState> = _chatStreamState.asStateFlow()

    private val _journalStreamState = MutableStateFlow<AiStreamState>(AiStreamState.Idle)
    val journalStreamState: StateFlow<AiStreamState> = _journalStreamState.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _lastAutoReadText = MutableStateFlow<Pair<Long, String>?>(null)
    val lastAutoReadText: StateFlow<Pair<Long, String>?> = _lastAutoReadText.asStateFlow()

    init {
        viewModelScope.launch {
            val res = firestoreRepo.ensureDefaults(currentUserId, initialDisplayName)
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage
                    ?: "Could not initialize your workspace."
            }
        }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun clearChatError() {
        if (_chatStreamState.value is AiStreamState.Error) {
            _chatStreamState.value = AiStreamState.Idle
        }
    }

    fun selectSession(sessionId: String) {
        _selectedSessionId.value = sessionId
    }

    fun createNewSession(onCreated: (String) -> Unit = {}) {
        viewModelScope.launch {
            val personaId = activePersona.value.id.ifBlank { IndigoFirestoreRepository.DEFAULT_PERSONA_ID }
            val result = firestoreRepo.createSession(currentUserId, personaId)
            result.onSuccess { newId ->
                _selectedSessionId.value = newId
                onCreated(newId)
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Failed to create chat session."
            }
        }
    }

    fun renameSession(sessionId: String, newTitle: String) {
        viewModelScope.launch {
            val res = firestoreRepo.renameSession(currentUserId, sessionId, newTitle)
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to rename session."
            }
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            val res = firestoreRepo.deleteSession(currentUserId, sessionId)
            if (res.isSuccess && _selectedSessionId.value == sessionId) {
                _selectedSessionId.value = null
            } else if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to delete session."
            }
        }
    }

    fun sendMessage(rawText: String, attachedBitmap: Bitmap? = null) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty() && attachedBitmap == null) return
        if (_chatStreamState.value is AiStreamState.Thinking || _chatStreamState.value is AiStreamState.Streaming) return

        val displayContent = trimmed.ifEmpty { "[Shared a photo]" }
        val persona = activePersona.value
        val userProfile = (userProfileState.value as? UiState.Success)?.data
        val memories = personaMemories.value
        val knowledgeDocs = personaKnowledge.value
        val currentHistory = (messagesState.value as? UiState.Success)?.data.orEmpty()

        viewModelScope.launch {
            _chatStreamState.value = AiStreamState.Thinking
            try {
                // Ensure a session exists for this persona
                val sessionId = activeSessionId.value ?: run {
                    val created = firestoreRepo.createSession(
                        uid = currentUserId,
                        personaId = persona.id,
                        title = displayContent.take(48)
                    )
                    val id = created.getOrElse { err ->
                        _chatStreamState.value = AiStreamState.Error(
                            err.localizedMessage ?: "Could not start a new conversation."
                        )
                        return@launch
                    }
                    _selectedSessionId.value = id
                    id
                }

                val isFirstMessage = currentHistory.isEmpty()
                val userWriteResult = firestoreRepo.addMessage(
                    uid = currentUserId,
                    sessionId = sessionId,
                    role = "user",
                    content = displayContent,
                    hasImageAttachment = attachedBitmap != null,
                    updateTitleIfFirst = if (isFirstMessage) displayContent.take(52) else null
                )
                if (userWriteResult.isFailure) {
                    _chatStreamState.value = AiStreamState.Error(
                        userWriteResult.exceptionOrNull()?.localizedMessage
                            ?: "Could not save your message."
                    )
                    return@launch
                }

                val replyText = aiRepo.streamChatReply(
                    persona = persona,
                    userProfile = userProfile,
                    memories = memories,
                    knowledgeDocs = knowledgeDocs,
                    historyMessages = currentHistory,
                    userMessage = trimmed,
                    attachedBitmap = attachedBitmap,
                    onChunk = { partial ->
                        _chatStreamState.value = AiStreamState.Streaming(partial)
                    }
                )

                if (replyText.isBlank()) {
                    _chatStreamState.value = AiStreamState.Error("The companion returned an empty reply. Please try again.")
                    return@launch
                }

                val modelWriteResult = firestoreRepo.addMessage(
                    uid = currentUserId,
                    sessionId = sessionId,
                    role = "model",
                    content = replyText
                )
                if (modelWriteResult.isFailure) {
                    _statusBanner.value = modelWriteResult.exceptionOrNull()?.localizedMessage
                        ?: "Reply generated, but failed to sync to cloud."
                }
                _chatStreamState.value = AiStreamState.Idle

                if (persona.autoReadMessages) {
                    _lastAutoReadText.value = System.currentTimeMillis() to replyText
                }

                // Background automatic memory extraction (if enabled)
                if (userProfile?.autoMemoryExtraction != false && trimmed.length >= 12) {
                    launch {
                        try {
                            val discovered = aiRepo.extractMemories(trimmed, replyText, memories)
                            discovered.forEach { mem ->
                                firestoreRepo.addMemory(
                                    uid = currentUserId,
                                    personaId = persona.id,
                                    content = mem.content,
                                    strength = mem.strength,
                                    important = mem.important
                                )
                            }
                            if (discovered.isNotEmpty()) {
                                _statusBanner.value = "Saved ${discovered.size} new ${if (discovered.size == 1) "memory" else "memories"}."
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Auto memory extraction skipped", e)
                        }
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Chat reply timed out after fallback", e)
                _chatStreamState.value = AiStreamState.Error(
                    "Response timed out. Please check your connection and try again."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat reply failed", e)
                _chatStreamState.value = AiStreamState.Error(
                    e.localizedMessage ?: "Failed to generate reply."
                )
            }
        }
    }

    fun rateMessage(messageId: String, rating: String) {
        val sessionId = activeSessionId.value ?: return
        viewModelScope.launch {
            firestoreRepo.rateMessage(currentUserId, sessionId, messageId, rating)
        }
    }

    fun deleteMessage(messageId: String) {
        val sessionId = activeSessionId.value ?: return
        viewModelScope.launch {
            firestoreRepo.deleteMessage(currentUserId, sessionId, messageId)
        }
    }

    // --- Personas ---

    fun switchPersona(personaId: String) {
        viewModelScope.launch {
            val res = firestoreRepo.setActivePersonaId(currentUserId, personaId)
            if (res.isSuccess) {
                _selectedSessionId.value = null
                _statusBanner.value = "Switched active companion."
            } else {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to switch persona."
            }
        }
    }

    fun savePersona(persona: AiPersonaDoc, isNew: Boolean, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            val res = firestoreRepo.savePersona(currentUserId, persona, isNew)
            res.onSuccess { savedId ->
                if (isNew) {
                    firestoreRepo.setActivePersonaId(currentUserId, savedId)
                    _selectedSessionId.value = null
                }
                _statusBanner.value = if (isNew) "Created ${persona.name}." else "Saved ${persona.name}."
                onSaved()
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Failed to save persona."
            }
        }
    }

    fun deletePersona(personaId: String) {
        viewModelScope.launch {
            val all = (personasState.value as? UiState.Success)?.data.orEmpty()
            if (all.size <= 1) {
                _statusBanner.value = "You need at least one companion persona."
                return@launch
            }
            val res = firestoreRepo.deletePersona(currentUserId, personaId)
            if (res.isSuccess) {
                if (activePersona.value.id == personaId) {
                    val next = all.firstOrNull { it.id != personaId }
                    if (next != null) {
                        firestoreRepo.setActivePersonaId(currentUserId, next.id)
                    }
                }
                _statusBanner.value = "Persona deleted."
            } else {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to delete persona."
            }
        }
    }

    // --- Memory ---

    fun addMemory(content: String, strength: Int, important: Boolean) {
        viewModelScope.launch {
            val res = firestoreRepo.addMemory(
                uid = currentUserId,
                personaId = activePersona.value.id,
                content = content,
                strength = strength,
                important = important
            )
            _statusBanner.value = if (res.isSuccess) {
                "Memory saved."
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Failed to save memory."
            }
        }
    }

    fun updateMemory(memoryId: String, content: String, strength: Int, important: Boolean) {
        viewModelScope.launch {
            val res = firestoreRepo.updateMemory(currentUserId, memoryId, content, strength, important)
            _statusBanner.value = if (res.isSuccess) {
                "Memory updated."
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Failed to update memory."
            }
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            val res = firestoreRepo.deleteMemory(currentUserId, memoryId)
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to delete memory."
            }
        }
    }

    // --- Journal ---

    fun generateJournalReflection() {
        if (_journalStreamState.value is AiStreamState.Thinking || _journalStreamState.value is AiStreamState.Streaming) return
        val persona = activePersona.value
        val profile = (userProfileState.value as? UiState.Success)?.data
        val recentMsgs = (messagesState.value as? UiState.Success)?.data.orEmpty()

        viewModelScope.launch {
            _journalStreamState.value = AiStreamState.Thinking
            try {
                val reflection = aiRepo.generateJournalReflection(
                    persona = persona,
                    userProfile = profile,
                    recentMessages = recentMsgs,
                    onChunk = { partial ->
                        _journalStreamState.value = AiStreamState.Streaming(partial)
                    }
                )
                if (reflection.isBlank()) {
                    _journalStreamState.value = AiStreamState.Error("Reflection came back empty. Please try again.")
                    return@launch
                }
                val res = firestoreRepo.addJournalEntry(
                    uid = currentUserId,
                    personaId = persona.id,
                    content = reflection,
                    autoGenerated = true
                )
                _journalStreamState.value = AiStreamState.Idle
                if (res.isSuccess) {
                    _statusBanner.value = "New reflection added to journal."
                } else {
                    _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Could not save reflection."
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Journal generation timed out", e)
                _journalStreamState.value = AiStreamState.Error("Reflection timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Journal generation failed", e)
                _journalStreamState.value = AiStreamState.Error(
                    e.localizedMessage ?: "Could not generate journal reflection."
                )
            }
        }
    }

    fun addManualJournalEntry(content: String) {
        viewModelScope.launch {
            val res = firestoreRepo.addJournalEntry(
                uid = currentUserId,
                personaId = activePersona.value.id,
                content = content,
                autoGenerated = false
            )
            _statusBanner.value = if (res.isSuccess) "Journal entry saved." else {
                res.exceptionOrNull()?.localizedMessage ?: "Failed to save entry."
            }
        }
    }

    fun updateJournalEntry(entryId: String, content: String) {
        viewModelScope.launch {
            val res = firestoreRepo.updateJournalEntry(currentUserId, entryId, content)
            _statusBanner.value = if (res.isSuccess) "Journal entry updated." else {
                res.exceptionOrNull()?.localizedMessage ?: "Failed to update entry."
            }
        }
    }

    fun deleteJournalEntry(entryId: String) {
        viewModelScope.launch {
            val res = firestoreRepo.deleteJournalEntry(currentUserId, entryId)
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to delete entry."
            }
        }
    }

    // --- Knowledge Base ---

    fun addKnowledgeDoc(name: String, content: String) {
        viewModelScope.launch {
            val res = firestoreRepo.addKnowledgeDoc(
                uid = currentUserId,
                personaId = activePersona.value.id,
                name = name,
                content = content
            )
            _statusBanner.value = if (res.isSuccess) {
                "Added \"$name\" to knowledge base."
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Failed to add document."
            }
        }
    }

    fun deleteKnowledgeDoc(docId: String) {
        viewModelScope.launch {
            val res = firestoreRepo.deleteKnowledgeDoc(currentUserId, docId)
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to delete document."
            }
        }
    }

    // --- User Profile & Settings ---

    fun updateUserProfile(
        name: String,
        info: String,
        preferences: String,
        appearance: String,
        locationOverride: String
    ) {
        val current = (userProfileState.value as? UiState.Success)?.data
        viewModelScope.launch {
            val res = firestoreRepo.updateUserProfile(
                uid = currentUserId,
                name = name,
                info = info,
                preferences = preferences,
                appearance = appearance,
                locationOverride = locationOverride,
                showTimestamps = current?.showTimestamps ?: true,
                autoMemoryExtraction = current?.autoMemoryExtraction ?: true
            )
            _statusBanner.value = if (res.isSuccess) {
                "Profile saved."
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Failed to save profile."
            }
        }
    }

    fun updateCompanionPreferences(showTimestamps: Boolean, autoMemoryExtraction: Boolean) {
        val current = (userProfileState.value as? UiState.Success)?.data ?: UserProfileDoc()
        viewModelScope.launch {
            val res = firestoreRepo.updateUserProfile(
                uid = currentUserId,
                name = current.name,
                info = current.info,
                preferences = current.preferences,
                appearance = current.appearance,
                locationOverride = current.locationOverride,
                showTimestamps = showTimestamps,
                autoMemoryExtraction = autoMemoryExtraction
            )
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to update settings."
            }
        }
    }
}
