# Music Discovery Project

A two-part music discovery platform consisting of a Cloud Run lineage scraping microservice and a Kotlin + Jetpack Compose Android client.

## Subprojects

1. [`/allmusic-service`](./allmusic-service/README.md) — Python FastAPI music lineage microservice for Google Cloud Run (MusicBrainz + Wikidata + ListenBrainz + optional Gemini Google Search grounding) exposing `GET /allmusic?artist={name}`.
2. [`/android-app`](./android-app/README.md) — Kotlin + Jetpack Compose Material 3 Android app integrating AllMusic Cloud Run, Discogs, Archive.org (inline Media3 ExoPlayer), Room caching, and YouTube Data API v3 playlist creation.
