import asyncio
import json
import logging
import os
import re
import time
from contextlib import asynccontextmanager
from typing import Any, Optional
from urllib.parse import quote

import httpx
from fastapi import FastAPI, HTTPException, Query
from pydantic import BaseModel

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger("allmusic-service")

USER_AGENT = "MusicDiscoveryService/2.1 (https://github.com/music-discovery-project; httpx)"
MUSICBRAINZ_BASE_URL = "https://musicbrainz.org/ws/2"
WIKIDATA_API_URL = "https://www.wikidata.org/w/api.php"
WIKIDATA_SPARQL_URL = "https://query.wikidata.org/sparql"
LISTENBRAINZ_SIMILAR_URL = "https://labs.api.listenbrainz.org/similar-artists/json"
GEMINI_API_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
VERTEX_EXPRESS_BASE_URL = "https://aiplatform.googleapis.com/v1/publishers/google/models"

LISTENBRAINZ_ALGORITHMS = (
    "session_based_days_7500_session_300_contribution_5_threshold_10_limit_100_filter_True_skip_30",
    "session_based_days_9000_session_300_contribution_5_threshold_15_limit_50_skip_30",
    "session_based_days_1825_session_300_contribution_3_threshold_10_limit_100_filter_True_skip_30",
)

# Wikidata properties used to identify musical artists/groups and extract lineage
WD_PROP_MUSICBRAINZ_ID = "P434"
WD_PROP_ALLMUSIC_ID = "P1728"
WD_PROP_DISCOGS_ID = "P1953"
WD_PROP_INFLUENCED_BY = "P737"
WD_PROP_HAS_PART = "P527"
WD_PROP_MEMBER_OF = "P463"
WD_PROP_GENRE = "P136"

CACHE_TTL_SECONDS = 3600
MAX_CACHE_ENTRIES = 256


class AllMusicRelatedResponse(BaseModel):
    artist: str
    url: str
    similar_to: list[str]
    influenced_by: list[str]
    followers: list[str]
    associated_with: list[str]


class DebugLineageResponse(BaseModel):
    result: Optional[AllMusicRelatedResponse] = None
    diagnostics: list[str]


class CuratePlaylistRequest(BaseModel):
    seed_artist: str = ""
    artists: list[str] = []
    include_seed_artist: bool = True
    target_track_count: int = 15
    track_depth: str = "popular"
    mood: Optional[str] = None
    vocal_preference: str = "vocals"
    recording_setting: str = "studio"


class CuratedTrackItem(BaseModel):
    artist: str
    title: str
    search_query: str


class CuratePlaylistResponse(BaseModel):
    tracks: list[CuratedTrackItem]


class RateLimitedMusicBrainz:
    """Enforces MusicBrainz's 1 request/second policy with polite 503 retry."""

    def __init__(self, min_interval_sec: float = 1.1) -> None:
        self._lock = asyncio.Lock()
        self._last_request_ts = 0.0
        self._min_interval = min_interval_sec

    async def get(
        self,
        client: httpx.AsyncClient,
        path: str,
        params: dict[str, Any],
        diagnostics: list[str],
    ) -> Optional[dict[str, Any]]:
        for attempt in range(2):
            async with self._lock:
                now = time.monotonic()
                wait_sec = self._min_interval - (now - self._last_request_ts)
                if wait_sec > 0:
                    await asyncio.sleep(wait_sec)
                self._last_request_ts = time.monotonic()

                try:
                    resp = await client.get(
                        f"{MUSICBRAINZ_BASE_URL}/{path}",
                        params=params,
                        headers={"Accept": "application/json"},
                        timeout=12.0,
                    )
                    if resp.status_code == 200:
                        return resp.json()
                    diagnostics.append(f"musicbrainz:{path} HTTP {resp.status_code} (attempt {attempt + 1})")
                    if resp.status_code == 503 and attempt == 0:
                        await asyncio.sleep(1.2)
                        continue
                    return None
                except Exception as exc:
                    diagnostics.append(f"musicbrainz:{path} error: {exc}")
                    return None
        return None


mb_client = RateLimitedMusicBrainz()
http_client: Optional[httpx.AsyncClient] = None
response_cache: dict[str, tuple[float, AllMusicRelatedResponse]] = {}


@asynccontextmanager
async def lifespan(_: FastAPI):
    global http_client
    http_client = httpx.AsyncClient(
        headers={"User-Agent": USER_AGENT},
        follow_redirects=True,
        timeout=25.0,
    )
    logger.info(
        "Music lineage service v2.1 started (Gemini grounding enabled: %s)",
        bool(os.getenv("GEMINI_API_KEY", "").strip()),
    )
    try:
        yield
    finally:
        if http_client is not None:
            await http_client.aclose()
            http_client = None


