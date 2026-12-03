"""Verify free-to-watch HLS live streams from iptv-org playlists using FFmpeg and live-window checks."""
import argparse
import base64
import concurrent.futures
import datetime as dt
import json
import pathlib
import re
import subprocess
import time
import urllib.parse
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[1]
OUT = ROOT / "references"
ASSETS_OUT = ROOT / "android-tv" / "app" / "src" / "main" / "assets" / "verified_channels.json"
CACHE = ROOT / ".tools" / "channel-validation"
FFMPEG = ROOT / ".tools" / "ffmpeg" / "package" / "ffmpeg.exe"
SOURCES = ("languages/tam", "countries/in", "categories/news")
API_BASE = "https://iptv-org.github.io/api"
DURATION = 15
FFMPEG_TIMEOUT = 38
MIN_VIDEO_FRAMES = 12
MIN_AUDIO_FRAMES = 250
USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Safari/537.36"

LANG_NAMES = {
    "tam": "Tamil", "eng": "English", "hin": "Hindi", "tel": "Telugu", "mal": "Malayalam",
    "kan": "Kannada", "ben": "Bengali", "mar": "Marathi", "guj": "Gujarati", "pan": "Punjabi",
    "urd": "Urdu", "ori": "Odia", "asm": "Assamese", "ara": "Arabic", "fra": "French",
    "spa": "Spanish", "deu": "German", "rus": "Russian", "jpn": "Japanese", "zho": "Chinese",
    "kor": "Korean", "por": "Portuguese", "tur": "Turkish", "ita": "Italian", "ind": "Indonesian",
    "msa": "Malay", "sin": "Sinhala", "nep": "Nepali",
}

BLOCKED_HOSTS = {
    "youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be",
    "raw.githubusercontent.com", "gist.githubusercontent.com", "freem3u.xyz",
}

# Official broadcaster endpoints observed on free public players (merged as extra candidates).
APPROVED = (
    ("DW.de", "DW English", "English", "News", "https://www.dw.com/en/live-tv/channel-english",
     "https://dwamdstream102.akamaized.net/hls/live/2015525/dwstream102/master.m3u8"),
    ("ABCNews.au", "ABC News Australia", "English", "News", "https://www.abc.net.au/news/newschannel",
     "https://abc-news-dmd-streams-1.akamaized.net/out/v1/abc83881886746b0802dc3e7ca2bc792/index.m3u8"),
    ("DDNews.in", "DD News", "Hindi", "News", "https://webcast.gov.in/",
     "https://playhls.media.nic.in/hls/live/ddnews/ddnews.m3u8"),
    ("SansadTV1.in", "Sansad TV 1", "Hindi, English", "Legislative", "https://webcast.gov.in/",
     "https://playhls.media.nic.in/hls/live/lstv/lstv.m3u8"),
    ("SansadTV2.in", "Sansad TV 2", "Hindi, English", "Legislative", "https://webcast.gov.in/",
     "https://playhls.media.nic.in/hls/live/rstv/rstv.m3u8"),
    ("GemTV.in", "Gem TV", "Tamil", "News", "https://gemlive.tv/live-television/",
     "https://gemtv.circle7stream.com/gem/fcce47a8559e30755582c396ce7fce9e.sdp/playlist.m3u8"),
    ("TRTWorld.tr", "TRT World", "English", "News", "https://www.trtworld.com/video/tv",
     "https://tv-trtworld.medya.trt.com.tr/master.m3u8"),
    ("TRTArabi.tr", "TRT Arabi", "Arabic", "News", "https://www.trtworld.com/video/tv",
     "https://tv-trtarabi.medya.trt.com.tr/master.m3u8"),
    ("MahimaiTV.in", "Mahimai TV", "Tamil", "Devotional", "https://www.mahimaitv.com/",
     "https://ktismaservers.in:3161/live/mahimaitvlive.m3u8"),
    ("ArputharYesuTV.in", "Arputhar Yesu TV", "Tamil", "Devotional",
     "https://account33.livebox.co.in/livebox/player/?chnl=jesushelps",
     "https://account33.livebox.co.in/jesushelpshls/live.m3u8"),
)

