package com.musicdiscovery.app.data.model

import kotlinx.serialization.Serializable

@Serializable
data class AllMusicLineage(
    val artist: String,
    val url: String,
    val similarTo: List<String> = emptyList(),
    val influencedBy: List<String> = emptyList(),
    val followers: List<String> = emptyList(),
    val associatedWith: List<String> = emptyList()
)

@Serializable
data class DiscogsCreditItem(
    val id: Long,
    val title: String,
    val type: String,
    val year: String? = null,
    val country: String? = null,
    val formats: List<String> = emptyList(),
    val labels: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val styles: List<String> = emptyList()
)

@Serializable
data class ArchiveTrack(
    val identifier: String,
    val fileName: String,
    val title: String,
    val artist: String,
    val length: String? = null,
    val streamUrl: String
)

@Serializable
data class ArchiveRecording(
    val identifier: String,
    val title: String,
    val creator: String,
    val date: String? = null,
    val venue: String? = null,
    val tracks: List<ArchiveTrack> = emptyList()
)

enum class TrackSource(val label: String) {
    LINEAGE("Lineage"),
    CREDITS("Credits"),
    LIVE("Live"),
    CUSTOM("Custom")
}

data class PlaylistTrackCandidate(
    val id: String,
    val artist: String,
    val title: String,
    val source: TrackSource,
    val youtubeVideoId: String? = null,
    val isSelected: Boolean = true
) {
    val searchQuery: String
        get() = if (title.contains(artist, ignoreCase = true)) {
            title
        } else {
            "$artist - $title"
        }
}

enum class PlaylistPrivacy(val apiValue: String, val label: String) {
    PRIVATE("private", "Private"),
    UNLISTED("unlisted", "Unlisted"),
    PUBLIC("public", "Public")
}

enum class TrackDepth(val apiValue: String, val label: String) {
    POPULAR("popular", "Popular"),
    DEEP("deep", "Deep Tracks")
}

enum class PlaylistMood(val apiValue: String, val label: String) {
    HIGH_ENERGY("high_energy", "High Energy"),
    CHILL("chill", "Chill"),
    FOCUS("focus", "Focus"),
    PARTY("party", "Party")
}

enum class VocalPreference(val apiValue: String, val label: String) {
    WITH_VOCALS("vocals", "With Vocals"),
    INSTRUMENTAL_ONLY("instrumental", "Instrumental Only")
}

enum class RecordingSetting(val apiValue: String, val label: String) {
    STUDIO("studio", "Studio"),
    LIVE("live", "Live")
}

data class PlaylistGenerationOptions(
    val includeSeedArtist: Boolean = true,
    val targetTrackCount: Int = 15,
    val trackDepth: TrackDepth = TrackDepth.POPULAR,
    val mood: PlaylistMood? = null,
    val vocalPreference: VocalPreference = VocalPreference.WITH_VOCALS,
    val recordingSetting: RecordingSetting = RecordingSetting.STUDIO
)

data class CreatedPlaylistResult(
    val playlistId: String,
    val title: String,
    val addedTrackCount: Int,
    val skippedTracks: List<String> = emptyList()
) {
    val youtubeMusicUrl: String
        get() = "https://music.youtube.com/playlist?list=$playlistId"
}