app = FastAPI(
    title="AllMusic / Music Lineage Service",
    description=(
        "Hybrid music lineage microservice combining Wikidata, MusicBrainz, and ListenBrainz "
        "by default, with optional Gemini Google Search grounding (site:allmusic.com) when "
        "GEMINI_API_KEY is configured."
    ),
    version="2.1.0",
    lifespan=lifespan,
)


def _dedupe_preserve_order(items: list[str], exclude_artist: Optional[str] = None, limit: int = 30) -> list[str]:
    seen: set[str] = set()
    if exclude_artist:
        seen.add(exclude_artist.strip().casefold())
    result: list[str] = []
    for item in items:
        cleaned = " ".join(str(item).split()).strip()
        if not cleaned or len(cleaned) > 100:
            continue
        key = cleaned.casefold()
        if key not in seen:
            seen.add(key)
            result.append(cleaned)
            if len(result) >= limit:
                break
    return result


def _extract_wd_string_claims(claims: dict[str, Any], prop: str) -> list[str]:
    values: list[str] = []
    for statement in claims.get(prop) or []:
        datavalue = ((statement.get("mainsnak") or {}).get("datavalue")) or {}
        val = datavalue.get("value")
        if isinstance(val, str) and val.strip():
            values.append(val.strip())
    return values


def _extract_wd_entity_ids(claims: dict[str, Any], prop: str) -> list[str]:
    ids: list[str] = []
    for statement in claims.get(prop) or []:
        datavalue = ((statement.get("mainsnak") or {}).get("datavalue")) or {}
        val = datavalue.get("value")
        if isinstance(val, dict) and isinstance(val.get("id"), str):
            ids.append(val["id"])
    return ids


async def _resolve_wikidata_labels(
    client: httpx.AsyncClient,
    qids: list[str],
    diagnostics: list[str],
) -> dict[str, str]:
    unique_qids = list(dict.fromkeys(q for q in qids if re.fullmatch(r"Q\d+", q)))[:50]
    if not unique_qids:
        return {}
    try:
        resp = await client.get(
            WIKIDATA_API_URL,
            params={
                "action": "wbgetentities",
                "ids": "|".join(unique_qids),
                "props": "labels",
                "languages": "en",
                "format": "json",
            },
            timeout=12.0,
        )
        if resp.status_code != 200:
            diagnostics.append(f"wikidata:labels HTTP {resp.status_code}")
            return {}
        entities = resp.json().get("entities") or {}
        labels: dict[str, str] = {}
        for qid, entity in entities.items():
            label = ((entity.get("labels") or {}).get("en") or {}).get("value")
            if isinstance(label, str) and label.strip():
                labels[qid] = label.strip()
        return labels
    except Exception as exc:
        diagnostics.append(f"wikidata:labels error: {exc}")
        return {}


