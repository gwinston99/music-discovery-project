package com.musicdiscovery.app.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musicdiscovery.app.data.model.ArchiveRecording
import com.musicdiscovery.app.data.model.ArchiveTrack
import com.musicdiscovery.app.data.model.DiscogsCreditItem
import com.musicdiscovery.app.player.AudioPlaybackState
import com.musicdiscovery.app.ui.viewmodel.DiscoveryUiState
import com.musicdiscovery.app.ui.viewmodel.DiscoveryViewModel
import kotlinx.coroutines.launch
import java.util.Locale

private enum class DiscoveryTab(val title: String) {
    LINEAGE("Lineage"),
    CREDITS("Credits"),
    LIVE("Live")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoveryScreen(
    viewModel: DiscoveryViewModel,
    onNavigateBack: () -> Unit,
    onPivotToArtist: (String) -> Unit,
    onOpenPlaylistBuilder: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val playlistCount by viewModel.playlistTrackCount.collectAsStateWithLifecycle()

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun showAddedFeedback(added: Boolean, label: String) {
        scope.launch {
            snackbarHostState.showSnackbar(
                if (added) "Added \"$label\" to Playlist Builder"
                else "\"$label\" is already in Playlist Builder"
            )
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.primary,
                    actionIconContentColor = MaterialTheme.colorScheme.primary
                ),
                title = {
                    Text(
                        text = uiState.seedArtist,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::refresh) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh"
                        )
                    }
                    IconButton(onClick = onOpenPlaylistBuilder) {
                        BadgedBox(
                            badge = {
                                if (playlistCount > 0) {
                                    Badge { Text(playlistCount.toString()) }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = "Open Playlist Builder"
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (playbackState.currentTrack != null) {
                LiveMiniPlayerBar(
                    playbackState = playbackState,
                    onTogglePlayPause = viewModel::togglePlayPause,
                    onSeekTo = viewModel::seekTo,
                    onStop = viewModel::stopPlayback
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            PrimaryTabRow(
                selectedTabIndex = selectedTabIndex,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                DiscoveryTab.entries.forEachIndexed { index, tab ->
                    Tab(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        text = { Text(tab.title) }
                    )
                }
            }

            when (DiscoveryTab.entries[selectedTabIndex]) {
                DiscoveryTab.LINEAGE -> LineageTabContent(
                    uiState = uiState,
                    onPivotToArtist = onPivotToArtist,
                    onAddArtist = { artist ->
                        val added = viewModel.addLineageArtistToPlaylist(artist)
                        showAddedFeedback(added, artist)
                    }
                )

                DiscoveryTab.CREDITS -> CreditsTabContent(
                    uiState = uiState,
                    onAddCredit = { credit ->
                        val added = viewModel.addCreditToPlaylist(credit)
                        showAddedFeedback(added, credit.title)
                    }
                )

                DiscoveryTab.LIVE -> LiveTabContent(
                    uiState = uiState,
                    playbackState = playbackState,
                    onToggleTrack = viewModel::toggleTrackPlayback,
                    onAddLiveTrack = { track ->
                        val added = viewModel.addLiveTrackToPlaylist(track)
                        showAddedFeedback(added, track.title)
                    }
                )
            }
        }
    }
}

@Composable
private fun LineageTabContent(
    uiState: DiscoveryUiState,
    onPivotToArtist: (String) -> Unit,
    onAddArtist: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(title = "Musical Lineage", subtitle = "AllMusic Cloud Run")
            when {
                uiState.isLoadingAllMusic -> LoadingRow("Loading artist lineage...")
                uiState.allMusicError != null -> ErrorBanner(uiState.allMusicError)
                uiState.allMusic == null -> EmptyNote("No lineage data available.")
                else -> {
                    val allMusic = uiState.allMusic
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AllMusicCategoryCard(
                            title = "Similar To",
                            artists = allMusic.similarTo,
                            onPivot = onPivotToArtist,
                            onAdd = onAddArtist
                        )
                        AllMusicCategoryCard(
                            title = "Influenced By",
                            artists = allMusic.influencedBy,
                            onPivot = onPivotToArtist,
                            onAdd = onAddArtist
                        )
                        AllMusicCategoryCard(
                            title = "Followers",
                            artists = allMusic.followers,
                            onPivot = onPivotToArtist,
                            onAdd = onAddArtist
                        )
                        AllMusicCategoryCard(
                            title = "Associated With",
                            artists = allMusic.associatedWith,
                            onPivot = onPivotToArtist,
                            onAdd = onAddArtist
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AllMusicCategoryCard(
    title: String,
    artists: List<String>,
    onPivot: (String) -> Unit,
    onAdd: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            if (artists.isEmpty()) {
                Text(
                    text = "None listed on AllMusic",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    artists.forEach { artist ->
                        AssistChip(
                            onClick = { onPivot(artist) },
                            label = { Text(artist) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Add $artist to playlist",
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { onAdd(artist) }
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreditsTabContent(
    uiState: DiscoveryUiState,
    onAddCredit: (DiscogsCreditItem) -> Unit
) {
    var selectedTypeFilter by rememberSaveable { mutableStateOf("all") }
    val filters = listOf("all" to "All", "release" to "Releases", "master" to "Masters", "artist" to "Artists")

    val filteredCredits = remember(uiState.discogsCredits, selectedTypeFilter) {
        if (selectedTypeFilter == "all") {
            uiState.discogsCredits
        } else {
            uiState.discogsCredits.filter { it.type.equals(selectedTypeFilter, ignoreCase = true) }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(title = "Discogs Credits & Releases", subtitle = "Discogs Database")
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                filters.forEach { (key, label) ->
                    FilterChip(
                        selected = selectedTypeFilter == key,
                        onClick = { selectedTypeFilter = key },
                        label = { Text(label) }
                    )
                }
            }
        }

        when {
            uiState.isLoadingDiscogs -> item { LoadingRow("Searching Discogs database...") }
            uiState.discogsError != null -> item { ErrorBanner(uiState.discogsError) }
            filteredCredits.isEmpty() -> item { EmptyNote("No Discogs credits found for this filter.") }
            else -> {
                items(filteredCredits, key = { "${it.type}_${it.id}" }) { credit ->
                    DiscogsCreditCard(credit = credit, onAdd = { onAddCredit(credit) })
                }
            }
        }
    }
}

@Composable
private fun DiscogsCreditCard(
    credit: DiscogsCreditItem,
    onAdd: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = credit.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium
                )
                val metaParts = buildList {
                    add(credit.type.replaceFirstChar { it.uppercase() })
                    credit.year?.let { add(it) }
                    credit.country?.let { add(it) }
                }
                Text(
                    text = metaParts.joinToString(" • "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                if (credit.labels.isNotEmpty() || credit.formats.isNotEmpty()) {
                    val details = buildList {
                        if (credit.labels.isNotEmpty()) add("Label: ${credit.labels.joinToString(", ")}")
                        if (credit.formats.isNotEmpty()) add("Format: ${credit.formats.take(3).joinToString(", ")}")
                    }.joinToString(" | ")
                    Text(
                        text = details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (credit.styles.isNotEmpty() || credit.genres.isNotEmpty()) {
                    val genreText = (credit.genres + credit.styles).distinct().take(4).joinToString(", ")
                    Text(
                        text = genreText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            IconButton(onClick = onAdd) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Add to playlist"
                )
            }
        }
    }
}

@Composable
private fun LiveTabContent(
    uiState: DiscoveryUiState,
    playbackState: AudioPlaybackState,
    onToggleTrack: (ArchiveTrack) -> Unit,
    onAddLiveTrack: (ArchiveTrack) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(title = "Live Recordings", subtitle = "Internet Archive (etree)")
        }

        if (playbackState.errorMessage != null) {
            item {
                ErrorBanner(playbackState.errorMessage)
            }
        }

        when {
            uiState.isLoadingArchive -> item {
                LoadingRow("Searching Archive.org for playable MP3 live recordings...")
            }
            uiState.archiveError != null -> item { ErrorBanner(uiState.archiveError) }
            uiState.archiveRecordings.isEmpty() -> item {
                EmptyNote("No playable MP3 live recordings were found on Archive.org for this artist.")
            }
            else -> {
                items(uiState.archiveRecordings, key = { it.identifier }) { recording ->
                    ArchiveRecordingCard(
                        recording = recording,
                        playbackState = playbackState,
                        onToggleTrack = onToggleTrack,
                        onAddLiveTrack = onAddLiveTrack
                    )
                }
            }
        }
    }
}

@Composable
private fun ArchiveRecordingCard(
    recording: ArchiveRecording,
    playbackState: AudioPlaybackState,
    onToggleTrack: (ArchiveTrack) -> Unit,
    onAddLiveTrack: (ArchiveTrack) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = recording.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            val subInfo = listOfNotNull(recording.date, recording.venue).joinToString(" • ")
            if (subInfo.isNotBlank()) {
                Text(
                    text = subInfo,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider()

            recording.tracks.forEach { track ->
                val isCurrent = playbackState.currentTrack?.streamUrl == track.streamUrl
                val isPlayingThis = isCurrent && playbackState.isPlaying
                val isBufferingThis = isCurrent && playbackState.isBuffering

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { onToggleTrack(track) }) {
                        when {
                            isBufferingThis -> CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                            isPlayingThis -> Icon(
                                imageVector = Icons.Default.Pause,
                                contentDescription = "Pause ${track.title}",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            else -> Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Play ${track.title}",
                                tint = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        track.length?.let { length ->
                            Text(
                                text = length,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(onClick = { onAddLiveTrack(track) }) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add ${track.title} to playlist"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveMiniPlayerBar(
    playbackState: AudioPlaybackState,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onStop: () -> Unit
) {
    val track = playbackState.currentTrack ?: return
    val duration = playbackState.durationMs.coerceAtLeast(1L)
    val progress = (playbackState.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${track.artist} • ${formatTime(playbackState.positionMs)} / ${formatTime(playbackState.durationMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = onTogglePlayPause) {
                    if (playbackState.isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = if (playbackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (playbackState.isPlaying) "Pause" else "Play"
                        )
                    }
                }

                IconButton(onClick = onStop) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Stop playback"
                    )
                }
            }

            if (playbackState.durationMs > 0L) {
                Slider(
                    value = progress,
                    onValueChange = { fraction ->
                        onSeekTo((fraction * playbackState.durationMs).toLong())
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LoadingRow(message: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ErrorBanner(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Composable
private fun EmptyNote(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}