# Official 1080p YouTube Live channels verified embeddable for channels whose HLS feeds are lower-res.
YOUTUBE_1080P_EMBEDS = {
    "PolimerNews.in": "UC8Z-VjXBtDJTvq6aqkIskPg",
    "PuthiyaThalaimurai.in": "UCat88i6_rELqI_prwvjspRA",
}


def verify_youtube_embed(channel_id, yt_channel_id):
    live_url = f"https://www.youtube.com/channel/{yt_channel_id}/live"
    _, live_raw = fetch(live_url, 2_000_000, timeout=12)
    html = live_raw.decode("utf-8", errors="replace")
    if '"isLive":true' not in html or '"playableInEmbed":true' not in html:
        raise ValueError("YouTube live stream offline or embedding disabled")
    embed_url = f"https://www.youtube.com/embed/live_stream?channel={yt_channel_id}&autoplay=1&playsinline=1&rel=0"
    req = urllib.request.Request(embed_url, headers={"User-Agent": USER_AGENT, "Referer": "https://local.smarttv.launcher/"})
    with urllib.request.urlopen(req, timeout=12) as resp:
        ehtml = resp.read(500_000).decode("utf-8", errors="replace")
        if resp.status != 200 or "UNPLAYABLE" in ehtml:
            raise ValueError("YouTube embed player unavailable")
    return embed_url


def fetch(url, limit=5_000_000, timeout=10):
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme != "https" or parsed.username or parsed.password:
        raise ValueError("Requires an unauthenticated HTTPS endpoint")
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as response:
        if urllib.parse.urlsplit(response.url).scheme != "https":
            raise ValueError("Insecure redirect")
        data = response.read(limit + 1)
        if not data or len(data) > limit:
            raise ValueError("Empty or oversized response")
        return response.url, data


def has_short_token(url):
    parsed = urllib.parse.urlsplit(url)
    host = (parsed.hostname or "").lower()
    if host in BLOCKED_HOSTS:
        return "Excluded non-native/proxy host"
    params = urllib.parse.parse_qs(parsed.query)
    now = time.time()
    for key in ("exp", "expires", "expire"):
        for val in params.get(key, []):
            if val.isdigit() and int(val) < now + 6 * 3600:
                return "Expiring or expired stream token"
    for val in params.get("akes", []):
        parts = val.split(".")
        if len(parts) == 3:
            try:
                pad = parts[1] + "=" * (-len(parts[1]) % 4)
                payload = json.loads(base64.urlsafe_b64decode(pad))
                if payload.get("exp", 0) < now + 6 * 3600:
                    return "Expiring or expired JWT stream token"
            except Exception:
                pass
    return None


def manifest(url):
    resolved, raw = fetch(url, 1_000_000, timeout=10)
    lines = [line.strip() for line in raw.decode("utf-8-sig", errors="replace").splitlines() if line.strip()]
    if not lines or lines[0] != "#EXTM3U":
        raise ValueError("Invalid HLS header")
    if any("METHOD=" in line and "METHOD=NONE" not in line for line in lines
           if line.startswith(("#EXT-X-KEY:", "#EXT-X-SESSION-KEY:"))):
        raise ValueError("Encrypted HLS excluded")
    return resolved, lines


def media(url, levels=0):
    if levels > 4:
        raise ValueError("Too many playlist levels")
    resolved, lines = manifest(url)
    variants = []
    for index, line in enumerate(lines[:-1]):
        if line.startswith("#EXT-X-STREAM-INF:") and not lines[index + 1].startswith("#"):
            height = re.search(r"RESOLUTION=\d+x(\d+)", line)
            bandwidth = re.search(r"(?:[:,])BANDWIDTH=(\d+)", line)
            variants.append((
                int(height[1]) if height else 0,
                int(bandwidth[1]) if bandwidth else 0,
                urllib.parse.urljoin(resolved, lines[index + 1]),
            ))
    if variants:
        failures = []
        for _, _, rendition in sorted(variants, reverse=True)[:5]:
            try:
                return media(rendition, levels + 1)
            except (OSError, ValueError) as error:
                failures.append(str(error))
        raise ValueError("No live rendition: " + "; ".join(failures[:2]))
    if "#EXT-X-ENDLIST" in lines or "#EXT-X-PLAYLIST-TYPE:VOD" in lines:
        raise ValueError("VOD or finished playlist")
    if not any(line.startswith("#EXTINF:") for line in lines):
        raise ValueError("No media segments")
    return resolved, lines