async def _fetch_wikidata_artist(
    client: httpx.AsyncClient,
    artist_query: str,
    diagnostics: list[str],
) -> dict[str, Any]:
    """
    Resolve artist directly via Wikidata Action API (wbsearchentities + wbgetentities).
    Independent of MusicBrainz so Cloud Run shared-IP 503s never break resolution.
    """
    try:
        search_resp = await client.get(
            WIKIDATA_API_URL,
            params={
                "action": "wbsearchentities",
                "search": artist_query,
                "language": "en",
                "uselang": "en",
                "type": "item",
                "limit": 10,
                "format": "json",
            },
            timeout=12.0,
        )
        if search_resp.status_code != 200:
            diagnostics.append(f"wikidata:search HTTP {search_resp.status_code}")
            return {}
        candidates = search_resp.json().get("search") or []
    except Exception as exc:
        diagnostics.append(f"wikidata:search error: {exc}")
        return {}

    candidate_qids = [c["id"] for c in candidates if isinstance(c, dict) and isinstance(c.get("id"), str)]
    if not candidate_qids:
        diagnostics.append("wikidata:search returned 0 candidates")
        return {}

    try:
        entities_resp = await client.get(
            WIKIDATA_API_URL,
            params={
                "action": "wbgetentities",
                "ids": "|".join(candidate_qids),
                "props": "claims|labels",
                "languages": "en",
                "format": "json",
            },
            timeout=12.0,
        )
        if entities_resp.status_code != 200:
            diagnostics.append(f"wikidata:entities HTTP {entities_resp.status_code}")
            return {}
        entities = entities_resp.json().get("entities") or {}
    except Exception as exc:
        diagnostics.append(f"wikidata:entities error: {exc}")
        return {}

    # Pick the first candidate in search relevance order that is clearly a musical artist/group.
    chosen_qid: Optional[str] = None
    chosen_entity: Optional[dict[str, Any]] = None
    for qid in candidate_qids:
        entity = entities.get(qid) or {}
        claims = entity.get("claims") or {}
        if (
            WD_PROP_MUSICBRAINZ_ID in claims
            or WD_PROP_ALLMUSIC_ID in claims
            or WD_PROP_DISCOGS_ID in claims
        ):
            chosen_qid = qid
            chosen_entity = entity
            break

    # Fallback: check for genre claim (P136) if external music IDs are missing
    if not chosen_entity:
        for qid in candidate_qids:
            entity = entities.get(qid) or {}
            claims = entity.get("claims") or {}
            if WD_PROP_GENRE in claims:
                chosen_qid = qid
                chosen_entity = entity
                break

    if not chosen_qid or not chosen_entity:
        diagnostics.append(f"wikidata: no music entity among {len(candidate_qids)} candidates")
        return {}

    claims = chosen_entity.get("claims") or {}
    canonical_name = ((chosen_entity.get("labels") or {}).get("en") or {}).get("value") or artist_query
    mbids = _extract_wd_string_claims(claims, WD_PROP_MUSICBRAINZ_ID)
    allmusic_ids = _extract_wd_string_claims(claims, WD_PROP_ALLMUSIC_ID)

    influenced_qids = _extract_wd_entity_ids(claims, WD_PROP_INFLUENCED_BY)
    associated_qids = _extract_wd_entity_ids(claims, WD_PROP_HAS_PART) + _extract_wd_entity_ids(
        claims, WD_PROP_MEMBER_OF
    )

    label_map = await _resolve_wikidata_labels(client, influenced_qids + associated_qids, diagnostics)
    influenced_by = [label_map[q] for q in influenced_qids if q in label_map]
    associated_with = [label_map[q] for q in associated_qids if q in label_map]

    allmusic_url = f"https://www.allmusic.com/artist/{allmusic_ids[0]}" if allmusic_ids else None
    diagnostics.append(
        f"wikidata: matched {chosen_qid} ({canonical_name}), mbid={bool(mbids)}, "
        f"allmusic={bool(allmusic_ids)}, influenced_by={len(influenced_by)}, associated={len(associated_with)}"
    )

    return {
        "qid": chosen_qid,
        "artist": canonical_name,
        "mbid": mbids[0] if mbids else None,
        "allmusic_url": allmusic_url,
        "influenced_by": _dedupe_preserve_order(influenced_by, exclude_artist=canonical_name, limit=25),
        "associated_with": _dedupe_preserve_order(associated_with, exclude_artist=canonical_name, limit=25),
    }


async def _fetch_wikidata_followers(
    client: httpx.AsyncClient,
    qid: str,
    canonical_name: str,
    diagnostics: list[str],
) -> list[str]:
    """Query Wikidata SPARQL for artists influenced by this QID (reverse P737)."""
    if not re.fullmatch(r"Q\d+", qid):
        return []

    sparql = f"""
    SELECT DISTINCT ?label WHERE {{
      ?item wdt:P737 wd:{qid} .
      ?item rdfs:label ?label .
      FILTER(LANG(?label) = "en")
    }} LIMIT 35
    """
    try:
        resp = await client.get(
            WIKIDATA_SPARQL_URL,
            params={"query": sparql, "format": "json"},
            headers={"Accept": "application/sparql-results+json"},
            timeout=15.0,
        )
        if resp.status_code != 200:
            diagnostics.append(f"wikidata:sparql HTTP {resp.status_code}")
            return []
        bindings = (resp.json().get("results") or {}).get("bindings") or []
        names = [
            (row.get("label") or {}).get("value", "")
            for row in bindings
            if isinstance(row, dict)
        ]
        deduped = _dedupe_preserve_order(names, exclude_artist=canonical_name, limit=25)
        diagnostics.append(f"wikidata:sparql followers={len(deduped)}")
        return deduped
    except Exception as exc:
        diagnostics.append(f"wikidata:sparql error: {exc}")
        return []


def _pick_best_mb_artist(artists: list[dict[str, Any]], query: str) -> Optional[dict[str, Any]]:
    if not artists:
        return None
    q_norm = query.strip().casefold()
    exact_matches = [a for a in artists if str(a.get("name", "")).strip().casefold() == q_norm]
    if exact_matches:
        return max(exact_matches, key=lambda a: int(a.get("score", 0)))
    return artists[0]


