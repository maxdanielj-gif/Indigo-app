package com.example.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.data.ThemeMode
import com.example.data.repository.IndigoAiRepository
import com.example.data.repository.IndigoFirestoreRepository
import com.example.firebase.authStateFlow
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.JournalScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.PersonasScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.UserProfileScreen
import com.example.ui.viewmodel.IndigoViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object ChatRoute

@Serializable
data object PersonasRoute

@Serializable
data object MemoryRoute

@Serializable
data object JournalRoute

@Serializable
data object HistoryRoute

@Serializable
data object UserProfileRoute

@Serializable
data object SettingsRoute

private data class PrimaryNavItem(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val primaryDestinations = listOf(
    PrimaryNavItem(
        route = ChatRoute,
        labelRes = R.string.nav_chat,
        selectedIcon = Icons.Filled.ChatBubble,
        unselectedIcon = Icons.Outlined.ChatBubbleOutline,
        testTag = "nav_chat"
    ),
    PrimaryNavItem(
        route = PersonasRoute,
        labelRes = R.string.nav_personas,
        selectedIcon = Icons.Filled.Face,
        unselectedIcon = Icons.Outlined.Face,
        testTag = "nav_personas"
    ),
    PrimaryNavItem(
        route = MemoryRoute,
        labelRes = R.string.nav_memory,
        selectedIcon = Icons.Filled.Psychology,
        unselectedIcon = Icons.Outlined.Psychology,
        testTag = "nav_memory"
    ),
    PrimaryNavItem(
        route = JournalRoute,
        labelRes = R.string.nav_journal,
        selectedIcon = Icons.Filled.AutoStories,
        unselectedIcon = Icons.Outlined.AutoStories,
        testTag = "nav_journal"
    ),
    PrimaryNavItem(
        route = HistoryRoute,
        labelRes = R.string.nav_history,
        selectedIcon = Icons.Filled.History,
        unselectedIcon = Icons.Outlined.History,
        testTag = "nav_history"
    )
)

@Composable
fun IndigoApp(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit
) {
    val authUser by remember { Firebase.auth.authStateFlow() }
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    if (authUser == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        val signedInUser = authUser!!
        key(signedInUser.uid) {
            AuthenticatedIndigoShell(
                user = signedInUser,
                themeMode = themeMode,
                onThemeModeChange = onThemeModeChange
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedIndigoShell(
    user: FirebaseUser,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit
) {
    val appContext = LocalContext.current.applicationContext
    val viewModel: IndigoViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                IndigoViewModel(
                    firestoreRepo = IndigoFirestoreRepository(appContext),
                    aiRepo = IndigoAiRepository(),
                    currentUserId = user.uid,
                    initialDisplayName = user.displayName
                )
            }
        }
    )

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val activePersona by viewModel.activePersona.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(statusBanner) {
        val message = statusBanner
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.clearStatusBanner()
        }
    }

    val isSecondaryScreen = currentDestination?.hasRoute<UserProfileRoute>() == true ||
        currentDestination?.hasRoute<SettingsRoute>() == true

    val topBarTitle = when {
        currentDestination?.hasRoute<PersonasRoute>() == true -> stringResource(R.string.personas_title)
        currentDestination?.hasRoute<MemoryRoute>() == true -> stringResource(R.string.memory_title)
        currentDestination?.hasRoute<JournalRoute>() == true -> stringResource(R.string.journal_title, activePersona.name)
        currentDestination?.hasRoute<HistoryRoute>() == true -> stringResource(R.string.history_title)
        currentDestination?.hasRoute<UserProfileRoute>() == true -> stringResource(R.string.profile_title)
        currentDestination?.hasRoute<SettingsRoute>() == true -> stringResource(R.string.settings_title)
        else -> activePersona.name.ifBlank { stringResource(R.string.app_name) }
    }

    val topBarSubtitle = if (
        currentDestination == null || currentDestination.hasRoute<ChatRoute>()
    ) {
        stringResource(R.string.app_name)
    } else {
        null
    }

    fun navigateToPrimary(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavRail && !isSecondaryScreen) {
                NavigationRail(
                    modifier = Modifier.fillMaxHeight(),
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                    primaryDestinations.forEach { item ->
                        val selected = currentDestination?.hasRoute(item.route::class) == true
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateToPrimary(item.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = stringResource(item.labelRes)
                                )
                            },
                            label = {
                                Text(
                                    text = stringResource(item.labelRes),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag(item.testTag)
                        )
                    }
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            titleContentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        navigationIcon = {
                            if (isSecondaryScreen) {
                                IconButton(
                                    onClick = { navController.popBackStack() },
                                    modifier = Modifier.testTag("top_bar_back_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Navigate back"
                                    )
                                }
                            }
                        },
                        title = {
                            Column {
                                Text(
                                    text = topBarTitle,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (topBarSubtitle != null) {
                                    Text(
                                        text = topBarSubtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        },
                        actions = {
                            if (!isSecondaryScreen) {
                                IconButton(
                                    onClick = {
                                        navController.navigate(UserProfileRoute) {
                                            launchSingleTop = true
                                        }
                                    },
                                    modifier = Modifier.testTag("nav_user_profile_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.AccountCircle,
                                        contentDescription = stringResource(R.string.nav_profile)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        navController.navigate(SettingsRoute) {
                                            launchSingleTop = true
                                        }
                                    },
                                    modifier = Modifier.testTag("nav_settings_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Settings,
                                        contentDescription = stringResource(R.string.nav_settings)
                                    )
                                }
                            }
                        }
                    )
                },
                bottomBar = {
                    if (!useNavRail && !isSecondaryScreen) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            primaryDestinations.forEach { item ->
                                val selected = currentDestination?.hasRoute(item.route::class) == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToPrimary(item.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = stringResource(item.labelRes)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(item.labelRes),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag(item.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = ChatRoute,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    composable<ChatRoute> {
                        ChatScreen(
                            viewModel = viewModel,
                            onShowMessage = { msg ->
                                scope.launch { snackbarHostState.showSnackbar(msg) }
                            }
                        )
                    }
                    composable<PersonasRoute> {
                        PersonasScreen(viewModel = viewModel)
                    }
                    composable<MemoryRoute> {
                        MemoryScreen(viewModel = viewModel)
                    }
                    composable<JournalRoute> {
                        JournalScreen(viewModel = viewModel)
                    }
                    composable<HistoryRoute> {
                        HistoryScreen(
                            viewModel = viewModel,
                            onOpenChat = { navigateToPrimary(ChatRoute) }
                        )
                    }
                    composable<UserProfileRoute> {
                        UserProfileScreen(viewModel = viewModel)
                    }
                    composable<SettingsRoute> {
                        SettingsScreen(
                            viewModel = viewModel,
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange
                        )
                    }
                }
            }
        }
    }
}
