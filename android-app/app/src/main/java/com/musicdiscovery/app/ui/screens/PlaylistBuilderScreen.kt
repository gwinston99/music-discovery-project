package com.musicdiscovery.app.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musicdiscovery.app.auth.YouTubeAuthManager
import com.musicdiscovery.app.data.model.PlaylistMood
import com.musicdiscovery.app.data.model.PlaylistPrivacy
import com.musicdiscovery.app.data.model.PlaylistTrackCandidate
import com.musicdiscovery.app.data.model.RecordingSetting
import com.musicdiscovery.app.data.model.TrackDepth
import com.musicdiscovery.app.data.model.TrackSource
import com.musicdiscovery.app.data.model.VocalPreference
import com.musicdiscovery.app.ui.viewmodel.PlaylistBuilderViewModel
import kotlin.math.roundToInt

private val TrackCountPresets = listOf(10, 15, 20, 30, 50)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaylistBuilderScreen(
    viewModel: PlaylistBuilderViewModel,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val options = uiState.options

    val selectedTracks = tracks.filter { it.isSelected }
    val selectedCount = selectedTracks.size
    val hasSeedSource = options.includeSeedArtist && uiState.seedArtist.isNotBlank()
    val hasDynamicArtistPool = hasSeedSource ||
        selectedTracks.any { it.source == TrackSource.LINEAGE && it.youtubeVideoId.isNullOrBlank() }
    val canSave = !uiState.isSaving && (selectedCount > 0 || hasSeedSource)
    val buttonTrackCount = if (hasDynamicArtistPool) {
        options.targetTrackCount
    } else {
        minOf(selectedCount, options.targetTrackCount)
    }

    val context = LocalContext.current
    val activity = context.findActivity()

    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (activity == null) {
            viewModel.setError("Unable to access host Activity for Google OAuth.")
            return@rememberLauncherForActivityResult
        }
        if (result.resultCode != Activity.RESULT_OK && result.data == null) {
            viewModel.setError("Google OAuth authorization was cancelled (resultCode=${result.resultCode}).")
            return@rememberLauncherForActivityResult
        }

        YouTubeAuthManager.extractTokenFromConsentResult(
            activity = activity,
            data = result.data,
            onAccessToken = { accessToken ->
                viewModel.savePlaylistWithAccessToken(accessToken) { created ->
                    openYouTubeMusicPlaylist(context, created.youtubeMusicUrl)
                }
            },
            onError = { error -> viewModel.setError(error) }
        )
    }

    fun startSaveToYouTubeMusic() {
        if (activity == null) {
            viewModel.setError("Unable to start Google OAuth without an Activity.")
            return
        }
        viewModel.setProgress("Requesting Google OAuth authorization...")
        YouTubeAuthManager.requestYouTubeAuthorization(
            activity = activity,
            onAccessToken = { accessToken ->
                viewModel.savePlaylistWithAccessToken(accessToken) { created ->
                    openYouTubeMusicPlaylist(context, created.youtubeMusicUrl)
                }
            },
            onNeedsUserConsent = { pendingIntent ->
                val request = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                consentLauncher.launch(request)
            },
            onError = { error ->
                viewModel.setError(error)
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.primary
                ),
                title = {
                    Text(
                        text = "Playlist Builder",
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
                }
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 4.dp,
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (uiState.errorMessage != null) {
                        Text(
                            text = uiState.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (uiState.progressMessage != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = uiState.progressMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Button(
                        onClick = ::startSaveToYouTubeMusic,
                        enabled = canSave,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (uiState.isSaving) {
                                "Saving to YouTube Music..."
                            } else {
                                "Save to YouTube Music ($buttonTrackCount tracks)"
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Success Banner
            uiState.createdPlaylist?.let { created ->
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = "Playlist created on YouTube Music!",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                            Text(
                                text = "\"${created.title}\" • ${created.addedTrackCount} track(s) added" +
                                    if (created.skippedTracks.isNotEmpty()) {
                                        " (${created.skippedTracks.size} skipped)"
                                    } else {
                                        ""
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            OutlinedButton(
                                onClick = { openYouTubeMusicPlaylist(context, created.youtubeMusicUrl) }
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Open in YouTube Music")
                            }
                        }
                    }
                }
            }

            // Error Banner
            uiState.errorMessage?.let { error ->
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            // Playlist Details Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Playlist Details",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        OutlinedTextField(
                            value = uiState.playlistTitle,
                            onValueChange = viewModel::onTitleChange,
                            label = { Text("Playlist Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = uiState.playlistDescription,
                            onValueChange = viewModel::onDescriptionChange,
                            label = { Text("Description") },
                            maxLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PlaylistPrivacy.entries.forEach { option ->
                                FilterChip(
                                    selected = uiState.privacy == option,
                                    onClick = { viewModel.onPrivacyChange(option) },
                                    label = { Text(option.label) }
                                )
                            }
                        }
                    }
                }
            }

            // Playlist Curation Preferences Card (all 6 controls)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Playlist Preferences",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        // 1. Include Seed Artist toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Include seed artist",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium
                                )
                                val seedHint = if (uiState.seedArtist.isNotBlank()) {
                                    if (options.includeSeedArtist) {
                                        "Include tracks by ${uiState.seedArtist}"
                                    } else {
                                        "Exclude ${uiState.seedArtist} (related artists only)"
                                    }
                                } else {
                                    "Include tracks from the initial seed artist"
                                }
                                Text(
                                    text = seedHint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = options.includeSeedArtist,
                                onCheckedChange = viewModel::onIncludeSeedArtistChange
                            )
                        }

                        HorizontalDivider()

                        // 2. Total Playlist Track Count
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Number of tracks",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "${options.targetTrackCount} tracks",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Slider(
                                value = options.targetTrackCount.toFloat(),
                                onValueChange = { viewModel.onTargetTrackCountChange(it.roundToInt()) },
                                valueRange = 5f..50f,
                                steps = 44
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                TrackCountPresets.forEach { preset ->
                                    FilterChip(
                                        selected = options.targetTrackCount == preset,
                                        onClick = { viewModel.onTargetTrackCountChange(preset) },
                                        label = { Text("$preset") }
                                    )
                                }
                            }
                        }

                        HorizontalDivider()

                        // 3. Popular vs Deep Tracks
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Track selection",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TrackDepth.entries.forEach { depth ->
                                    FilterChip(
                                        selected = options.trackDepth == depth,
                                        onClick = { viewModel.onTrackDepthChange(depth) },
                                        label = { Text(depth.label) }
                                    )
                                }
                            }
                        }

                        // 4. Mood (High Energy, Chill, Focus, Party)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Mood",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = options.mood?.label ?: "Any (optional)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                PlaylistMood.entries.forEach { mood ->
                                    FilterChip(
                                        selected = options.mood == mood,
                                        onClick = { viewModel.onMoodChange(mood) },
                                        label = { Text(mood.label) }
                                    )
                                }
                            }
                        }

                        // 5. Vocals vs Instrumental Only
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Vocals",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                VocalPreference.entries.forEach { vocal ->
                                    FilterChip(
                                        selected = options.vocalPreference == vocal,
                                        onClick = { viewModel.onVocalPreferenceChange(vocal) },
                                        label = { Text(vocal.label) }
                                    )
                                }
                            }
                        }

                        // 6. Studio vs Live
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Recording type",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RecordingSetting.entries.forEach { setting ->
                                    FilterChip(
                                        selected = options.recordingSetting == setting,
                                        onClick = { viewModel.onRecordingSettingChange(setting) },
                                        label = { Text(setting.label) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Manual Track Entry Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Add a Custom Track",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = uiState.customArtistInput,
                                onValueChange = viewModel::onCustomArtistChange,
                                label = { Text("Artist") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = uiState.customTrackInput,
                                onValueChange = viewModel::onCustomTrackChange,
                                label = { Text("Track title") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedButton(
                            onClick = viewModel::addCustomTrack,
                            enabled = uiState.customTrackInput.isNotBlank(),
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add Track")
                        }
                    }
                }
            }

            // Track / Artist Selection Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Selected Artists & Tracks ($selectedCount / ${tracks.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (tracks.isNotEmpty()) {
                        val allSelected = selectedCount == tracks.size
                        TextButton(onClick = { viewModel.setAllSelected(!allSelected) }) {
                            Text(if (allSelected) "Deselect all" else "Select all")
                        }
                    }
                }
            }

            if (tracks.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        )
                    ) {
                        val emptyText = if (hasSeedSource) {
                            "No additional artists queued yet. Tap 'Save to YouTube Music' to build a ${options.targetTrackCount}-track ${uiState.seedArtist} playlist, or tap + next to related artists on the Discovery screen."
                        } else {
                            "No artists or tracks queued yet. Tap + next to artists, Discogs releases, or live Archive.org tracks on the Discovery screen, or enable 'Include seed artist' above."
                        }
                        Text(
                            text = emptyText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(tracks, key = { it.id }) { track ->
                    PlaylistTrackRow(
                        track = track,
                        onToggle = { viewModel.toggleTrackSelection(track.id) },
                        onRemove = { viewModel.removeTrack(track.id) }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun PlaylistTrackRow(
    track: PlaylistTrackCandidate,
    onToggle: () -> Unit,
    onRemove: () -> Unit
) {
    val isArtistBucket = track.source == TrackSource.LINEAGE && track.youtubeVideoId == null
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = track.isSelected,
                onCheckedChange = { onToggle() }
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    text = if (isArtistBucket) track.artist else track.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isArtistBucket) {
                        "${track.source.label} artist"
                    } else {
                        "${track.artist} • ${track.source.label}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Remove track",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun openYouTubeMusicPlaylist(context: Context, playlistUrl: String) {
    val uri = Uri.parse(playlistUrl)
    val ytMusicIntent = Intent(Intent.ACTION_VIEW, uri).apply {
        setPackage("com.google.android.apps.youtube.music")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    try {
        context.startActivity(ytMusicIntent)
    } catch (_: ActivityNotFoundException) {
        val fallbackIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallbackIntent) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