async def _fetch_musicbrainz_relations(
    client: httpx.AsyncClient,
    artist_query: str,
    known_mbid: Optional[str],
    diagnostics: list[str],
) -> dict[str, Any]:
    """Fetch MusicBrainz artist relations; uses known MBID when available to save a search request."""
    mbid = known_mbid
    canonical_name = artist_query

    if not mbid:
        search_data = await mb_client.get(
            client,
            "artist",
            {"query": f'artist:"{artist_query}"', "fmt": "json", "limit": 5},
            diagnostics,
        )
        artists = (search_data or {}).get("artists") or []
        if not artists:
            search_data = await mb_client.get(
                client,
                "artist",
                {"query": artist_query, "fmt": "json", "limit": 5},
                diagnostics,
            )
            artists = (search_data or {}).get("artists") or []

        best = _pick_best_mb_artist(artists, artist_query)
        if not best or not best.get("id"):
            return {}
        mbid = best["id"]
        canonical_name = best.get("name") or artist_query

    detail = await mb_client.get(
        client,
        f"artist/{mbid}",
        {"inc": "artist-rels url-rels", "fmt": "json"},
        diagnostics,
    )
    if not detail:
        return {"mbid": mbid, "artist": canonical_name}

    canonical_name = detail.get("name") or canonical_name
    relations = detail.get("relations") or []

    associated: list[str] = []
    allmusic_url: Optional[str] = None
    wikidata_qid: Optional[str] = None

    excluded_mb_rel_types = {"tribute", "is person"}
    for rel in relations:
        target_type = rel.get("target-type")
        if target_type == "artist":
            rel_type = str(rel.get("type") or "").strip().lower()
            if rel_type in excluded_mb_rel_types:
                continue
            rel_artist = rel.get("artist") or {}
            rel_name = rel_artist.get("name")
            if rel_name:
                associated.append(rel_name)
        elif target_type == "url":
            resource = (rel.get("url") or {}).get("resource") or ""
            if "allmusic.com/artist/" in resource.lower() and not allmusic_url:
                allmusic_url = resource.rstrip("/")
            if "wikidata.org/wiki/" in resource.lower() and not wikidata_qid:
                match = re.search(r"(Q\d+)", resource)
                if match:
                    wikidata_qid = match.group(1)

    deduped_associated = _dedupe_preserve_order(associated, exclude_artist=canonical_name, limit=30)
    diagnostics.append(f"musicbrainz: ok mbid={mbid} associated={len(deduped_associated)}")
    return {
        "mbid": mbid,
        "artist": canonical_name,
        "allmusic_url": allmusic_url,
        "musicbrainz_url": f"https://musicbrainz.org/artist/{mbid}",
        "wikidata_qid": wikidata_qid,
        "associated_with": deduped_associated,
    }


async def _fetch_listenbrainz_similar(
    client: httpx.AsyncClient,
    mbid: str,
    canonical_name: str,
    diagnostics: list[str],
) -> list[str]:
    """Fetch similar artists by MBID from the public ListenBrainz Labs API."""
    for algorithm in LISTENBRAINZ_ALGORITHMS:
        try:
            resp = await client.post(
                LISTENBRAINZ_SIMILAR_URL,
                json=[{"artist_mbids": [mbid], "algorithm": algorithm}],
                timeout=12.0,
            )
            if resp.status_code != 200:
                diagnostics.append(f"listenbrainz:{algorithm[:22]} HTTP {resp.status_code}")
                continue
            payload = resp.json()
            if isinstance(payload, list) and payload:
                sorted_items = sorted(
                    (i for i in payload if isinstance(i, dict) and i.get("name")),
                    key=lambda x: float(x.get("score") or 0),
                    reverse=True,
                )
                names = [str(item["name"]).strip() for item in sorted_items]
                deduped = _dedupe_preserve_order(names, exclude_artist=canonical_name, limit=25)
                if deduped:
                    diagnostics.append(f"listenbrainz: ok similar={len(deduped)}")
                    return deduped
        except Exception as exc:
            diagnostics.append(f"listenbrainz error: {exc}")
    return []


def _extract_json_object(raw_text: str) -> Optional[dict[str, Any]]:
    text = raw_text.strip()
    if text.startswith("```"):
        text = re.sub(r"^```(?:json)?\s*", "", text)
        text = re.sub(r"\s*```$", "", text)
    start = text.find("{")
    end = text.rfind("}")
    if start == -1 or end == -1 or end <= start:
        return None
    try:
        parsed = json.loads(text[start : end + 1])
        return parsed if isinstance(parsed, dict) else None
    except json.JSONDecodeError:
        return None


