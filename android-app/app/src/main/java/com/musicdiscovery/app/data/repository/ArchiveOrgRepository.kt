package com.musicdiscovery.app.data.repository

import android.net.Uri
import com.musicdiscovery.app.data.local.DiscoveryCacheDao
import com.musicdiscovery.app.data.local.DiscoveryCacheEntity
import com.musicdiscovery.app.data.model.ArchiveRecording
import com.musicdiscovery.app.data.model.ArchiveTrack
import com.musicdiscovery.app.data.remote.ArchiveOrgApi
import com.musicdiscovery.app.data.remote.asDisplayString
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ArchiveOrgRepository(
    private val archiveOrgApi: ArchiveOrgApi,
    private val cacheDao: DiscoveryCacheDao,
    private val json: Json
) {
    suspend fun searchLiveRecordings(
        artist: String,
        forceRefresh: Boolean = false
    ): List<ArchiveRecording> {
        val key = SearchHistoryRepository.normalizeArtistKey(artist)
        val existingCache = cacheDao.getByArtistKey(key)
        val now = System.currentTimeMillis()

        if (!forceRefresh &&
            existingCache?.archiveJson != null &&
            now - existingCache.updatedAt < SearchHistoryRepository.CACHE_TTL_MS
        ) {
            runCatching {
                json.decodeFromString<List<ArchiveRecording>>(existingCache.archiveJson)
            }.getOrNull()?.let { return it }
        }

        val sanitizedArtist = artist.trim().replace("\"", "")
        val query = "collection:(etree) AND (creator:(\"$sanitizedArtist\") OR title:(\"$sanitizedArtist\"))"
        val searchResponse = archiveOrgApi.searchLiveRecordings(query = query, rows = 6)
        val docs = searchResponse.response?.docs.orEmpty().filter { it.identifier.isNotBlank() }

        val recordings = coroutineScope {
            docs.map { doc ->
                async {
                    runCatching {
                        val metadataResponse = archiveOrgApi.getMetadata(doc.identifier)
                        val mp3Files = metadataResponse.files.filter { file ->
                            val name = file.name.orEmpty()
                            val format = file.format.orEmpty()
                            name.endsWith(".mp3", ignoreCase = true) ||
                                format.contains("MP3", ignoreCase = true)
                        }

                        // Prefer VBR MP3 over low-bitrate duplicates when both exist
                        val preferredFiles = mp3Files
                            .filter { it.format.orEmpty().contains("VBR", ignoreCase = true) }
                            .ifEmpty { mp3Files }
                            .sortedBy { file ->
                                file.track.asDisplayString()?.toIntOrNull() ?: Int.MAX_VALUE
                            }
                            .take(12)

                        val creatorName = doc.creator.asDisplayString()
                            ?: metadataResponse.metadata?.creator.asDisplayString()
                            ?: artist.trim()

                        val tracks = preferredFiles.mapNotNull { file ->
                            val fileName = file.name ?: return@mapNotNull null
                            val encodedPath = Uri.encode(fileName, "/")
                            val trackTitle = file.title.asDisplayString()
                                ?: fileName.substringAfterLast('/').removeSuffix(".mp3")
                            ArchiveTrack(
                                identifier = doc.identifier,
                                fileName = fileName,
                                title = trackTitle,
                                artist = file.creator.asDisplayString() ?: creatorName,
                                length = file.length.asDisplayString(),
                                streamUrl = "https://archive.org/download/${doc.identifier}/$encodedPath"
                            )
                        }

                        ArchiveRecording(
                            identifier = doc.identifier,
                            title = doc.title.asDisplayString()
                                ?: metadataResponse.metadata?.title.asDisplayString()
                                ?: doc.identifier,
                            creator = creatorName,
                            date = doc.date.asDisplayString()?.take(10)
                                ?: metadataResponse.metadata?.date.asDisplayString()?.take(10),
                            venue = doc.venue.asDisplayString()
                                ?: metadataResponse.metadata?.venue.asDisplayString(),
                            tracks = tracks
                        )
                    }.getOrNull()
                }
            }.awaitAll()
                .filterNotNull()
                .filter { it.tracks.isNotEmpty() }
        }

        val latest = cacheDao.getByArtistKey(key) ?: DiscoveryCacheEntity(artistKey = key)
        cacheDao.upsert(
            latest.copy(
                archiveJson = json.encodeToString(recordings),
                updatedAt = now
            )
        )

        return recordings
    }
}