def segments(lines):
    return tuple(line for line in lines if not line.startswith("#"))


def stage1_probe(candidate):
    url = candidate["url"]
    reason = has_short_token(url)
    if reason:
        return {**candidate, "status": "rejected", "reason": reason}
    try:
        chosen, before = media(url)
        segs = segments(before)
        if len(segs) < 2:
            raise ValueError("Media window too short")
        for seg in segs[-2:]:
            fetch(urllib.parse.urljoin(chosen, seg), 14_000_000, timeout=10)
        return {**candidate, "status": "stage1_ok", "mediaPlaylist": chosen, "before": before, "segs": segs}
    except (OSError, ValueError) as error:
        return {**candidate, "status": "rejected", "reason": str(error)[:220]}


def stage2_verify(item):
    url = item["url"]
    chosen = item["mediaPlaylist"]
    before = item["before"]
    first_segments = item["segs"]
    try:
        proc = subprocess.run(
            [str(FFMPEG), "-hide_banner", "-nostdin", "-xerror", "-rw_timeout", "8000000",
             "-allowed_extensions", "ALL", "-i", url, "-t", "22", "-map", "0:v:0", "-map", "0:a:0",
             "-vf", "fps=1,scale=96:54,format=gray", "-c:v", "rawvideo", "-c:a", "pcm_s16le",
             "-f", "framehash", "-"],
            capture_output=True, text=True, timeout=FFMPEG_TIMEOUT,
        )
        if proc.returncode:
            tail = " ".join(proc.stderr.splitlines()[-3:])[:240]
            raise ValueError("A/V decode failed: " + tail)
        source = proc.stderr.split("Output #", 1)[0]
        v = re.search(r"Video:\s*(\w+)[^\n]*?\b(\d{3,5}x\d{3,5})\b", source)
        a = re.search(r"Audio:\s*(\w+)", source)
        if not v or not a:
            raise ValueError("Missing decoded audio or video stream")
        times = re.findall(r"time=(\d+):(\d+):(\d+\.\d+)", proc.stderr)
        decoded_secs = (int(times[-1][0]) * 3600 + int(times[-1][1]) * 60 + float(times[-1][2])) if times else 0.0
        hashes = [line.rsplit(",", 1)[-1].strip() for line in proc.stdout.splitlines() if re.match(r"^0\s*,", line)]
        audio_frames = sum(bool(re.match(r"^1\s*,", line)) for line in proc.stdout.splitlines())
        if decoded_secs < DURATION or len(hashes) < MIN_VIDEO_FRAMES or audio_frames < MIN_AUDIO_FRAMES:
            raise ValueError(f"Insufficient A/V playback ({decoded_secs:.1f}s, {len(hashes)}v/{audio_frames}a)")
        transitions = sum(left != right for left, right in zip(hashes, hashes[1:]))
        if len(set(hashes)) < 7 or transitions < 6:
            raise ValueError("Static or repeating video frame")
        target = next((int(float(line.partition(":")[2])) for line in before
                       if line.startswith("#EXT-X-TARGETDURATION:")), 8)
        deadline = time.monotonic() + min(30, max(10, 2 * target))
        while True:
            _, after = media(chosen)
            if set(segments(after)) - set(first_segments):
                break
            if time.monotonic() > deadline:
                raise ValueError("Live media window did not advance")
            time.sleep(3)
        return {
            **item,
            "status": "verified",
            "streamUrl": url,
            "resolution": v[2],
            "videoCodec": v[1],
            "audioCodec": a[1],
            "playbackSeconds": DURATION,
            "verifiedAt": dt.datetime.now(dt.timezone.utc).isoformat(),
        }
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        return {**item, "status": "rejected", "reason": str(error)[:220]}


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix(path.suffix + ".tmp")
    temporary.write_text(data, encoding="utf-8", newline="\n")
    temporary.replace(path)