async def _fetch_gemini_grounded_lineage(
    client: httpx.AsyncClient,
    artist_query: str,
    diagnostics: list[str],
) -> Optional[dict[str, Any]]:
    """
    Use Gemini API + Google Search grounding (site:allmusic.com / en.wikipedia.org)
    when GEMINI_API_KEY is set on Cloud Run.
    """
    api_key = os.getenv("GEMINI_API_KEY", "").strip()
    if not api_key:
        diagnostics.append("gemini: disabled (GEMINI_API_KEY not set)")
        return None

    model = os.getenv("GEMINI_MODEL", "gemini-3.5-flash-lite").strip() or "gemini-3.5-flash-lite"
    prompt = (
        f"Research the musical lineage of the artist '{artist_query}' using Google Search across "
        f"site:allmusic.com and site:en.wikipedia.org. Find their AllMusic artist profile URL "
        f"(https://www.allmusic.com/artist/...) and verified lists of:\n"
        f"- similar_to (artists similar to {artist_query})\n"
        f"- influenced_by (artists who influenced {artist_query})\n"
        f"- followers (artists influenced by / following {artist_query})\n"
        f"- associated_with (band members, side projects, collaborators, associated acts)\n\n"
        f"Return ONLY a valid JSON object with exact keys: "
        f'"artist" (string), "url" (string), "similar_to" (array of strings), '
        f'"influenced_by" (array of strings), "followers" (array of strings), '
        f'"associated_with" (array of strings). '
        f"Do not fabricate artists or URLs; leave a list empty if unverified."
    )

    use_vertex = os.getenv("USE_VERTEX_AI", "").strip().lower() in {"1", "true", "yes"}
    endpoint = (
        f"{VERTEX_EXPRESS_BASE_URL}/{model}:generateContent"
        if use_vertex
        else f"{GEMINI_API_BASE_URL}/{model}:generateContent"
    )
    provider_label = "vertex-express" if use_vertex else "gemini"

    body = {
        "contents": [{"role": "user", "parts": [{"text": prompt}]}],
        "tools": [{"google_search": {}}],
        "generationConfig": {"temperature": 0.2},
    }

    try:
        resp = await client.post(
            endpoint,
            headers={
                "Content-Type": "application/json",
                "x-goog-api-key": api_key,
            },
            json=body,
            timeout=30.0,
        )
        if resp.status_code != 200:
            err_msg = ""
            try:
                err_msg = str((resp.json().get("error") or {}).get("message") or "").strip()
            except Exception:
                err_msg = resp.text[:160].strip()
            diagnostics.append(f"{provider_label}:{model} HTTP {resp.status_code}: {err_msg}")
            logger.warning("Gemini grounded search (%s) returned HTTP %s: %s", provider_label, resp.status_code, err_msg)
            return None

        data = resp.json()
        candidates = data.get("candidates") or []
        if not candidates:
            diagnostics.append("gemini: 0 candidates")
            return None

        parts = ((candidates[0].get("content") or {}).get("parts")) or []
        combined_text = "\n".join(str(p.get("text", "")) for p in parts if isinstance(p, dict))
        parsed = _extract_json_object(combined_text)
        if not parsed:
            diagnostics.append("gemini: response did not contain JSON")
            return None

        def _string_list(key: str) -> list[str]:
            val = parsed.get(key)
            if not isinstance(val, list):
                return []
            return [str(x).strip() for x in val if isinstance(x, (str, int, float)) and str(x).strip()]

        url = str(parsed.get("url") or "").strip()
        if url and not url.startswith(("http://", "https://")):
            url = ""

        result = {
            "artist": str(parsed.get("artist") or "").strip(),
            "url": url,
            "similar_to": _string_list("similar_to"),
            "influenced_by": _string_list("influenced_by"),
            "followers": _string_list("followers"),
            "associated_with": _string_list("associated_with"),
        }
        diagnostics.append(
            f"gemini: ok similar={len(result['similar_to'])} influenced_by={len(result['influenced_by'])} "
            f"followers={len(result['followers'])} associated={len(result['associated_with'])}"
        )
        return result
    except Exception as exc:
        diagnostics.append(f"gemini error: {exc}")
        return None


def _get_cached(key: str) -> Optional[AllMusicRelatedResponse]:
    entry = response_cache.get(key)
    if not entry:
        return None
    ts, value = entry
    if time.monotonic() - ts > CACHE_TTL_SECONDS:
        response_cache.pop(key, None)
        return None
    return value


def _put_cached(key: str, value: AllMusicRelatedResponse) -> None:
    if len(response_cache) >= MAX_CACHE_ENTRIES:
        oldest_key = min(response_cache, key=lambda k: response_cache[k][0])
        response_cache.pop(oldest_key, None)
    response_cache[key] = (time.monotonic(), value)


