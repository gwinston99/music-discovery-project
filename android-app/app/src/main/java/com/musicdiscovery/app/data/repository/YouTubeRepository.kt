package com.musicdiscovery.app.data.repository

import com.musicdiscovery.app.data.model.CreatedPlaylistResult
import com.musicdiscovery.app.data.model.PlaylistGenerationOptions
import com.musicdiscovery.app.data.model.PlaylistMood
import com.musicdiscovery.app.data.model.PlaylistPrivacy
import com.musicdiscovery.app.data.model.PlaylistTrackCandidate
import com.musicdiscovery.app.data.model.RecordingSetting
import com.musicdiscovery.app.data.model.TrackDepth
import com.musicdiscovery.app.data.model.TrackSource
import com.musicdiscovery.app.data.model.VocalPreference
import com.musicdiscovery.app.data.remote.AddYouTubePlaylistItemRequest
import com.musicdiscovery.app.data.remote.AllMusicApi
import com.musicdiscovery.app.data.remote.CreateYouTubePlaylistRequest
import com.musicdiscovery.app.data.remote.CuratePlaylistRequestDto
import com.musicdiscovery.app.data.remote.NetworkModule
import com.musicdiscovery.app.data.remote.YouTubeApi
import com.musicdiscovery.app.data.remote.YouTubePlaylistItemSnippetRequest
import com.musicdiscovery.app.data.remote.YouTubePlaylistSnippetRequest
import com.musicdiscovery.app.data.remote.YouTubePlaylistStatusRequest
import com.musicdiscovery.app.data.remote.YouTubeResourceId
import com.musicdiscovery.app.data.remote.YouTubeSearchItemDto