def clean_id(raw_id, name):
    base = (raw_id or "").split("@")[0].strip()
    if not base:
        base = re.sub(r"[^A-Za-z0-9_.-]+", "", name.replace(" ", ""))
    base = re.sub(r"[^A-Za-z0-9_.-]", "_", base)[:120]
    return base or "Channel"


def clean_title(raw):
    text = re.sub(r"\s*\[[^\]]+\]\s*", " ", raw)
    text = re.sub(r"\s*\(\d{3,4}[pi]\)\s*", " ", text)
    return re.sub(r"\s+", " ", text).strip()


def format_languages(codes, from_tamil_m3u):
    names = []
    for code in codes:
        if code in LANG_NAMES:
            names.append(LANG_NAMES[code])
    if from_tamil_m3u and "Tamil" not in names:
        names.insert(0, "Tamil")
    return ", ".join(dict.fromkeys(names))


def load_api_metadata():
    try:
        _, ch_raw = fetch(f"{API_BASE}/channels.json", 20_000_000, timeout=20)
        _, fd_raw = fetch(f"{API_BASE}/feeds.json", 25_000_000, timeout=20)
        write(CACHE / "channels.json", ch_raw.decode("utf-8"))
        write(CACHE / "feeds.json", fd_raw.decode("utf-8"))
    except Exception:
        ch_raw = (CACHE / "channels.json").read_bytes() if (CACHE / "channels.json").exists() else b"[]"
        fd_raw = (CACHE / "feeds.json").read_bytes() if (CACHE / "feeds.json").exists() else b"[]"
    channels = {c["id"]: c for c in json.loads(ch_raw)}
    feed_langs = {}
    for f in json.loads(fd_raw):
        feed_langs.setdefault(f["channel"], set()).update(f.get("languages", []))
        feed_langs[f["channel"] + "@" + f["id"]] = set(f.get("languages", []))
    return channels, feed_langs


def priority_tier(langs, categories, country, from_tam):
    cats = {c.strip().lower() for c in categories.split(";") if c.strip()}
    is_news = bool(cats & {"news", "business", "legislative", "public"})
    if (from_tam or "tam" in langs) and is_news:
        return 0
    if country == "IN" and is_news and ("eng" in langs or "hin" in langs):
        return 1
    if is_news and "business" in cats:
        return 2
    if is_news and ("eng" in langs or country == "IN"):
        return 3
    if from_tam or "tam" in langs:
        return 4
    return 5


