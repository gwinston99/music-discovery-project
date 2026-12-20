# AllMusic / Music Lineage Cloud Run Microservice

A FastAPI microservice exposing `GET /allmusic?artist={name}` that returns musical lineage data (`similar_to`, `influenced_by`, `followers`, and `associated_with`) without fragile headless-browser scraping (avoiding Cloudflare datacenter IP blocks on AllMusic).

## How It Works (Hybrid Mode)

1. **Always active (zero API keys required):**
   - **MusicBrainz API:** Resolves canonical artist name, MBID, `associated_with` (band members, collaborators, side projects), official AllMusic URL, and Wikidata QID.
   - **Wikidata SPARQL (`P737`, `P527`, `P463`, `P1728`):** Resolves `influenced_by`, `followers`, additional associated acts, and AllMusic artist IDs.
   - **ListenBrainz Labs API:** Resolves `similar_to` artists by MBID.
2. **Optional Gemini Google Search Grounding (auto-enabled when `GEMINI_API_KEY` is set):**
   - Mirrors the `music-backend` workflow by calling Gemini (`gemini-3.5-flash-lite` by default, configurable via `GEMINI_MODEL`) with the `google_search` tool targeting `site:allmusic.com` and `site:en.wikipedia.org`, merging and deduplicating results with MusicBrainz + Wikidata.

## Endpoints

### `GET /allmusic?artist={name}`

```json
{
  "artist": "Pink Floyd",
  "url": "https://www.allmusic.com/artist/mn0000346336#relatedArtists",
  "similar_to": ["King Crimson", "Yes", "Genesis"],
  "influenced_by": ["The Beatles", "Bob Dylan", "Sun Ra"],
  "followers": ["David Bowie", "Radiohead", "Porcupine Tree"],
  "associated_with": ["David Gilmour", "Roger Waters", "Syd Barrett"]
}
```

### `GET /health`

Returns `{"status": "ok", "gemini_grounding_enabled": true|false}`.

## Deploy to Google Cloud Run

### Standard Deploy (Zero API Keys — MusicBrainz + Wikidata + ListenBrainz)

```bash
gcloud run deploy allmusic-service \
  --source . \
  --region us-east1 \
  --memory 1Gi \
  --allow-unauthenticated
```

### Enhanced Deploy (With Gemini Google Search Grounding for `site:allmusic.com`)

```bash
gcloud run deploy allmusic-service \
  --source . \
  --region us-east1 \
  --memory 1Gi \
  --allow-unauthenticated \
  --set-env-vars GEMINI_API_KEY=YOUR_GEMINI_API_KEY
```

*(You can optionally override the model with `--set-env-vars GEMINI_API_KEY=YOUR_KEY,GEMINI_MODEL=gemini-3.5-flash-lite`.)*

## Test After Deployment

```bash
curl "https://YOUR_CLOUD_RUN_URL.run.app/health"
curl "https://YOUR_CLOUD_RUN_URL.run.app/allmusic?artist=Pink%20Floyd"
```