async def _fetch_hybrid_lineage(
    artist_query: str,
    bypass_cache: bool = False,
) -> tuple[AllMusicRelatedResponse, list[str]]:
    assert http_client is not None
    diagnostics: list[str] = []
    cache_key = artist_query.casefold()

    if not bypass_cache:
        cached = _get_cached(cache_key)
        if cached:
            return cached, ["cache: hit"]

    # Step 1: Run Wikidata direct lookup and optional Gemini Google Search grounding in parallel.
    wd_task = asyncio.create_task(_fetch_wikidata_artist(http_client, artist_query, diagnostics))
    gemini_task = asyncio.create_task(_fetch_gemini_grounded_lineage(http_client, artist_query, diagnostics))

    wd_data = await wd_task
    canonical_name = wd_data.get("artist") or artist_query
    qid = wd_data.get("qid")
    mbid = wd_data.get("mbid")

    # Step 2: Run Wikidata SPARQL followers, MusicBrainz artist relations, and ListenBrainz similar in parallel.
    followers_task = (
        asyncio.create_task(_fetch_wikidata_followers(http_client, qid, canonical_name, diagnostics))
        if qid
        else None
    )
    mb_task = asyncio.create_task(
        _fetch_musicbrainz_relations(http_client, canonical_name, mbid, diagnostics)
    )
    lb_task = (
        asyncio.create_task(_fetch_listenbrainz_similar(http_client, mbid, canonical_name, diagnostics))
        if mbid
        else None
    )

    mb_data = await mb_task
    # If MusicBrainz resolved an MBID or QID that Wikidata didn't have, run the remaining enrichments.
    if not mbid and mb_data.get("mbid"):
        mbid = mb_data["mbid"]
        lb_task = asyncio.create_task(
            _fetch_listenbrainz_similar(http_client, mbid, mb_data.get("artist") or canonical_name, diagnostics)
        )
    if not qid and mb_data.get("wikidata_qid"):
        qid = mb_data["wikidata_qid"]
        followers_task = asyncio.create_task(
            _fetch_wikidata_followers(http_client, qid, mb_data.get("artist") or canonical_name, diagnostics)
        )

    wd_followers = await followers_task if followers_task else []
    lb_similar = await lb_task if lb_task else []
    gemini_data = await gemini_task

    logger.info("Lineage diagnostics for '%s': %s", artist_query, " | ".join(diagnostics))

    if not wd_data and not mb_data and not gemini_data:
        raise HTTPException(
            status_code=404,
            detail=(
                f"No artist lineage found for query '{artist_query}'. "
                f"Diagnostics: {'; '.join(diagnostics)}"
            ),
        )

    final_artist = (
        (gemini_data or {}).get("artist")
        or wd_data.get("artist")
        or mb_data.get("artist")
        or artist_query
    )

    raw_allmusic_url = (
        wd_data.get("allmusic_url")
        or mb_data.get("allmusic_url")
        or (gemini_data or {}).get("url")
    )
    if raw_allmusic_url and "allmusic.com/artist/" in raw_allmusic_url.lower():
        base_am = raw_allmusic_url.split("#")[0].rstrip("/")
        final_url = f"{base_am}#relatedArtists"
    else:
        final_url = (
            raw_allmusic_url
            or mb_data.get("musicbrainz_url")
            or (f"https://www.wikidata.org/wiki/{qid}" if qid else "")
            or f"https://www.allmusic.com/search/artists/{quote(final_artist)}"
        )

    similar_to = _dedupe_preserve_order(
        (gemini_data or {}).get("similar_to", []) + lb_similar,
        exclude_artist=final_artist,
        limit=30,
    )
    influenced_by = _dedupe_preserve_order(
        (gemini_data or {}).get("influenced_by", []) + wd_data.get("influenced_by", []),
        exclude_artist=final_artist,
        limit=30,
    )
    followers = _dedupe_preserve_order(
        (gemini_data or {}).get("followers", []) + wd_followers,
        exclude_artist=final_artist,
        limit=30,
    )
    associated_with = _dedupe_preserve_order(
        (gemini_data or {}).get("associated_with", [])
        + mb_data.get("associated_with", [])
        + wd_data.get("associated_with", []),
        exclude_artist=final_artist,
        limit=30,
    )

    response = AllMusicRelatedResponse(
        artist=final_artist,
        url=final_url,
        similar_to=similar_to,
        influenced_by=influenced_by,
        followers=followers,
        associated_with=associated_with,
    )
    _put_cached(cache_key, response)
    return response, diagnostics


@app.get("/health")
async def health() -> dict[str, Any]:
    return {
        "status": "ok",
        "version": "2.2.0",
        "gemini_grounding_enabled": bool(os.getenv("GEMINI_API_KEY", "").strip()),
    }


def _normalize_artist_match_key(name: str) -> str:
    cleaned = re.sub(r"[^a-z0-9\s]", " ", name.casefold())
    tokens = cleaned.split()
    if tokens and tokens[0] == "the" and len(tokens) > 1:
        tokens = tokens[1:]
    return " ".join(tokens)


