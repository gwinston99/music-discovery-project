package com.musicdiscovery.app.data.remote

import com.musicdiscovery.app.BuildConfig
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

object NetworkModule {
    private const val DISCOGS_BASE_URL = "https://api.discogs.com/"
    private const val ARCHIVE_BASE_URL = "https://archive.org/"
    private const val YOUTUBE_BASE_URL = "https://www.googleapis.com/"
    private const val FALLBACK_ALLMUSIC_BASE_URL = "https://allmusic-service.invalid/"

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    private val contentType = "application/json".toMediaType()

    fun createOkHttpClient(): OkHttpClient {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }

        return OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(loggingInterceptor)
            .build()
    }

    private fun buildRetrofit(baseUrl: String, client: OkHttpClient): Retrofit {
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
    }

    fun isAllMusicConfigured(): Boolean {
        val raw = BuildConfig.ALLMUSIC_CLOUD_RUN_URL.trim()
        return (raw.startsWith("http://") || raw.startsWith("https://")) &&
            !raw.contains("YOUR_ALLMUSIC_CLOUD_RUN_URL", ignoreCase = true)
    }

    private fun normalizedAllMusicBaseUrl(): String {
        val raw = BuildConfig.ALLMUSIC_CLOUD_RUN_URL.trim()
        if (!isAllMusicConfigured()) {
            return FALLBACK_ALLMUSIC_BASE_URL
        }
        return if (raw.endsWith("/")) raw else "$raw/"
    }

    fun createAllMusicApi(client: OkHttpClient): AllMusicApi =
        buildRetrofit(normalizedAllMusicBaseUrl(), client).create(AllMusicApi::class.java)

    fun createDiscogsApi(client: OkHttpClient): DiscogsApi =
        buildRetrofit(DISCOGS_BASE_URL, client).create(DiscogsApi::class.java)

    fun createArchiveOrgApi(client: OkHttpClient): ArchiveOrgApi =
        buildRetrofit(ARCHIVE_BASE_URL, client).create(ArchiveOrgApi::class.java)

    fun createYouTubeApi(client: OkHttpClient): YouTubeApi =
        buildRetrofit(YOUTUBE_BASE_URL, client).create(YouTubeApi::class.java)
}
