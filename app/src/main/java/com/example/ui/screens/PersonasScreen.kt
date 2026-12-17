package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.AiPersonaDoc
import com.example.data.model.UiState
import com.example.ui.viewmodel.IndigoViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonasScreen(
    viewModel: IndigoViewModel,
    modifier: Modifier = Modifier
) {
    val personasUi by viewModel.personasState.collectAsStateWithLifecycle()
    val activePersona by viewModel.activePersona.collectAsStateWithLifecycle()

    var editingPersona by remember { mutableStateOf<AiPersonaDoc?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var personaPendingDelete by remember { mutableStateOf<AiPersonaDoc?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        when (val ui = personasUi) {
            is UiState.Loading -> {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }

            is UiState.Error -> {
                Text(
                    text = ui.message,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                )
            }

            is UiState.Success -> {
                val personas = ui.data
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(key = "header") {
                        Text(
                            text = stringResource(R.string.personas_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Switch between companions or tailor personality, tone, and Gemini model settings.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    items(personas, key = { it.id }) { persona ->
                        val isActive = persona.id == activePersona.id
                        PersonaCard(
                            persona = persona,
                            isActive = isActive,
                            canDelete = personas.size > 1,
                            onActivate = { viewModel.switchPersona(persona.id) },
                            onEdit = {
                                isCreatingNew = false
                                editingPersona = persona
                            },
                            onDelete = { personaPendingDelete = persona }
                        )
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = {
                isCreatingNew = true
                editingPersona = AiPersonaDoc(
                    id = "",
                    name = "",
                    personality = "Warm, creative, and insightful.",
                    backstory = "",
                    speakingStyle = "Clear and friendly."
                )
            },
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text(stringResource(R.string.personas_create_new)) },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("personas_create_fab")
        )
    }

    editingPersona?.let { initial ->
        ModalBottomSheet(
            onDismissRequest = { editingPersona = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            PersonaEditorSheetContent(
                initial = initial,
                isNew = isCreatingNew,
                onSave = { updated ->
                    viewModel.savePersona(updated, isCreatingNew) {
                        editingPersona = null
                    }
                },
                onCancel = { editingPersona = null }
            )
        }
    }

    personaPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { personaPendingDelete = null },
            title = { Text("Delete ${target.name}?") },
            text = { Text("This removes the persona profile. Conversations can still be reviewed in History.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deletePersona(target.id)
                        personaPendingDelete = null
                    }
                ) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { personaPendingDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun PersonaCard(
    persona: AiPersonaDoc,
    isActive: Boolean,
    canDelete: Boolean,
    onActivate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isActive) 3.dp else 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("persona_card_${persona.id}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Psychology,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = persona.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${persona.responseTone.replaceFirstChar { it.uppercase() }} • ${persona.modelName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (isActive) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.personas_active_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            }

            if (persona.personality.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = persona.personality,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (!isActive) {
                    OutlinedButton(
                        onClick = onActivate,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("persona_switch_${persona.id}")
                    ) {
                        Text(stringResource(R.string.personas_switch))
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.testTag("persona_edit_${persona.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.action_edit),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (canDelete) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("persona_delete_${persona.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = stringResource(R.string.personas_delete),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonaEditorSheetContent(
    initial: AiPersonaDoc,
    isNew: Boolean,
    onSave: (AiPersonaDoc) -> Unit,
    onCancel: () -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial.name) }
    var personality by remember(initial) { mutableStateOf(initial.personality) }
    var backstory by remember(initial) { mutableStateOf(initial.backstory) }
    var speakingStyle by remember(initial) { mutableStateOf(initial.speakingStyle) }
    var goals by remember(initial) { mutableStateOf(initial.goals) }
    var coreValues by remember(initial) { mutableStateOf(initial.coreValues) }
    var likes by remember(initial) { mutableStateOf(initial.likes) }
    var dislikes by remember(initial) { mutableStateOf(initial.dislikes) }
    var responseTone by remember(initial) { mutableStateOf(initial.responseTone) }
    var responseLength by remember(initial) { mutableStateOf(initial.responseLength) }
    var modelName by remember(initial) { mutableStateOf(initial.modelName) }
    var temperature by remember(initial) { mutableFloatStateOf(initial.temperature.toFloat()) }
    var knowsItsAi by remember(initial) { mutableStateOf(initial.knowsItsAi) }
    var timeAwareness by remember(initial) { mutableStateOf(initial.timeAwareness) }
    var autoReadMessages by remember(initial) { mutableStateOf(initial.autoReadMessages) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = if (isNew) stringResource(R.string.personas_create_new) else "Edit ${initial.name}",
            style = MaterialTheme.typography.titleLarge
        )

        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(80) },
            label = { Text("Companion Name") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("persona_name_input")
        )

        OutlinedTextField(
            value = personality,
            onValueChange = { personality = it.take(2000) },
            label = { Text("Personality") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = backstory,
            onValueChange = { backstory = it.take(3000) },
            label = { Text("Backstory") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = speakingStyle,
            onValueChange = { speakingStyle = it.take(1000) },
            label = { Text("Speaking Style") },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = goals,
            onValueChange = { goals = it.take(1000) },
            label = { Text("Goals") },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = coreValues,
            onValueChange = { coreValues = it.take(1000) },
            label = { Text("Core Values") },
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = likes,
                onValueChange = { likes = it.take(1000) },
                label = { Text("Likes") },
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = dislikes,
                onValueChange = { dislikes = it.take(1000) },
                label = { Text("Dislikes") },
                modifier = Modifier.weight(1f)
            )
        }

        Text("Tone", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("friendly", "formal", "humorous", "serious").forEach { tone ->
                FilterChip(
                    selected = responseTone == tone,
                    onClick = { responseTone = tone },
                    label = { Text(tone.replaceFirstChar { it.uppercase() }) }
                )
            }
        }

        Text("Response Length", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("short", "medium", "long").forEach { len ->
                FilterChip(
                    selected = responseLength == len,
                    onClick = { responseLength = len },
                    label = { Text(len.replaceFirstChar { it.uppercase() }) }
                )
            }
        }

        Text("Gemini Model (Free-Tier Friendly)", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "gemini-4-hydrogen" to "Gemini 4 Hydrogen",
                "gemini-3.5-flash-lite" to "3.5 Flash-Lite",
                "gemini-3.8-flash" to "3.8 Flash"
            ).forEach { (id, label) ->
                FilterChip(
                    selected = modelName == id,
                    onClick = { modelName = id },
                    label = { Text(label) }
                )
            }
        }

        Column {
            Text(
                text = String.format(Locale.US, "Creativity (Temperature): %.1f", temperature),
                style = MaterialTheme.typography.titleSmall
            )
            Slider(
                value = temperature,
                onValueChange = { temperature = it },
                valueRange = 0f..1.5f
            )
        }

        ToggleRow("Self-aware AI identity", knowsItsAi) { knowsItsAi = it }
        ToggleRow("Share current date & time", timeAwareness) { timeAwareness = it }
        ToggleRow("Auto-read replies aloud", autoReadMessages) { autoReadMessages = it }

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 24.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
            Button(
                onClick = {
                    val safeName = name.trim().ifBlank { "Indigo" }
                    onSave(
                        initial.copy(
                            name = safeName,
                            personality = personality,
                            backstory = backstory,
                            speakingStyle = speakingStyle,
                            goals = goals,
                            coreValues = coreValues,
                            likes = likes,
                            dislikes = dislikes,
                            responseTone = responseTone,
                            responseLength = responseLength,
                            modelName = modelName,
                            temperature = temperature.toDouble(),
                            knowsItsAi = knowsItsAi,
                            timeAwareness = timeAwareness,
                            autoReadMessages = autoReadMessages
                        )
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("persona_save_button")
            ) {
                Text(stringResource(R.string.personas_save))
            }
        }
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