@app.post("/curate", response_model=CuratePlaylistResponse)
async def curate_playlist(req: CuratePlaylistRequest) -> CuratePlaylistResponse:
    assert http_client is not None
    api_key = os.getenv("GEMINI_API_KEY", "").strip()
    if not api_key:
        raise HTTPException(status_code=503, detail="GEMINI_API_KEY is not configured on this service.")

    target_count = max(1, min(req.target_track_count, 50))
    seed_clean = req.seed_artist.strip()
    seed_match_key = _normalize_artist_match_key(seed_clean) if seed_clean else ""

    pool: list[str] = []
    if req.include_seed_artist and seed_clean:
        pool.append(seed_clean)
    for a in req.artists:
        cleaned = " ".join(a.split()).strip()
        if not cleaned:
            continue
        if not req.include_seed_artist and seed_match_key and _normalize_artist_match_key(cleaned) == seed_match_key:
            continue
        pool.append(cleaned)
    pool = _dedupe_preserve_order(pool, limit=25)

    if not pool:
        raise HTTPException(status_code=400, detail="No artists available to curate tracks for.")

    # Map normalized artist key -> exact canonical artist name from the user's allowed pool.
    allowed_artist_map: dict[str, str] = {}
    for canonical in pool:
        norm = _normalize_artist_match_key(canonical)
        if norm:
            allowed_artist_map[norm] = canonical

    depth_desc = (
        "DEEP CUTS ONLY: lesser-known album tracks, B-sides, and fan-favorite deep cuts. "
        "STRICTLY EXCLUDE top-5 greatest hits and lead radio singles."
        if req.track_depth.lower() == "deep"
        else "POPULAR TRACKS ONLY: well-known hits, signature classics, and widely recognized essential songs."
    )

    mood_map = {
        "high_energy": "HIGH ENERGY ONLY: upbeat, driving, intense, fast-paced, high-energy tracks.",
        "chill": "CHILL ONLY: relaxed, mellow, laid-back, atmospheric, calm tracks.",
        "focus": "FOCUS ONLY: steady, immersive, hypnotic, flowing tracks suitable for concentration.",
        "party": "PARTY ONLY: fun, groovy, danceable, upbeat crowd-pleasing tracks.",
    }
    mood_key = (req.mood or "").strip().lower()
    mood_desc = mood_map.get(mood_key, "Any mood matching these artists naturally.")

    vocal_desc = (
        "INSTRUMENTAL ONLY: STRICTLY genuine instrumental compositions with ZERO lead vocals/singing. "
        "Never select songs with lyrics or karaoke/backing tracks."
        if req.vocal_preference.lower() == "instrumental"
        else "WITH VOCALS ONLY: songs that feature lead vocals/singing (do not select pure instrumentals)."
    )

    setting_desc = (
        "LIVE RECORDINGS ONLY: genuine official live concert performances by these artists. "
        "Include 'live' (and concert/venue if iconic) in search_query."
        if req.recording_setting.lower() == "live"
        else "STUDIO RECORDINGS ONLY: original studio album tracks only (strictly NO live recordings, concerts, or unplugged versions)."
    )

    seed_rule = (
        f"STRICTLY FORBIDDEN: Do NOT include ANY track by '{seed_clean}'."
        if not req.include_seed_artist and seed_clean
        else "Include tracks from the seed artist alongside the other listed artists."
    )

    prompt = (
        f"You are a strict, accuracy-first music curator. Build a verified playlist of up to {target_count} REAL tracks "
        f"performed EXCLUSIVELY by these exact artists: {', '.join(pool)}.\n\n"
        f"HARD RULES (never violate any of these):\n"
        f"1. ALLOWED ARTISTS ONLY: Every track's \"artist\" field MUST be copied verbatim from this exact list: {pool}. "
        f"NEVER include any other artist, solo member not in the list, cover artist, or tribute band.\n"
        f"2. Seed artist rule: {seed_rule}\n"
        f"3. Track selection depth: {depth_desc}\n"
        f"4. Mood: {mood_desc}\n"
        f"5. Vocals: {vocal_desc}\n"
        f"6. Recording type: {setting_desc}\n"
        f"7. Distribute tracks across the listed artists with NO duplicate songs. "
        f"If fewer than {target_count} real tracks by these exact artists truly meet ALL rules, return ONLY those that strictly qualify.\n"
        f"8. Only include REAL, verified songs by those exact artists — never invent titles.\n\n"
        f'Return ONLY a valid JSON object: {{"tracks": [{{"artist": "...", "title": "...", "search_query": "..."}}]}}\n'
        f"Format 'search_query' as '\"<artist>\" \"<title>\" live' for live recordings or '\"<artist>\" \"<title>\" official audio' for studio recordings."
    )

    model = os.getenv("GEMINI_MODEL", "gemini-3.5-flash-lite").strip() or "gemini-3.5-flash-lite"
    use_vertex = os.getenv("USE_VERTEX_AI", "").strip().lower() in {"1", "true", "yes"}
    endpoint = (
        f"{VERTEX_EXPRESS_BASE_URL}/{model}:generateContent"
        if use_vertex
        else f"{GEMINI_API_BASE_URL}/{model}:generateContent"
    )

    body = {
        "contents": [{"role": "user", "parts": [{"text": prompt}]}],
        "tools": [{"google_search": {}}],
        "generationConfig": {"temperature": 0.15},
    }

    resp = await http_client.post(
        endpoint,
        headers={
            "Content-Type": "application/json",
            "x-goog-api-key": api_key,
        },
        json=body,
        timeout=45.0,
    )
    if resp.status_code != 200:
        raise HTTPException(
            status_code=502,
            detail=f"Gemini curation failed with HTTP {resp.status_code}: {resp.text[:200]}",
        )

    data = resp.json()
    candidates = data.get("candidates") or []
    parts = ((candidates[0].get("content") or {}).get("parts")) if candidates else []
    combined_text = "\n".join(str(p.get("text", "")) for p in (parts or []) if isinstance(p, dict))
    parsed = _extract_json_object(combined_text)
    raw_tracks = (parsed or {}).get("tracks") if isinstance(parsed, dict) else None
    if not isinstance(raw_tracks, list):
        raise HTTPException(status_code=502, detail="Curator did not return a valid track list.")

    curated: list[CuratedTrackItem] = []
    seen_keys: set[str] = set()
    for item in raw_tracks:
        if not isinstance(item, dict):
            continue
        raw_artist = " ".join(str(item.get("artist") or "").split()).strip()
        title = " ".join(str(item.get("title") or "").split()).strip()
        if not raw_artist or not title:
            continue

        # STRICT ALLOWLIST: reject any artist not in the user's exact selected pool.
        norm_artist = _normalize_artist_match_key(raw_artist)
        canonical_artist = allowed_artist_map.get(norm_artist)
        if not canonical_artist:
            logger.info("Curate rejected off-list artist: %r (allowed=%s)", raw_artist, pool)
            continue

        if not req.include_seed_artist and seed_match_key and norm_artist == seed_match_key:
            continue

        # Reject obvious studio/live contradictions in returned title
        lower_title = title.casefold()
        if req.recording_setting.lower() == "studio" and any(
            k in lower_title for k in ("(live", "[live", "live at ", "live in ", "live from ", "unplugged")
        ):
            continue
        if req.vocal_preference.lower() == "vocals" and "instrumental" in lower_title:
            continue

        dedupe_key = f"{norm_artist}::{title.casefold()}"
        if dedupe_key in seen_keys:
            continue
        seen_keys.add(dedupe_key)

        default_suffix = "live" if req.recording_setting.lower() == "live" else "official audio"
        search_query = " ".join(str(item.get("search_query") or "").split()).strip()
        if not search_query or norm_artist not in _normalize_artist_match_key(search_query):
            search_query = f'"{canonical_artist}" "{title}" {default_suffix}'

        curated.append(CuratedTrackItem(artist=canonical_artist, title=title, search_query=search_query))
        if len(curated) >= target_count:
            break

    return CuratePlaylistResponse(tracks=curated)