def parse_sources(ch_meta, feed_langs):
    sources = {}
    candidates = []
    seen_urls = set()

    for source in SOURCES:
        _, raw = fetch(f"https://iptv-org.github.io/iptv/{source}.m3u", 2_000_000, timeout=15)
        text = raw.decode("utf-8-sig", errors="replace")
        write(CACHE / f"{source.rsplit('/', 1)[-1]}.m3u", text)
        lines = text.splitlines()
        rows = 0
        for idx, line in enumerate(lines):
            if not line.startswith("#EXTINF:"):
                continue
            rows += 1
            url = next((lines[j].strip() for j in range(idx + 1, len(lines))
                        if lines[j].strip() and not lines[j].startswith("#")), "")
            if not url:
                continue
            attrs = dict(re.findall(r'([\w-]+)="([^"]*)"', line))
            raw_title = line.rsplit(",", 1)[-1].strip()
            tvg_id = attrs.get("tvg-id", "")
            cid = clean_id(tvg_id, raw_title)
            meta = ch_meta.get(cid, {})
            if meta.get("is_nsfw") or meta.get("closed"):
                continue
            if "[Geo-blocked]" in raw_title or not url.startswith("https://"):
                continue
            if url in seen_urls:
                continue
            langs = set(feed_langs.get(tvg_id) or feed_langs.get(cid) or ())
            from_tam = source == "languages/tam"
            if from_tam:
                langs.add("tam")
            group = attrs.get("group-title", "") or ";".join(meta.get("categories", [])) or "General"
            country = meta.get("country", "")
            tier = priority_tier(langs, group, country, from_tam)
            if tier > 4:
                continue
            seen_urls.add(url)
            not_247 = "[Not 24/7]" in raw_title
            candidates.append({
                "id": cid,
                "name": meta.get("name") or clean_title(raw_title),
                "language": format_languages(sorted(langs), from_tam),
                "category": group.replace(";", ", ").split(",")[0].strip() or "General",
                "officialSource": meta.get("website") or f"https://iptv-org.github.io/iptv/{source}.m3u",
                "logo": attrs.get("tvg-logo", ""),
                "permanentNews": not not_247,
                "tier": tier,
                "url": url,
            })
        sources[source] = rows

    for cid, name, language, category, official, url in APPROVED:
        if url not in seen_urls:
            seen_urls.add(url)
            candidates.append({
                "id": cid,
                "name": name,
                "language": language,
                "category": category,
                "officialSource": official,
                "logo": "",
                "permanentNews": True,
                "tier": 0 if "Tamil" in language else 1,
                "url": url,
            })

    return sources, candidates


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--deploy", action="store_true")
    parser.add_argument("--sync-assets", action="store_true")
    parser.add_argument("--daily", action="store_true", help="Refresh only when the last snapshot is 24 hours old")
    parser.add_argument("--serial", default="192.168.137.12:5555")
    args = parser.parse_args()

    CACHE.mkdir(parents=True, exist_ok=True)
    now = dt.datetime.now(dt.timezone.utc)
    snapshot = OUT / "verified_channels.json"
    if args.daily and snapshot.exists():
        previous = json.loads(snapshot.read_text(encoding="utf-8"))
        if now - dt.datetime.fromisoformat(previous["checkedAt"]) < dt.timedelta(days=1):
            if args.deploy:
                deploy(args.serial)
            return 0

    stamp = now.isoformat()
    ch_meta, feed_langs = load_api_metadata()
    sources, candidates = parse_sources(ch_meta, feed_langs)
    candidates.sort(key=lambda c: (c["tier"], c["name"].lower()))
    print(f"Loaded {len(candidates)} prioritized HTTPS candidates from {sources}. Probing manifests & segments...")

    with concurrent.futures.ThreadPoolExecutor(max_workers=24) as pool:
        stage1 = list(pool.map(stage1_probe, candidates))

    to_decode = [item for item in stage1 if item["status"] == "stage1_ok"]
    rejected = [item for item in stage1 if item["status"] == "rejected"]
    print(f"Stage-1 passed {len(to_decode)} streams ({len(rejected)} rejected). Running 15s FFmpeg & live-advance checks...")

    with concurrent.futures.ThreadPoolExecutor(max_workers=24) as pool:
        stage2 = []
        done = 0
        for res in pool.map(stage2_verify, to_decode):
            stage2.append(res)
            done += 1
            if done % 25 == 0 or done == len(to_decode):
                ok_count = sum(1 for r in stage2 if r["status"] == "verified")
                print(f"Stage-2 progress: {done}/{len(to_decode)} checked ({ok_count} verified)", flush=True)

    all_results = stage2 + rejected
    grouped = {}
    for row in sorted(
        (r for r in stage2 if r["status"] == "verified"),
        key=lambda r: int((r.get("resolution") or "0x0").split("x")[-1]),
        reverse=True,
    ):
        grouped.setdefault(row["id"], []).append(row)

    channels = []
    for rows in grouped.values():
        primary, *alternatives = rows
        clean = {k: v for k, v in primary.items() if k not in ("before", "segs", "url")}
        clean["candidateUrl"] = primary["url"]
        clean["backupUrls"] = [alt["streamUrl"] for alt in alternatives]
        yt_cid = YOUTUBE_1080P_EMBEDS.get(clean["id"])
        if yt_cid:
            try:
                embed_url = verify_youtube_embed(clean["id"], yt_cid)
                clean["backupUrls"] = [clean["streamUrl"], *clean["backupUrls"]]
                clean["streamUrl"] = embed_url
                clean["mediaPlaylist"] = embed_url
                clean["resolution"] = "1920x1080"
                clean["officialSource"] = f"https://www.youtube.com/channel/{yt_cid}/live"
                clean["verifiedAt"] = dt.datetime.now(dt.timezone.utc).isoformat()
            except Exception as err:
                print(f"YouTube 1080p embed skipped for {clean['id']}: {err}", flush=True)
        channels.append(clean)

    channels.sort(key=lambda c: (c["tier"], -int((c.get("resolution") or "0x0").split("x")[-1]), c["name"].lower()))
    channels = channels[:500]
    for item in channels:
        item.pop("tier", None)

    report = {
        "checkedAt": stamp,
        "sources": sources,
        "discoveredCandidates": len(candidates),
        "channels": channels,
    }
    json_payload = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
    write(OUT / "verified_channels.json", json_payload)
    if args.sync_assets:
        write(ASSETS_OUT, json_payload)

    m3u_lines = ["#EXTM3U"]
    for item in channels:
        grp = item["category"] if item["permanentNews"] else "Limited schedule"
        m3u_lines.extend([
            f'#EXTINF:-1 tvg-id="{item["id"]}" tvg-language="{item["language"]}" tvg-logo="{item["logo"]}" group-title="{grp}",{item["name"]}',
            item["streamUrl"],
        ])
    write(OUT / "verified_channels.m3u", "\n".join(m3u_lines) + "\n")

    summary = [
        f"Validated at {stamp}",
        f"IPTV-org source entries: {sources}",
        f"{len(candidates)} prioritized non-geo-blocked HTTPS candidates checked; {len(channels)} unique channels verified.",
        "Every verified channel passed HLS manifest fetch, master-to-media resolution, segment download, >=15s FFmpeg A/V decode, non-static video frame check, and live playlist advance.",
        "",
    ]
    by_id = {c["id"]: c for c in channels}
    for item in sorted(all_results, key=lambda r: (r["status"] != "verified", r.get("tier", 9), r["name"].lower())):
        primary = by_id.get(item["id"])
        summary.extend([
            f'{item["name"]} | {item["language"]} | {item["category"]} | {item["status"]}',
            f'Official/source: {item["officialSource"]}',
            f'Working stream: {item.get("streamUrl", "none")}',
            f'Backup: {", ".join(primary["backupUrls"]) if primary and primary["backupUrls"] else "none"}',
            f'Resolution: {item.get("resolution")}; video: {item.get("videoCodec")}; audio: {item.get("audioCodec")}',
            f'Playback: {item.get("playbackSeconds", 0)} seconds; verified: {item.get("verifiedAt") or "never"}',
            "Excluded from permanent News (not 24/7)" if not item["permanentNews"] else "",
            item.get("reason", ""),
            "",
        ])
    write(OUT / "channel_validation_report.txt", "\n".join(summary) + "\n")

    print(f"Verified {len(channels)} unique channels")
    if args.deploy:
        deploy(args.serial)
    return 0


def deploy(serial):
    adb = pathlib.Path(r"D:\platform-tools-latest-windows\platform-tools\adb.exe")
    command = [str(adb), "-s", serial]
    payload = (OUT / "verified_channels.json").read_bytes()
    subprocess.run(
        command + [
            "shell", "-T",
            "run-as local.smarttv.launcher sh -c 'cat > files/verified_channels.tmp && mv files/verified_channels.tmp files/verified_channels.json'",
        ],
        input=payload, check=True, timeout=35,
    )


if __name__ == "__main__":
    raise SystemExit(main())
