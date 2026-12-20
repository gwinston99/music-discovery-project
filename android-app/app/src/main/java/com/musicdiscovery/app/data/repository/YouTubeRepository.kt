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
        val expectedArtist: String,
        val expectedTitle: String,
        val label: String,
        val searchQuery: String,
        val isCuratedInstrumental: Boolean = false,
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
        val seedNorm = normalizeArtistKey(cleanSeed)

        // 1. Specific tracks explicitly queued (Credits, Live, Custom, or pre-resolved videoIds)
        val specificTracks = tracks
            .filter { it.source != TrackSource.LINEAGE || !it.youtubeVideoId.isNullOrBlank() }
            .filter { candidate ->
                options.includeSeedArtist ||
                    seedNorm.isEmpty() ||
                    normalizeArtistKey(candidate.artist) != seedNorm
            }
            .take(totalTarget)

        // 2. Strict allowed artist pool (Lineage artists + optional seed artist)
        val lineageArtists = tracks
            .filter { it.source == TrackSource.LINEAGE && it.youtubeVideoId.isNullOrBlank() }
            .map { it.artist.trim() }
            .filter { it.isNotEmpty() }

        val artistPool = buildList {
            if (options.includeSeedArtist && cleanSeed.isNotEmpty()) {
                add(cleanSeed)
            }
            lineageArtists.forEach { artist ->
                if (options.includeSeedArtist || seedNorm.isEmpty() || normalizeArtistKey(artist) != seedNorm) {
                    add(artist)
                }
            }
        }.distinctBy { normalizeArtistKey(it) }

        val allowedArtistKeys = artistPool.map { normalizeArtistKey(it) }.toSet()
        val remainingSlots = (totalTarget - specificTracks.size).coerceAtLeast(0)

        // 3. Curate exact tracks strictly from artistPool matching all 6 criteria via Cloud Run /curate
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
                // STRICT CLIENT-SIDE ALLOWLIST: never accept an artist outside the user's selected pool
                .filter { item ->
                    val artistKey = normalizeArtistKey(item.artist)
                    artistKey in allowedArtistKeys &&
                        (options.includeSeedArtist || seedNorm.isEmpty() || artistKey != seedNorm)
                }
                .take(remainingSlots)
                .forEach { item ->
                    val query = item.searchQuery.ifBlank {
                        buildTrackQuery(item.artist, item.title, options)
                    }
                    curatedJobs.add(
                        TrackSearchJob(
                            expectedArtist = item.artist.trim(),
                            expectedTitle = item.title.trim(),
                            label = "${item.artist.trim()} - ${item.title.trim()}",
                            searchQuery = query,
                            isCuratedInstrumental = options.vocalPreference == VocalPreference.INSTRUMENTAL_ONLY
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

        // 5. Resolve and add specific queued tracks + strictly curated tracks
        val plannedJobs = specificTracks.map { t ->
            TrackSearchJob(
                expectedArtist = t.artist.trim(),
                expectedTitle = t.title.trim(),
                label = t.title.trim(),
                searchQuery = buildTrackQuery(t.artist, t.title, options),
                isCuratedInstrumental = false,
                youtubeVideoId = t.youtubeVideoId
            )
        } + curatedJobs

        plannedJobs.forEach { job ->
            if (addedCount >= totalTarget) return@forEach
            onProgress("Adding track ${addedCount + 1} of $totalTarget: ${job.label}")
            val videoId = job.youtubeVideoId ?: resolveVerifiedSingleVideoId(
                bearerToken = bearer,
                job = job,
                options = options,
                seenVideoIds = seenVideoIds,
                excludedArtist = if (!options.includeSeedArtist) cleanSeed else ""
            )
            if (videoId == null || !insertVideoId(videoId)) {
                skipped.add(job.label)
            }
        }

        // 6. Strict fallback artist-pool expansion if /curate was unavailable or skipped tracks left slots
        val stillNeeded = (totalTarget - addedCount).coerceAtLeast(0)
        if (stillNeeded > 0 && artistPool.isNotEmpty()) {
            val basePerArtist = stillNeeded / artistPool.size
            val remainder = stillNeeded % artistPool.size

            artistPool.forEachIndexed { idx, artist ->
                if (addedCount >= totalTarget) return@forEachIndexed
                val quota = (basePerArtist + if (idx < remainder) 1 else 0).coerceAtLeast(1)
                    .coerceAtMost(totalTarget - addedCount)
                onProgress("Searching $quota verified tracks for $artist...")
                val videoIds = resolveVerifiedArtistVideoIds(
                    bearerToken = bearer,
                    artist = artist,
                    count = quota,
                    options = options,
                    seenVideoIds = seenVideoIds,
                    excludedArtist = if (!options.includeSeedArtist) cleanSeed else ""
                )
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
        val base = if (title.contains(artist, ignoreCase = true)) {
            "\"$title\""
        } else {
            "\"$artist\" \"$title\""
        }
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
        val parts = mutableListOf("\"$artist\"")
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
            RecordingSetting.LIVE -> parts.add("live")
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

    private suspend fun resolveVerifiedSingleVideoId(
        bearerToken: String,
        job: TrackSearchJob,
        options: PlaylistGenerationOptions,
        seenVideoIds: Set<String>,
        excludedArtist: String
    ): String? {
        return runCatching {
            val items = youTubeApi.searchMusicVideo(
                bearerToken = bearerToken,
                query = job.searchQuery,
                maxResults = 6
            ).items

            filterStrictlyVerifiedItems(
                items = items,
                expectedArtist = job.expectedArtist,
                options = options,
                seenVideoIds = seenVideoIds,
                excludedArtist = excludedArtist,
                requireInstrumentalKeywordInTitle = !job.isCuratedInstrumental &&
                    options.vocalPreference == VocalPreference.INSTRUMENTAL_ONLY
            ).firstOrNull()?.id?.videoId
        }.getOrNull()
    }

    private suspend fun resolveVerifiedArtistVideoIds(
        bearerToken: String,
        artist: String,
        count: Int,
        options: PlaylistGenerationOptions,
        seenVideoIds: Set<String>,
        excludedArtist: String
    ): List<String> {
        val fetchCount = (count + 8).coerceAtMost(20)
        val tailoredQuery = buildArtistSearchQuery(artist, options)
        val primaryItems = runCatching {
            youTubeApi.searchMusicVideo(
                bearerToken = bearerToken,
                query = tailoredQuery,
                maxResults = fetchCount
            ).items
        }.getOrDefault(emptyList())

        val strictPrimary = filterStrictlyVerifiedItems(
            items = primaryItems,
            expectedArtist = artist,
            options = options,
            seenVideoIds = seenVideoIds,
            excludedArtist = excludedArtist,
            requireInstrumentalKeywordInTitle = options.vocalPreference == VocalPreference.INSTRUMENTAL_ONLY
        )

        val verified = if (strictPrimary.size >= count) {
            strictPrimary
        } else {
            val fallbackQuery = buildString {
                append("\"").append(artist).append("\"")
                if (options.vocalPreference == VocalPreference.INSTRUMENTAL_ONLY) append(" instrumental")
                if (options.recordingSetting == RecordingSetting.LIVE) append(" live")
            }
            val secondaryItems = runCatching {
                youTubeApi.searchMusicVideo(
                    bearerToken = bearerToken,
                    query = fallbackQuery,
                    maxResults = fetchCount
                ).items
            }.getOrDefault(emptyList())

            val strictSecondary = filterStrictlyVerifiedItems(
                items = secondaryItems,
                expectedArtist = artist,
                options = options,
                seenVideoIds = seenVideoIds,
                excludedArtist = excludedArtist,
                requireInstrumentalKeywordInTitle = options.vocalPreference == VocalPreference.INSTRUMENTAL_ONLY
            )
            (strictPrimary + strictSecondary).distinctBy { it.id?.videoId }
        }

        // For Deep Tracks fallback, skip the top 2 most obvious hits when deeper verified tracks exist
        val depthAdjusted = if (options.trackDepth == TrackDepth.DEEP && verified.size > count + 2) {
            verified.drop(2)
        } else {
            verified
        }
        return depthAdjusted.mapNotNull { it.id?.videoId }.take(count)
    }

    /**
     * Strictly verifies every YouTube candidate against:
     * 1. Artist ownership (channel or title MUST match expectedArtist; never covers/tributes/other artists)
     * 2. Seed exclusion (when includeSeedArtist is false)
     * 3. Recording setting (LIVE must look live; STUDIO must NOT look live)
     * 4. Vocal preference (INSTRUMENTAL_ONLY rejects lyric/vocal uploads; WITH_VOCALS rejects instrumentals)
     * 5. Single-track check (rejects full albums, compilations, mixes, karaoke, tutorials)
     */
    private fun filterStrictlyVerifiedItems(
        items: List<YouTubeSearchItemDto>,
        expectedArtist: String,
        options: PlaylistGenerationOptions,
        seenVideoIds: Set<String>,
        excludedArtist: String,
        requireInstrumentalKeywordInTitle: Boolean
    ): List<YouTubeSearchItemDto> {
        val expectedNorm = normalizeArtistKey(expectedArtist)
        val expectedCompact = expectedNorm.replace(" ", "")
        val excludedNorm = normalizeArtistKey(excludedArtist)

        val unique = items
            .filter { item ->
                val id = item.id?.videoId
                !id.isNullOrBlank() && id !in seenVideoIds
            }
            .distinctBy { it.id?.videoId }

        val strictlyMatching = unique.filter { item ->
            val rawTitle = item.snippet?.title.orEmpty()
            val rawChannel = item.snippet?.channelTitle.orEmpty()
            val lowerTitle = rawTitle.lowercase()
            val lowerChannel = rawChannel.lowercase()
            val normTitle = normalizeArtistKey(rawTitle)
            val normChannel = normalizeArtistKey(rawChannel)
            val compactChannel = normChannel.replace(" ", "")

            // 1. Strict artist ownership check (channel or title must clearly belong to expectedArtist)
            val artistMatchesChannel = expectedNorm.isNotEmpty() && (
                normChannel.contains(expectedNorm) ||
                    (expectedCompact.length >= 4 && compactChannel.contains(expectedCompact))
                )
            val artistMatchesTitle = expectedNorm.isNotEmpty() && containsWholePhrase(normTitle, expectedNorm)
            if (!artistMatchesChannel && !artistMatchesTitle) {
                return@filter false
            }

            // 2. If seed artist is excluded, reject any video attributed to the excluded seed artist
            if (excludedNorm.isNotEmpty() && excludedNorm != expectedNorm) {
                if (normChannel.contains(excludedNorm) || containsWholePhrase(normTitle, excludedNorm)) {
                    return@filter false
                }
            }

            // 3. Reject covers, tributes, karaoke, reactions, tutorials, and full-album compilations
            val hasBannedTerm = (UNOFFICIAL_OR_COVER_KEYWORDS + LONG_UPLOAD_KEYWORDS).any { keyword ->
                !expectedNorm.contains(keyword) &&
                    (lowerTitle.contains(keyword) || lowerChannel.contains(keyword))
            }
            if (hasBannedTerm) {
                return@filter false
            }

            // 4. Strict Studio vs Live enforcement
            val looksLive = LIVE_KEYWORDS.any { lowerTitle.contains(it) } ||
                lowerTitle.endsWith(" live")
            when (options.recordingSetting) {
                RecordingSetting.LIVE -> if (!looksLive) return@filter false
                RecordingSetting.STUDIO -> if (looksLive) return@filter false
            }

            // 5. Strict Vocals vs Instrumental enforcement
            val looksInstrumental = lowerTitle.contains("instrumental")
            val looksVocalExplicit = VOCAL_ONLY_MARKERS.any { lowerTitle.contains(it) }
            when (options.vocalPreference) {
                VocalPreference.WITH_VOCALS -> if (looksInstrumental) return@filter false
                VocalPreference.INSTRUMENTAL_ONLY -> {
                    if (looksVocalExplicit) return@filter false
                    if (requireInstrumentalKeywordInTitle && !looksInstrumental) return@filter false
                }
            }

            true
        }

        // Prioritize official "- Topic", "VEVO", or exact artist channels first
        return strictlyMatching.sortedByDescending { item ->
            val lowerChannel = item.snippet?.channelTitle.orEmpty().lowercase()
            val normChannel = normalizeArtistKey(lowerChannel)
            when {
                lowerChannel.endsWith("- topic") && normChannel.contains(expectedNorm) -> 3
                normChannel == expectedNorm || lowerChannel.contains("vevo") -> 2
                normChannel.contains(expectedNorm) -> 1
                else -> 0
            }
        }
    }

    private fun normalizeArtistKey(value: String): String {
        val cleaned = value.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .trim()
        val tokens = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val withoutLeadingThe = if (tokens.size > 1 && tokens.first() == "the") {
            tokens.drop(1)
        } else {
            tokens
        }
        return withoutLeadingThe.joinToString(" ")
    }

    private fun containsWholePhrase(haystack: String, needle: String): Boolean {
        if (needle.isEmpty()) return false
        return " $haystack ".contains(" $needle ")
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
            "full concert",
            "full show",
            "discography"
        )
        private val UNOFFICIAL_OR_COVER_KEYWORDS = listOf(
            "cover",
            "tribute",
            "karaoke",
            "backing track",
            "guitar lesson",
            "tutorial",
            "how to play",
            "reaction",
            "piano version",
            "8-bit",
            "nightcore",
            "slowed",
            "sped up",
            "mashup",
            "type beat"
        )
        private val LIVE_KEYWORDS = listOf(
            "live at ",
            "live in ",
            "live from ",
            "live on ",
            "(live",
            "[live",
            "- live",
            "| live",
            "live version",
            "live performance",
            "live recording",
            "in concert",
            "unplugged",
            "bbc session",
            "live session",
            "live 19",
            "live 20"
        )
        private val VOCAL_ONLY_MARKERS = listOf(
            "lyrics",
            "lyric video",
            "sing along",
            "with vocals"
        )
    }
}