@app.get("/debug", response_model=DebugLineageResponse)
async def debug_lineage(
    artist: str = Query(..., min_length=1, description="Artist name to diagnose"),
) -> DebugLineageResponse:
    cleaned_artist = artist.strip()
    if not cleaned_artist:
        raise HTTPException(status_code=400, detail="Query parameter 'artist' must not be empty.")
    try:
        result, diagnostics = await _fetch_hybrid_lineage(cleaned_artist, bypass_cache=True)
        return DebugLineageResponse(result=result, diagnostics=diagnostics)
    except HTTPException as exc:
        return DebugLineageResponse(result=None, diagnostics=[str(exc.detail)])


@app.get("/allmusic", response_model=AllMusicRelatedResponse)
async def get_allmusic_related(
    artist: str = Query(..., min_length=1, description="Artist name to research"),
) -> AllMusicRelatedResponse:
    cleaned_artist = artist.strip()
    if not cleaned_artist:
        raise HTTPException(status_code=400, detail="Query parameter 'artist' must not be empty.")

    try:
        result, _ = await _fetch_hybrid_lineage(cleaned_artist)
        return result
    except HTTPException:
        raise
    except Exception as exc:
        logger.exception("Unexpected error fetching lineage data for '%s'", cleaned_artist)
        raise HTTPException(status_code=502, detail=f"Failed to retrieve lineage data: {exc}") from exc
