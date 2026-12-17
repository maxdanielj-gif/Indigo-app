package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.UiState
import com.example.ui.viewmodel.IndigoViewModel

@Composable
fun UserProfileScreen(
    viewModel: IndigoViewModel,
    modifier: Modifier = Modifier
) {
    val profileUi by viewModel.userProfileState.collectAsStateWithLifecycle()

    var name by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var preferences by remember { mutableStateOf("") }
    var appearance by remember { mutableStateOf("") }
    var locationOverride by remember { mutableStateOf("") }
    var hydrated by remember { mutableStateOf(false) }

    LaunchedEffect(profileUi) {
        val doc = (profileUi as? UiState.Success)?.data
        if (doc != null && !hydrated) {
            name = doc.name
            info = doc.info
            preferences = doc.preferences
            appearance = doc.appearance
            locationOverride = doc.locationOverride
            hydrated = true
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        when (val ui = profileUi) {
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
                Column(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Personal Context",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Everything you share here helps your companions understand your name, background, and communication preferences across all chats.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(120) },
                        label = { Text("Your Name") },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Person, contentDescription = null)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_name_input")
                    )

                    OutlinedTextField(
                        value = info,
                        onValueChange = { info = it.take(2000) },
                        label = { Text("About You") },
                        placeholder = { Text("Interests, work, goals, or background details…") },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_info_input")
                    )

                    OutlinedTextField(
                        value = preferences,
                        onValueChange = { preferences = it.take(2000) },
                        label = { Text("Communication Preferences") },
                        placeholder = { Text("e.g., Keep responses concise, ask thoughtful follow-up questions…") },
                        minLines = 3,
                        maxLines = 5,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_preferences_input")
                    )

                    OutlinedTextField(
                        value = appearance,
                        onValueChange = { appearance = it.take(1000) },
                        label = { Text("Style & Persona Notes (Optional)") },
                        placeholder = { Text("Optional personal style or creative context…") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_appearance_input")
                    )

                    OutlinedTextField(
                        value = locationOverride,
                        onValueChange = { locationOverride = it.take(200) },
                        label = { Text("City or Timezone Context (Optional)") },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.LocationOn, contentDescription = null)
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_location_input")
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Button(
                        onClick = {
                            viewModel.updateUserProfile(
                                name = name.trim().ifBlank { "Friend" },
                                info = info.trim(),
                                preferences = preferences.trim(),
                                appearance = appearance.trim(),
                                locationOverride = locationOverride.trim()
                            )
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("profile_save_button")
                    ) {
                        Text(stringResource(R.string.profile_save))
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}