class YouTubeRepository(
    private val youTubeApi: YouTubeApi,
    private val allMusicApi: AllMusicApi
) {
    private data class TrackSearchJob(
        val label: String,
        val searchQuery: String,
        val youtubeVideoId: String? = null
    )

    suspend fun createPlaylistWithTracks(
        accessToken: String,
        title: String,
        description: String,
        privacy: PlaylistPrivacy,
        seedArtist: String,
        tracks: List<PlaylistTrackCandidate>,
        options: PlaylistGenerationOptions,
        onProgress: (String) -> Unit = {}
    ): CreatedPlaylistResult {
        val bearer = "Bearer $accessToken"
        val totalTarget = options.targetTrackCount.coerceIn(1, 50)
        val cleanSeed = seedArtist.trim()

        // 1. Specific tracks explicitly queued (Credits, Live, Custom, or pre-resolved videoIds)
        val specificTracks = tracks
            .filter { it.source != TrackSource.LINEAGE || !it.youtubeVideoId.isNullOrBlank() }
            .filter { candidate ->
                options.includeSeedArtist ||
                    cleanSeed.isEmpty() ||
                    !candidate.artist.equals(cleanSeed, ignoreCase = true)
            }
            .take(totalTarget)

        // 2. Artist pool for dynamic curation (Lineage artists + optional seed artist)
        val lineageArtists = tracks
            .filter { it.source == TrackSource.LINEAGE && it.youtubeVideoId.isNullOrBlank() }
            .map { it.artist.trim() }
            .filter { it.isNotEmpty() }

        val artistPool = buildList {
            if (options.includeSeedArtist && cleanSeed.isNotEmpty()) {
                add(cleanSeed)
            }
            lineageArtists.forEach { artist ->
                if (options.includeSeedArtist || cleanSeed.isEmpty() || !artist.equals(cleanSeed, ignoreCase = true)) {
                    add(artist)
                }
            }
        }.distinctBy { it.lowercase() }

        val remainingSlots = (totalTarget - specificTracks.size).coerceAtLeast(0)

        // 3. Curate exact tracks matching all 6 preferences via Cloud Run /curate (Gemini), with fallback
        val curatedJobs = mutableListOf<TrackSearchJob>()
        if (remainingSlots > 0 && artistPool.isNotEmpty() && NetworkModule.isAllMusicConfigured()) {
            onProgress("Curating $remainingSlots matching tracks...")
            val curated = runCatching {
                allMusicApi.curatePlaylist(
                    CuratePlaylistRequestDto(
                        seedArtist = cleanSeed,
                        artists = artistPool,
                        includeSeedArtist = options.includeSeedArtist,
                        targetTrackCount = remainingSlots,
                        trackDepth = options.trackDepth.apiValue,
                        mood = options.mood?.apiValue,
                        vocalPreference = options.vocalPreference.apiValue,
                        recordingSetting = options.recordingSetting.apiValue
                    )
                ).tracks
            }.getOrDefault(emptyList())

            curated
                .filter { it.artist.isNotBlank() && it.title.isNotBlank() }
                .filter { item ->
                    options.includeSeedArtist ||
                        cleanSeed.isEmpty() ||
                        !item.artist.equals(cleanSeed, ignoreCase = true)
                }
                .take(remainingSlots)
                .forEach { item ->
                    val query = item.searchQuery.ifBlank {
                        buildTrackQuery(item.artist, item.title, options)
                    }
                    curatedJobs.add(
                        TrackSearchJob(
                            label = "${item.artist} - ${item.title}",
                            searchQuery = query
                        )
                    )
                }
        }

        // 4. Create the YouTube Music playlist
        onProgress("Creating YouTube Music playlist...")
        val summarySuffix = buildPreferencesSummary(options)
        val fullDescription = listOf(description.trim(), summarySuffix)
            .filter { it.isNotBlank() }
            .joinToString(" | ")

        val createdPlaylist = youTubeApi.createPlaylist(
            bearerToken = bearer,
            body = CreateYouTubePlaylistRequest(
                snippet = YouTubePlaylistSnippetRequest(
                    title = title.trim(),
                    description = fullDescription
                ),
                status = YouTubePlaylistStatusRequest(
                    privacyStatus = privacy.apiValue
                )
            )
        )

        var addedCount = 0
        val skipped = mutableListOf<String>()
        val seenVideoIds = mutableSetOf<String>()

        suspend fun insertVideoId(videoId: String): Boolean {
            if (videoId.isBlank() || videoId in seenVideoIds) return false
            val inserted = runCatching {
                youTubeApi.addPlaylistItem(
                    bearerToken = bearer,
                    body = AddYouTubePlaylistItemRequest(
                        snippet = YouTubePlaylistItemSnippetRequest(
                            playlistId = createdPlaylist.id,
                            resourceId = YouTubeResourceId(videoId = videoId)
                        )
                    )
                )
            }.isSuccess
            if (inserted) {
                seenVideoIds.add(videoId)
                addedCount++
            }
            return inserted
        }

        // 5. Add specific queued tracks + Gemini-curated tracks
        val plannedJobs = specificTracks.map { t ->
            TrackSearchJob(
                label = t.title,
                searchQuery = buildTrackQuery(t.artist, t.title, options),
                youtubeVideoId = t.youtubeVideoId
            )
        } + curatedJobs

        plannedJobs.forEach { job ->
            if (addedCount >= totalTarget) return@forEach
            onProgress("Adding track ${addedCount + 1} of $totalTarget: ${job.label}")
            val videoId = job.youtubeVideoId
                ?: resolveSingleVideoId(bearer, job.searchQuery, options, seenVideoIds)
            if (videoId == null || !insertVideoId(videoId)) {
                skipped.add(job.label)
            }
        }

        // 6. Fallback artist-bucket expansion if /curate was unavailable or returned fewer than target
        val stillNeeded = (totalTarget - addedCount).coerceAtLeast(0)
        if (stillNeeded > 0 && artistPool.isNotEmpty()) {
            val basePerArtist = stillNeeded / artistPool.size
            val remainder = stillNeeded % artistPool.size

            artistPool.forEachIndexed { idx, artist ->
                if (addedCount >= totalTarget) return@forEachIndexed
                val quota = (basePerArtist + if (idx < remainder) 1 else 0).coerceAtLeast(1)
                    .coerceAtMost(totalTarget - addedCount)
                onProgress("Searching $quota tracks for $artist...")
                val videoIds = resolveArtistVideoIds(bearer, artist, quota, options, seenVideoIds)
                if (videoIds.isEmpty()) {
                    skipped.add(artist)
                } else {
                    videoIds.forEach { videoId ->
                        if (addedCount < totalTarget) {
                            onProgress("Adding $artist (${addedCount + 1}/$totalTarget)...")
                            insertVideoId(videoId)
                        }
                    }
                }
            }
        }

        return CreatedPlaylistResult(
            playlistId = createdPlaylist.id,
            title = createdPlaylist.snippet?.title?.ifBlank { title.trim() } ?: title.trim(),
            addedTrackCount = addedCount,
            skippedTracks = skipped
        )
    }

    private fun buildTrackQuery(
        artist: String,
        title: String,
        options: PlaylistGenerationOptions
    ): String {
        val base = if (title.contains(artist, ignoreCase = true)) title else "$artist - $title"
        val extras = buildList {
            if (options.vocalPreference == VocalPreference.INSTRUMENTAL_ONLY &&
                !base.contains("instrumental", ignoreCase = true)
            ) {
                add("instrumental")
            }
            if (options.recordingSetting == RecordingSetting.LIVE &&
                !base.contains("live", ignoreCase = true)
            ) {
                add("live")
            } else if (options.recordingSetting == RecordingSetting.STUDIO &&
                !base.contains("official", ignoreCase = true)
            ) {
                add("official audio")
            }
        }
        return (listOf(base) + extras).joinToString(" ")
    }

    private fun buildArtistSearchQuery(
        artist: String,
        options: PlaylistGenerationOptions
    ): String {
        val parts = mutableListOf(artist)
        when (options.mood) {
            PlaylistMood.HIGH_ENERGY -> parts.add("upbeat energetic")
            PlaylistMood.CHILL -> parts.add("chill mellow")
            PlaylistMood.FOCUS -> parts.add("ambient focus")
            PlaylistMood.PARTY -> parts.add("dance party")
            null -> Unit
        }
        if (options.vocalPreference == VocalPreference.INSTRUMENTAL_ONLY) {
            parts.add("instrumental")
        }
        if (options.trackDepth == TrackDepth.DEEP) {
            parts.add("deep cut album track")
        }
        when (options.recordingSetting) {
            RecordingSetting.LIVE -> parts.add("live performance")
            RecordingSetting.STUDIO -> parts.add("official audio")
        }
        return parts.joinToString(" ")
    }

    private fun buildPreferencesSummary(options: PlaylistGenerationOptions): String {
        val tags = buildList {
            add(options.trackDepth.label)
            options.mood?.let { add(it.label) }
            add(options.vocalPreference.label)
            add(options.recordingSetting.label)
        }
        return tags.joinToString(" • ")
    }

    private suspend fun resolveSingleVideoId(
        bearerToken: String,
        query: String,
        options: PlaylistGenerationOptions,
        seenVideoIds: Set<String>
    ): String? {
        return runCatching {
            val items = youTubeApi.searchMusicVideo(
                bearerToken = bearerToken,
                query = query,
                maxResults = 4
            ).items
            rankSearchItems(items, options, seenVideoIds).firstOrNull()?.id?.videoId
        }.getOrNull()
    }

    private suspend fun resolveArtistVideoIds(
        bearerToken: String,
        artist: String,
        count: Int,
        options: PlaylistGenerationOptions,
        seenVideoIds: Set<String>
    ): List<String> {
        val fetchCount = (count + 6).coerceAtMost(15)
        val tailoredQuery = buildArtistSearchQuery(artist, options)
        val primaryItems = runCatching {
            youTubeApi.searchMusicVideo(
                bearerToken = bearerToken,
                query = tailoredQuery,
                maxResults = fetchCount
            ).items
        }.getOrDefault(emptyList())

        val candidates = if (primaryItems.size >= count) {
            primaryItems
        } else {
            val fallbackItems = runCatching {
                youTubeApi.searchMusicVideo(
                    bearerToken = bearerToken,
                    query = artist,
                    maxResults = fetchCount
                ).items
            }.getOrDefault(emptyList())
            primaryItems + fallbackItems
        }

        val ranked = rankSearchItems(candidates, options, seenVideoIds)
        // For Deep Tracks fallback, skip the top 2 most obvious hits if enough deeper tracks exist
        val depthAdjusted = if (options.trackDepth == TrackDepth.DEEP && ranked.size > count + 2) {
            ranked.drop(2)
        } else {
            ranked
        }
        return depthAdjusted.mapNotNull { it.id?.videoId }.take(count)
    }

    private fun rankSearchItems(
        items: List<YouTubeSearchItemDto>,
        options: PlaylistGenerationOptions,
        seenVideoIds: Set<String>
    ): List<YouTubeSearchItemDto> {
        val unique = items
            .filter { item ->
                val id = item.id?.videoId
                !id.isNullOrBlank() && id !in seenVideoIds
            }
            .distinctBy { it.id?.videoId }

        val nonLong = unique.filterNot { item ->
            val lower = item.snippet?.title.orEmpty().lowercase()
            LONG_UPLOAD_KEYWORDS.any { lower.contains(it) }
        }
        val base = (nonLong + unique).distinctBy { it.id?.videoId }

        return when (options.recordingSetting) {
            RecordingSetting.LIVE -> {
                val liveMatches = base.filter { item ->
                    val lower = item.snippet?.title.orEmpty().lowercase()
                    LIVE_KEYWORDS.any { lower.contains(it) }
                }
                (liveMatches + base).distinctBy { it.id?.videoId }
            }
            RecordingSetting.STUDIO -> {
                val studioMatches = base.filterNot { item ->
                    val lower = item.snippet?.title.orEmpty().lowercase()
                    LIVE_KEYWORDS.any { lower.contains(it) }
                }
                (studioMatches + base).distinctBy { it.id?.videoId }
            }
        }
    }

    companion object {
        private val LONG_UPLOAD_KEYWORDS = listOf(
            "full album",
            "greatest hits",
            "best of",
            "compilation",
            "playlist",
            "megamix",
            "1 hour",
            "full concert"
        )
        private val LIVE_KEYWORDS = listOf("live", "concert", "session", "unplugged", "at ")
    }
}
