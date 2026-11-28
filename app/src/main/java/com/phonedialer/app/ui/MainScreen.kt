package com.phonedialer.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import com.phonedialer.app.data.preferences.RecordingPreferences
import com.phonedialer.app.ui.components.DialpadSheetContent
import com.phonedialer.app.ui.screens.ContactsScreen
import com.phonedialer.app.ui.screens.FavoritesScreen
import com.phonedialer.app.ui.screens.RecentsScreen
import com.phonedialer.app.ui.screens.RecordingsScreen
import com.phonedialer.app.ui.screens.SettingsScreen

private enum class AppDestination {
    HOME,
    RECORDINGS,
    SETTINGS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: DialerViewModel,
    initialDialNumber: String?,
    onPlaceCall: (String) -> Unit,
    onRequestDefaultDialer: () -> Unit
) {
    val contacts by viewModel.contacts.collectAsState()
    val recentCalls by viewModel.recentCalls.collectAsState()
    val recordings by viewModel.recordings.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val isDefaultDialer by viewModel.isDefaultDialer.collectAsState()
    val hasMicPermission by viewModel.hasRecordAudioPermission.collectAsState()
    val autoRecordMode by viewModel.recordingPrefs.autoRecordMode.collectAsState()
    val audioSource by viewModel.recordingPrefs.audioSource.collectAsState()
    val selectedNumbers by viewModel.recordingPrefs.selectedNumbers.collectAsState()
    val isTestRecording by viewModel.isTestRecording.collectAsState()
    val testDiagnostics by viewModel.testDiagnostics.collectAsState()
    val testError by viewModel.testError.collectAsState()

    var destination by rememberSaveable { mutableStateOf(AppDestination.HOME) }
    var selectedTab by rememberSaveable { mutableIntStateOf(1) } // Default to Recents like Google Dialer
    var showDialpad by rememberSaveable { mutableStateOf(!initialDialNumber.isNullOrBlank()) }
    var dialedNumber by rememberSaveable { mutableStateOf(initialDialNumber.orEmpty()) }
    var menuExpanded by remember { mutableStateOf(false) }

    when (destination) {
        AppDestination.RECORDINGS -> {
            RecordingsScreen(
                recordings = recordings,
                isTestRecording = isTestRecording,
                testDiagnostics = testDiagnostics,
                testError = testError,
                onRunMicTest = { viewModel.runMicTestRecording() },
                onBack = { destination = AppDestination.HOME },
                onDelete = { viewModel.deleteRecording(it) },
                onRename = { file, newName -> viewModel.renameRecording(file, newName) }
            )
            return
        }
        AppDestination.SETTINGS -> {
            SettingsScreen(
                isDefaultDialer = isDefaultDialer,
                hasMicPermission = hasMicPermission,
                recordingsPath = viewModel.recordingsPath,
                autoRecordMode = autoRecordMode,
                audioSource = audioSource,
                selectedNumbers = selectedNumbers,
                contacts = contacts,
                onBack = { destination = AppDestination.HOME },
                onRequestDefaultDialer = onRequestDefaultDialer,
                onAutoRecordModeChange = { viewModel.setAutoRecordMode(it) },
                onAudioSourceChange = { viewModel.setAudioSource(it) },
                onToggleSelectedContact = { viewModel.toggleSelectedContactForRecording(it) }
            )
            return
        }
        AppDestination.HOME -> Unit
    }

    val filteredContacts = remember(contacts, searchQuery) {
        if (searchQuery.isBlank()) contacts
        else contacts.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
                it.phoneNumber.contains(searchQuery, ignoreCase = true)
        }
    }

    val filteredFavorites = remember(filteredContacts) {
        filteredContacts.filter { it.isStarred }
    }

    // Derive frequent contacts from call history (excluding already-starred contacts)
    val frequentContacts = remember(recentCalls, filteredContacts) {
        val countByNorm = recentCalls
            .map { RecordingPreferences.normalizePhone(it.number) }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()

        filteredContacts
            .filter { !it.isStarred }
            .mapNotNull { contact ->
                val hits = countByNorm[contact.normalizedNumber] ?: 0
                if (hits > 0) contact to hits else null
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .take(8)
    }

    val filteredRecents = remember(recentCalls, searchQuery) {
        if (searchQuery.isBlank()) recentCalls
        else recentCalls.filter {
            it.displayName.contains(searchQuery, ignoreCase = true) ||
                it.number.contains(searchQuery, ignoreCase = true)
        }
    }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                // Google Pixel Dialer Pill Search Bar
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Search contacts",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { viewModel.updateSearchQuery(it) },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            Box {
                                IconButton(onClick = { menuExpanded = true }) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "More options",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Call recordings") },
                                        leadingIcon = { Icon(Icons.Default.GraphicEq, contentDescription = null) },
                                        onClick = {
                                            menuExpanded = false
                                            viewModel.refreshRecordings()
                                            destination = AppDestination.RECORDINGS
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Settings") },
                                        leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                        onClick = {
                                            menuExpanded = false
                                            destination = AppDestination.SETTINGS
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Default Dialer Banner
                if (!isDefaultDialer) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Set as Default Phone App for full call screen & recording",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRequestDefaultDialer) {
                                Text("Set default")
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = {
                        Icon(
                            imageVector = if (selectedTab == 0) Icons.Default.Star else Icons.Outlined.StarOutline,
                            contentDescription = "Favorites"
                        )
                    },
                    label = { Text("Favorites") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = {
                        Icon(
                            imageVector = if (selectedTab == 1) Icons.Default.History else Icons.Outlined.History,
                            contentDescription = "Recents"
                        )
                    },
                    label = { Text("Recents") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = {
                        Icon(
                            imageVector = if (selectedTab == 2) Icons.Default.Contacts else Icons.Outlined.Contacts,
                            contentDescription = "Contacts"
                        )
                    },
                    label = { Text("Contacts") }
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showDialpad = true },
                shape = RoundedCornerShape(18.dp),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Icon(
                    imageVector = Icons.Default.Dialpad,
                    contentDescription = "Open keypad"
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> FavoritesScreen(
                    favorites = filteredFavorites,
                    frequents = frequentContacts,
                    onCallContact = onPlaceCall
                )
                1 -> RecentsScreen(
                    recentCalls = filteredRecents,
                    recordings = recordings,
                    onCallNumber = onPlaceCall,
                    onDeleteEntry = { viewModel.deleteCallLog(it) },
                    onOpenRecordings = {
                        viewModel.refreshRecordings()
                        destination = AppDestination.RECORDINGS
                    }
                )
                2 -> ContactsScreen(
                    contacts = filteredContacts,
                    onCallContact = onPlaceCall,
                    onToggleFavorite = { viewModel.toggleFavorite(it) }
                )
            }
        }
    }

    if (showDialpad) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showDialpad = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            DialpadSheetContent(
                dialedNumber = dialedNumber,
                contacts = contacts,
                onNumberChange = { dialedNumber = it },
                onCallClick = { number ->
                    showDialpad = false
                    dialedNumber = ""
                    onPlaceCall(number)
                }
            )
        }
    }
}
