#!/usr/bin/env python3
"""Pretend TubeArchivist (8000), Jellyfin (8096) and JRWI archiver (8090), with made-up contents.

Every request goes to requests.log, so what the app asks for can be counted.
"""
import json
import os
import re
import subprocess
import sys
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

from PIL import Image, ImageDraw, ImageFont

DIR = sys.argv[1]
os.makedirs(DIR, exist_ok=True)
LOG = open(f"{DIR}/requests.log", "a", buffering=1)
NS = uuid.UUID("12345678-1234-5678-1234-567812345678")


def uid(name):
    return uuid.uuid5(NS, name).hex


def dashed(name):
    return str(uuid.uuid5(NS, name))


# ---------------------------------------------------------------- pictures and media

def font(size):
    for path in ("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",):
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def picture(name, size, colors, text, noise=False):
    path = f"{DIR}/{name}"
    if os.path.exists(path):
        return path
    w, h = size
    top, bottom = colors
    strip = Image.new("RGB", (1, 256))
    for y in range(256):
        t = y / 255
        strip.putpixel((0, y), tuple(int(a + (b - a) * t) for a, b in zip(top, bottom)))
    image = strip.resize(size)
    if noise:
        grain = Image.effect_noise((w // 2, h // 2), 90).resize(size).convert("RGB")
        image = Image.blend(image, grain, 0.35)
    draw = ImageDraw.Draw(image)
    draw.ellipse((w * 0.62, h * 0.12, w * 0.62 + h * 0.5, h * 0.62), fill=tuple(min(255, c + 60) for c in top))
    f = font(max(14, h // 9))
    draw.text((w * 0.06, h * 0.72), text, fill="white", font=f)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    image.save(path, quality=97 if noise else 88)
    return path


def run(*args):
    subprocess.run(args, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


VIDEO, AUDIO = f"{DIR}/video.mp4", f"{DIR}/audio.mp3"
LENGTH = int(os.environ.get("LENGTH", "60"))
if not os.path.exists(VIDEO):
    run("ffmpeg", "-y", "-f", "lavfi", "-i", f"testsrc2=size=640x360:rate=24:duration={LENGTH}",
        "-f", "lavfi", "-i", f"sine=frequency=330:duration={LENGTH}", "-c:v", "libx264", "-preset", "veryfast",
        "-pix_fmt", "yuv420p", "-b:v", "900k", *(["-c:a", "libopus", "-ar", "48000", "-strict", "-2"] if os.environ.get("OPUS") else ["-c:a", "aac"]), "-shortest", "-movflags", "+faststart", VIDEO)
    run("ffmpeg", "-y", "-f", "lavfi", "-i", f"sine=frequency=220:duration={LENGTH}", "-b:a", "96k", AUDIO)

# ---------------------------------------------------------------- TubeArchivist's contents

CHANNELS = [
    ("UCharbourworkshop0000001"[:24], "Harbour Workshop", (20, 90, 120), (10, 30, 50), True),
    ("UCnightradio00000000002a"[:24], "Night Radio", (90, 40, 120), (25, 10, 45), True),
    ("UCfieldnotes00000000003b"[:24], "Field Notes", (60, 120, 50), (15, 40, 20), False),
    ("UClanternfilms000000004c"[:24], "Lantern Films", (150, 90, 30), (50, 25, 10), True),
]
VIDEOS = [
    # id, channel, title, days ago, watched, position, type
    ("hw_boat0001", 0, "Rebuilding a wooden dinghy, part 1", 1, False, 25, "videos"),
    ("hw_boat0002", 0, "Rebuilding a wooden dinghy, part 2", 2, False, 0, "videos"),
    ("hw_knots003", 0, "Five knots worth knowing", 9, True, 0, "videos"),
    ("hw_short004", 0, "Sharpening a chisel in a minute", 12, False, 0, "shorts"),
    ("nr_static05", 1, "The station that never signed off", 1, False, 0, "videos"),
    ("nr_waves006", 1, "Shortwave for beginners", 5, False, 12, "videos"),
    ("nr_live0007", 1, "Late night stream: letters and requests", 6, False, 0, "streams"),
    ("fn_marsh008", 2, "A year in the salt marsh", 3, True, 0, "videos"),
    ("fn_owls0009", 2, "Listening for owls", 4, False, 0, "videos"),
    ("lf_road0010", 3, "The Salt Road, episode 2", 7, False, 0, "videos"),
    ("lf_road0011", 3, "The Salt Road, episode 4", 8, False, 0, "videos"),
]
NOW = time.time()
DAY = 86400
WATCH = {v[0]: {"watched": v[4], "position": v[5]} for v in VIDEOS}
SUBSCRIBED = {c[0]: c[4] for c in CHANNELS}


def iso(days, seconds=True):
    return time.strftime("%Y-%m-%dT%H:%M:%S+00:00" if seconds else "%Y-%m-%d", time.gmtime(NOW - days * DAY))


def ta_channel(i):
    cid, name, top, bottom, _ = CHANNELS[i]
    return {
        "channel_id": cid, "channel_name": name, "channel_subs": 12000 * (i + 1),
        "channel_subscribed": SUBSCRIBED[cid], "channel_active": True,
        "channel_description": f"{name}: a made-up channel for trying the app out.",
        "channel_thumb_url": f"/cache/channels/{cid}_thumb.jpg",
        "channel_banner_url": f"/cache/channels/{cid}_banner.jpg",
        "channel_tvart_url": f"/cache/channels/{cid}_tvart.jpg",
        "channel_last_refresh": iso(1), "channel_overwrites": {},
    }


def ta_video(v):
    vid, ch, title, days, _, _, kind = v
    w = WATCH[vid]
    player = {"watched": w["watched"], "duration": LENGTH, "duration_str": "1m"}
    if w["position"] and not w["watched"]:
        player |= {"position": w["position"], "progress": w["position"] / LENGTH * 100}
    return {
        "youtube_id": vid, "title": title, "active": True, "vid_type": kind,
        "description": f"{title}.\n\nMade up for trying the app out. Chapters:\n0:00 Start\n0:30 The rest",
        "published": iso(days + 3, False), "date_downloaded": int(NOW - days * DAY),
        "media_size": os.path.getsize(VIDEO), "vid_thumb_url": f"/cache/videos/{vid[0].lower()}/{vid}.jpg",
        "media_url": f"/media/{CHANNELS[ch][0]}/{vid}.mp4", "comment_count": 2,
        "channel": ta_channel(ch), "player": player,
        "stats": {"view_count": 5300 + days * 811, "like_count": 410, "dislike_count": 3},
        "sponsorblock": {"is_enabled": False}, "tags": ["made up"], "category": ["Education"],
        "streams": [{"type": "video", "index": 0, "codec": "h264", "width": 640, "height": 360, "bitrate": 900000},
                    {"type": "audio", "index": 1, "codec": "aac", "bitrate": 128000}],
        "subtitles": [], "vid_last_refresh": iso(0),
        "playlist": [p for p, x in PLAYLISTS.items() if vid in x["videos"]],
    }


PLAYLISTS = {
    "PLevenings000000000000000000000001": {"name": "Quiet evenings", "type": "regular", "channel": 1,
                                           "videos": ["nr_static05", "nr_waves006", "nr_live0007"]},
    "TA_playlist_watchlater": {"name": "Watch Later", "type": "custom", "channel": None,
                               "videos": ["hw_boat0001", "nr_static05", "fn_marsh008", "fn_owls0009"]},
}


def ta_playlist(pid):
    p = PLAYLISTS[pid]
    titles = {v[0]: v[2] for v in VIDEOS}
    ch = p["channel"]
    return {
        "playlist_id": pid, "playlist_name": p["name"], "playlist_type": p["type"], "playlist_active": True,
        "playlist_channel": CHANNELS[ch][1] if ch is not None else None,
        "playlist_channel_id": CHANNELS[ch][0] if ch is not None else None,
        "playlist_description": "A made-up playlist.", "playlist_subscribed": p["type"] == "regular",
        "playlist_thumbnail": f"/cache/playlists/{pid}.jpg", "playlist_last_refresh": iso(1),
        "playlist_sort_order": "top",
        "playlist_entries": [{"youtube_id": v, "title": titles[v], "uploader": "", "idx": i, "downloaded": True}
                             for i, v in enumerate(p["videos"])],
    }


def paged(items, query, size=12):
    page = int(query.get("page", ["1"])[0] or 1)
    last = max(1, (len(items) + size - 1) // size)
    return {"data": items[(page - 1) * size:page * size],
            "paginate": {"current_page": page, "last_page": last, "total_hits": len(items), "page_size": size}}


def ta(handler, path, query, body):
    # What the app keeps for offline mode starts with these, so all of that waits
    while flag("hold_playlists") is not None and path.startswith("/api/playlist"):
        time.sleep(1)
    q = lambda k: query.get(k, [None])[0]
    if path.startswith("/cache/"):
        return ta_picture(handler, path)
    if handler.headers.get("Authorization") != "Token ta-token":
        return handler.json({"detail": "no token"}, 403)
    m = re.fullmatch(r"/api/video/([^/]+)/(\w+)?/?", path)
    if path == "/api/ping/":
        return handler.json({"response": "pong", "user": 1, "version": "v0.6.1", "ta_update": {}})
    if path == "/api/video/":
        found = [v for v in VIDEOS]
        if q("channel"):
            found = [v for v in found if CHANNELS[v[1]][0] == q("channel")]
        if q("playlist"):
            found = [v for v in found if v[0] in PLAYLISTS.get(q("playlist"), {"videos": []})["videos"]]
        if q("type"):
            found = [v for v in found if v[6] == q("type")]
        if q("watch") == "continue":
            found = [v for v in found if WATCH[v[0]]["position"] and not WATCH[v[0]]["watched"]]
        elif q("watch") == "unwatched":
            found = [v for v in found if not WATCH[v[0]]["watched"]]
        elif q("watch") == "watched":
            found = [v for v in found if WATCH[v[0]]["watched"]]
        found.sort(key=lambda v: v[3], reverse=q("order") == "asc")
        return handler.json(paged([ta_video(v) for v in found], query))
    if m:
        vid, part = m.groups()
        v = next((v for v in VIDEOS if v[0] == vid), None)
        if v is None:
            return handler.json({"error": "not found"}, 404)
        if part == "comment":
            return handler.json([
                {"comment_id": f"{vid}-1", "comment_text": "Watched this twice already.", "comment_author": "@marlow",
                 "comment_likecount": 12, "comment_time_text": "2 days ago", "comment_replies": []},
                {"comment_id": f"{vid}-2", "comment_text": "Lovely light in the last shot.", "comment_author": "@ines",
                 "comment_likecount": 3, "comment_time_text": "1 day ago", "comment_replies": []}] + ([] if flag("hostile") is None else [
                {"comment_id": f"{vid}-h", "comment_text": "<script>alert(1)</script> <img src='http://10.0.2.2:8095/pixel'> javascript:alert(1) "
                 "tel:5550100 intent://x#Intent;end %s %n ${x} ' OR 1=1-- https://example.org/fine", "comment_author": "<b>@mallory</b>",
                 "comment_likecount": 0, "comment_time_text": "1 day ago", "comment_replies": [
                     {"comment_id": f"{vid}-r", "comment_text": "A reply to it.", "comment_author": "@ines", "comment_likecount": 1}]}] + [
                {"comment_id": f"{vid}-m{n}", "comment_text": f"Comment number {n}, about the varnish.", "comment_author": f"@reader{n}",
                 "comment_likecount": 0, "comment_time_text": "3 days ago", "comment_replies": []} for n in range(30)]))
        if part == "similar":
            return handler.json([ta_video(x) for x in VIDEOS if x[1] == v[1] and x[0] != vid])
        if part == "progress":
            if body:
                WATCH[vid]["position"] = body.get("position", 0)
            return handler.json({"youtube_id": vid, "position": WATCH[vid]["position"], "watched": WATCH[vid]["watched"]})
        return handler.json(ta_video(v))
    if path == "/api/watched/":
        if body["id"] in WATCH:
            WATCH[body["id"]] = {"watched": body["is_watched"], "position": 0}
        return handler.json({"message": "ok"})
    if path == "/api/channel/":
        chosen = [i for i in range(len(CHANNELS)) if q("filter") != "subscribed" or SUBSCRIBED[CHANNELS[i][0]]]
        return handler.json(paged([ta_channel(i) for i in chosen], query))
    m = re.fullmatch(r"/api/channel/([^/]+)/(\w+)?/?", path)
    if m:
        cid, part = m.groups()
        i = next((i for i, c in enumerate(CHANNELS) if c[0] == cid), None)
        if i is None:
            return handler.json({"error": "not found"}, 404)
        mine = [v for v in VIDEOS if v[1] == i]
        if part == "nav":
            kinds = {v[6] for v in mine}
            return handler.json({"has_pending": False, "has_ignored": False,
                                 "has_playlists": any(p["channel"] == i for p in PLAYLISTS.values()),
                                 "has_videos": "videos" in kinds, "has_streams": "streams" in kinds,
                                 "has_shorts": "shorts" in kinds})
        if part == "aggs":
            return handler.json({"total_items": {"value": len(mine)},
                                 "total_size": {"value": len(mine) * os.path.getsize(VIDEO)},
                                 "total_duration": {"value": len(mine) * LENGTH}})
        if body and "channel_subscribed" in body:
            SUBSCRIBED[cid] = body["channel_subscribed"]
        return handler.json(ta_channel(i))
    if path == "/api/playlist/":
        found = [p for p, x in PLAYLISTS.items() if q("type") in (None, x["type"])
                 and (q("channel") is None or (x["channel"] is not None and CHANNELS[x["channel"]][0] == q("channel")))]
        return handler.json(paged([ta_playlist(p) for p in found], query))
    m = re.fullmatch(r"/api/playlist/(?:custom/)?([^/]+)/", path)
    if m and m.group(1) in PLAYLISTS:
        return handler.json(ta_playlist(m.group(1)))
    if path == "/api/search/":
        words = re.sub(r"^\w+:", "", q("query") or "").strip().lower()
        return handler.json({"results": {
            "video_results": [ta_video(v) for v in VIDEOS if words and words in v[2].lower()],
            "channel_results": [ta_channel(i) for i, c in enumerate(CHANNELS) if words and words in c[1].lower()],
            "playlist_results": [ta_playlist(p) for p, x in PLAYLISTS.items() if words and words in x["name"].lower()],
            "fulltext_results": []}, "queryType": "simple"})
    if path == "/api/download/":
        if flag("queue_fail") is not None:
            return handler.json({"error": "not up yet"}, 503)
        return handler.json(paged([{"youtube_id": "queued00001", "title": flag("queue_title") or "Waiting to be downloaded",
                                    "channel_name": "Field Notes", "channel_id": CHANNELS[2][0], "duration": "12m",
                                    "published": iso(1, False), "status": "pending", "vid_type": "videos",
                                    "vid_thumb_url": "/cache/videos/q/queued00001.jpg"}]
                                  if (q("filter") or "pending") == "pending" else [], query))
    if path == "/api/user/me/":
        return handler.json({"file_size_unit": "metric"})
    total = {"doc_count": len(VIDEOS), "media_size": 5_400_000_000, "duration": 40000}
    stats = {
        "video": total | {"type_videos": total, "type_shorts": {"doc_count": 1, "media_size": 9_000_000, "duration": 60},
                          "type_streams": {"doc_count": 1, "media_size": 900_000_000, "duration": 7200},
                          "active_true": total, "active_false": {"doc_count": 0}},
        "channel": {"doc_count": 4, "active_true": 4, "subscribed_true": 3},
        "playlist": {"doc_count": 2, "active_true": 2, "subscribed_true": 1},
        "download": {"pending": 1, "ignore": 0, "pending_videos": 1},
        "watch": {"total": {"items": 11}, "watched": {"items": 2, "duration": 9000, "progress": 0.22},
                  "unwatched": {"items": 9, "duration": 31000, "progress": 0.78}},
        "downloadhist": [{"date": iso(d, False), "count": 1 + d % 3, "media_size": 400_000_000} for d in range(6)],
        "biggestchannels": [{"id": c[0], "name": c[1], "doc_count": 4 - i, "duration": 9000 - i * 900,
                             "media_size": 2_000_000_000 - i * 300_000_000} for i, c in enumerate(CHANNELS)],
    }
    m = re.fullmatch(r"/api/stats/(\w+)/", path)
    if m and m.group(1) in stats:
        return handler.json(stats[m.group(1)])
    if path in ("/api/notification/", "/api/task/schedule/", "/api/task/by-name/"):
        return handler.json([])
    if path == "/api/appsettings/config/":
        return handler.json({"subscriptions": {}, "downloads": {}, "application": {}})
    return handler.json({"error": "not found"}, 404)


def ta_picture(handler, path):
    name = path.rsplit("/", 1)[1]
    for i, (cid, title, top, bottom, _) in enumerate(CHANNELS):
        if name == f"{cid}_banner.jpg":
            return handler.file(picture(f"ta/{name}", (1200, 210), (top, bottom), title + " banner"))
        if name == f"{cid}_thumb.jpg":
            return handler.file(picture(f"ta/{name}", (300, 300), (bottom, top), title[:2]))
    for v in VIDEOS:
        if name == f"{v[0]}.jpg":
            _, _, top, bottom, _ = CHANNELS[v[1]]
            return handler.file(picture(f"ta/{name}", (1280, 720), (top, bottom), "TA " + v[2][:26]))
    return handler.file(picture(f"ta/{name}", (1280, 720), ((70, 70, 90), (20, 20, 30)), name[:18]))


# ---------------------------------------------------------------- the JRWI archive's contents

SHOWS = [("tide", "Tide Tables", (30, 90, 160), (10, 20, 60)), ("company", "Lantern Company", (170, 80, 30), (50, 15, 10)),
         ("bright-lanterns", "Bright Lanterns!", (40, 140, 90), (10, 40, 30))]
SIZE = {}


def jv(post, name, **extra):
    return {"post_id": post, "jellyfin_path": f"Tide Tables/Season 01/{name} [jrwi-{post}].mp4", "url": f"/media/{post}.mp4",
            "height": 360, "size": os.path.getsize(VIDEO), "duration": LENGTH} | extra


def ja(post):
    return {"post_id": post, "url": f"/files/posts/{post}/audio.mp3", "mime": "audio/mpeg",
            "size": os.path.getsize(AUDIO), "duration": LENGTH, "image": f"/files/posts/{post}/thumbnail.jpg"}


POST = "<p>{}</p><p>Made up for trying the app out, with <b>bold words</b> and a <a href='https://example.org/'>link</a>.</p>"
ITEMS = [
    dict(id=101, title="Tide Tables 1: The Lighthouse", show="tide", tab="episodes", kind="episode", episode=1, days=30,
         video=jv(101, "Tide Tables - S01E01 - The Lighthouse"), audio=ja(201)),
    dict(id=102, title="Tide Tables 2: Low Water", show="tide", tab="episodes", kind="episode", episode=2, days=22,
         video=jv(102, "Tide Tables - S01E02 - Low Water"), audio=ja(202)),
    dict(id=103, title="Tide Tables 3: The Salt Road", show="tide", tab="episodes", kind="episode", episode=3, days=12,
         video={"post_id": 103, "youtube_id": "lf_road0010", "youtube_url": "https://www.youtube.com/watch?v=lf_road0010",
                "size": os.path.getsize(VIDEO), "duration": LENGTH}, audio=ja(203)),
    dict(id=104, title="Lantern Company 1: Sparks", show="company", tab="episodes", kind="episode", episode=1, days=8,
         video=None, audio=ja(204), also=[("bright-lanterns", "extras")]),
    dict(id=105, title="Harbour at night, three paintings", show="tide", tab="art", kind="art", days=5,
         images=["art-1.jpg", "art-2.jpg", "art-3.jpg"]),
    dict(id=106, title="Notes before the finale", show="tide", tab="posts", kind="post", days=3,
         documents=[{"name": "Finale notes.pdf", "url": "/files/posts/106/finale-notes.pdf", "size": 1200}],
         images=["map.jpg"]),
    dict(id=107, title="Schedule for January", show="company", tab="posts", kind="post", days=1),
    dict(id=108, title="Bright Lanterns, the pitch", show="bright-lanterns", tab="posts", kind="post", days=50),
]
PROGRESS = {102: {"post_id": 102, "position": 20.0, "duration": LENGTH, "finished": False, "updated_at": iso(2)}}


def item(x, full=False):
    post = {
        "id": x["id"], "title": x["title"], "date": iso(x["days"]), "show": x["show"], "tab": x["tab"],
        "tabs": [x["tab"]], "places": [{"show": x["show"], "tab": x["tab"]}] + [{"show": a, "tab": b} for a, b in x.get("also", [])], "kind": x["kind"],
        "season": 1 if x["kind"] == "episode" else None, "episode": x.get("episode"), "pinned": False,
        "thumbnail": f"/files/posts/{x['id']}/thumbnail.jpg" if x["id"] != 107 else None,
        "duration": LENGTH if x["kind"] == "episode" else None,
        "video": x.get("video"), "audio": x.get("audio"),
        "sync": {"offset": 0.0, "checked": True} if x.get("video") and x.get("audio") else None,
        "progress": PROGRESS.get(x["id"]), "comment_count": 1, "like_count": 40 + x["id"], "locked": False,
        "archived": True, "tags": [dict((s[0], s[1]) for s in SHOWS)[x["show"]]], "version": "video" if x.get("video") else None,
        "paired": bool(x.get("video") and x.get("audio")), "item_id": x["id"],
        "body_html": POST.format(x["title"]), "body_text": f"{x['title']}\nMade up for trying the app out.",
        "original_url": f"https://example.org/posts/{x['id']}", "access": "Members",
        "images": [{"url": f"/files/posts/{x['id']}/{n}"} for n in x.get("images", [])],
        "documents": x.get("documents", []), "attachments": [], "links": [], "embeds": [], "problems": [],
        "versions": [], "transcript": flag("hostile") is not None and bool(x.get("audio")), "rolled": [], "covers": [],
    }
    return post


def show(s, full=False):
    mine = [x for x in ITEMS if x["show"] == s[0] or s[0] in [a for a, _ in x.get("also", [])]]
    out = {"id": s[0], "name": s[1], "description": f"{s[1]}, a made-up show.", "poster": f"/files/shows/{s[0]}.jpg",
           "banner": f"/files/shows/{s[0]}.jpg", "image": f"/files/shows/{s[0]}.jpg", "item_count": len(mine),
           "latest": iso(min(x["days"] for x in mine))}
    if full:
        tabs = [t for x in mine for a, t in [(x["show"], x["tab"])] + x.get("also", []) if a == s[0]]
        names = {"episodes": "Episodes", "aftershow": "Aftershow", "extras": "Extras", "art": "Art", "posts": "Posts"}
        out["tabs"] = [{"id": t, "name": n, "count": c, "seasons": []} for t, n in names.items()
                       if (c := tabs.count(t))]
        out["seasons"] = [{"season": 1, "name": None, "count": sum(x["tab"] == "episodes" for x in mine)}]
    return out


def ja_paged(items, query):
    page, size = int(query.get("page", ["1"])[0]), int(query.get("page_size", ["50"])[0])
    return {"items": items[(page - 1) * size:page * size], "page": page, "page_size": size, "total": len(items)}


def find(post):
    for x in ITEMS:
        ids = {x["id"]} | {(x.get(k) or {}).get("post_id") for k in ("video", "audio")}
        if post in ids:
            return x
    return None


def flag(name):
    """What a try-out script has put in a file of this name, to change how the servers answer."""
    try:
        with open(f"{DIR}/flag-{name}") as file:
            return file.read().strip()
    except FileNotFoundError:
        return None


def stream(handler):
    """The archiver's stream: ready, then quiet but for a keep-alive."""
    time.sleep(float(flag("stream_wait") or 0))
    LOG.write(f"{handler.what} -> stream\n")
    handler.send_response(200)
    handler.send_header("Content-Type", "text/event-stream")
    handler.send_header("Connection", "close")
    handler.end_headers()
    handler.close_connection = True
    handler.wfile.write(b'event: ready\ndata: {"last_id": 5}\n\n')
    while True:
        handler.wfile.flush()
        time.sleep(5)
        handler.wfile.write(b": still here\n\n")


def archiver(handler, path, query, body):
    q = lambda k: query.get(k, [None])[0]
    allowed = handler.headers.get("Authorization") == "Token jrwi-token" or q("token") == "jrwi-token"
    if path == "/api/ping":
        return handler.json({"name": "jrwi-archiver", "version": "0.22.0", "contract": "0.39", "watched_left": 5,
                             "features": ["continue", "feed", "tags", "post_progress", "watched", "up_next", "next"]
                             + (["stream"] if flag("stream") is not None else [])})
    if not allowed:
        return handler.json({"detail": "no token"}, 401)
    if path.startswith("/files/") or path.startswith("/media/"):
        return archive_file(handler, path)
    if path == "/api/stream" and flag("stream") is not None:
        return stream(handler)
    newest = sorted(ITEMS, key=lambda x: x["days"], reverse=q("order") == "asc")
    if path == "/api/status":
        return handler.json({"running": False, "step": "idle", "last_check_finished": iso(0), "last_result": "ok",
                             "login_ok": True, "counts": {"items": len(ITEMS), "archived": len(ITEMS)},
                             "disk": {"archive_bytes": 9_000_000_000, "free_bytes": 90_000_000_000}})
    if path == "/api/shows":
        return handler.json([show(s) for s in SHOWS])
    m = re.fullmatch(r"/api/shows/([\w-]+)(/items)?", path)
    if m:
        s = next(s for s in SHOWS if s[0] == m.group(1))
        if not m.group(2):
            return handler.json(show(s, True))
        return handler.json(ja_paged([item(x) for x in newest if x["show"] == s[0] and x["tab"] == q("tab")], query))
    if path in ("/api/posts", "/api/items", "/api/feed"):
        words = (q("q") or "").lower()
        found = [x for x in newest if words in x["title"].lower() and q("show") in (None, x["show"])
                 and q("tab") in (None, x["tab"]) and (q("youtube_id") in (None, (x.get("video") or {}).get("youtube_id")))
                 and (q("tag") is None or q("tag") in item(x)["tags"])]
        extra = {"top_comments": [], "more_comments": False} if path == "/api/feed" else {}
        return handler.json(ja_paged([item(x) | extra for x in found], query))
    if path == "/api/latest":
        return handler.json([item(x) for x in newest][:int(q("limit") or 20)])
    if path == "/api/tags":
        return handler.json([{"name": s[1], "count": sum(x["show"] == s[0] for x in ITEMS)} for s in SHOWS])
    if path == "/api/continue":
        return handler.json({"items": [{"item": item(find(p)), "progress": v} for p, v in PROGRESS.items() if not v["finished"]]})
    if path == "/api/up-next":
        return handler.json({"items": []})
    m = re.fullmatch(r"/api/transcript/(\d+)", path)
    if m:
        return handler.json({"post_id": int(m.group(1)), "aligned": True, "document": "t.pdf", "lines": [
            {"start": n * 4.0, "end": n * 4.0 + 4, "speaker": "Marlow" if n % 2 else "Ines", "text": f"Spoken line {n}."} for n in range(15)]})
    m = re.fullmatch(r"/api/(items|posts)/(\d+)(?:/(\w+))?", path)
    if m:
        x = find(int(m.group(2)))
        if x is None:
            return handler.json({"detail": "not found"}, 404)
        part = m.group(3)
        if part is None:
            return handler.json(item(x, True))
        if part == "comments":
            return handler.json(ja_paged([{"id": "c1", "post_id": x["id"], "author": {"name": "Marlow", "badges": []},
                                           "date": iso(1), "body_text": "Can't wait for the next one.",
                                           "body_html": "<p>Can't wait for the next one.</p>", "like_count": 4, "replies": []}] + ([] if flag("hostile") is None else [
                {"id": "h1", "post_id": x["id"], "author": {"name": "<i>Mallory</i>", "badges": []}, "date": iso(1), "body_text": "x", "like_count": 3,
                 "body_html": "<p><a href='tel:5550100'>Call me</a></p><p><a href='javascript:alert(1)'>Run me</a></p><p><a href='settings://x'>App me</a></p>"
                              "<p><a href='https://example.org/fine'>Fine link</a></p><script>alert(1)</script><img src='http://10.0.2.2:8095/pixel'>",
                 "replies": [{"id": "h1", "post_id": x["id"], "author": {"name": "Ines", "badges": []}, "date": iso(1), "body_text": "Same ID as its parent.",
                              "body_html": None, "like_count": 1, "replies": []}]}]), query))
        if part == "files":
            files = [{"name": n, "role": "image", "type": "image", "mime": "image/jpeg", "size": os.path.getsize(archive_path(x["id"], n)),
                      "url": f"/files/posts/{x['id']}/{n}", "path": f"posts/{x['id']}/{n}", "post_id": x["id"], "saved": True}
                     for n in x.get("images", [])]
            files += [{"name": d["name"], "role": "document", "type": "pdf", "mime": "application/pdf", "size": d["size"],
                       "url": d["url"], "path": d["url"][7:], "post_id": x["id"], "saved": True} for d in x.get("documents", [])]
            return handler.json({"files": files})
        if part in ("after", "next"):
            later = [y for y in ITEMS if y["show"] == x["show"] and y.get("episode") and x.get("episode") and y["episode"] == x["episode"] + 1]
            return handler.json({"item_id": x["id"], "rolled": [], "next": item(later[0]) if later else None})
    m = re.fullmatch(r"/api/progress/(\d+)", path)
    if m:
        x = find(int(m.group(1)))
        if body is not None:
            PROGRESS[x["id"]] = {"post_id": int(m.group(1)), "position": body.get("position", 0), "duration": body.get("duration"),
                                 "finished": bool(body.get("finished")), "updated_at": iso(0)}
        return handler.json(PROGRESS.get(x["id"]) or {"post_id": int(m.group(1)), "position": 0, "finished": False})
    return handler.json({"detail": "not found"}, 404)


# ---------------------------------------------------------------- the media coordinator

SAVED = {}
FINISHED = []


def finish(video, device):
    """A TubeArchivist video finished on [device], as the coordinator hears of it."""
    SAVED[video] = {"youtube_id": video, "position": 0, "finished": True, "device": device, "source": "app",
                    "updated_at": time.strftime("%Y-%m-%dT%H:%M:%S+00:00", time.gmtime())}
    WATCH[video] = {"watched": True, "position": 0}
    FINISHED.append(SAVED[video])


def coordinator(handler, path, query, body):
    if path == "/api/ping":
        return handler.json({"name": "media-coordinator", "version": "0.24.0", "contract": "0.18", "progress_writes": "on",
                             "features": ["devices", "events", "stream", "progress"] + (["history"] if flag("history") is not None else []), "device": {"name": "This phone"}})
    if path == "/api/progress" and handler.command == "PUT":
        SAVED[body.get("youtube_id") or body.get("jellyfin_id")] = body | {"device": "This phone", "finished": bool(body.get("finished"))}
        return handler.json(SAVED[body.get("youtube_id") or body.get("jellyfin_id")])
    if path == "/api/progress":
        asked = [(k, i) for k in ("youtube_id", "jellyfin_id") for v in query.get(k, []) for i in v.split(",")]
        return handler.json({"progress": [SAVED.get(i) or {k: i, "position": None, "finished": False} for k, i in asked]})
    if path in ("/api/continue", "/api/history"):
        return handler.json({"items": []})
    if path == "/api/events":
        return handler.json({"events": [], "last_id": 5})
    if path == "/api/finish":
        q = lambda k: query.get(k, [None])[0]
        if q("post"):
            PROGRESS[int(q("post"))] = {"post_id": int(q("post")), "position": 0, "duration": LENGTH, "finished": True,
                                        "device": q("device"), "updated_at": time.strftime("%Y-%m-%dT%H:%M:%S+00:00", time.gmtime())}
            finish("announced0", q("device"))
        else:
            finish(q("video"), q("device"))
        return handler.json({})
    if path == "/api/stream":
        LOG.write(f"{handler.what} -> stream\n")
        handler.send_response(200)
        handler.send_header("Content-Type", "text/event-stream")
        handler.send_header("Connection", "close")
        handler.end_headers()
        handler.close_connection = True
        handler.wfile.write(b'event: ready\ndata: {"last_id": 5, "gap": false}\n\n')
        told = len(FINISHED)
        while True:
            for saved in FINISHED[told:]:
                handler.wfile.write(f"event: progress\ndata: {json.dumps(saved)}\n\n".encode())
                told += 1
            handler.wfile.write(b": still here\n\n")
            handler.wfile.flush()
            time.sleep(1)
    return handler.json({"error": "not here"}, 404)


def archive_path(post, name):
    x = find(post)
    top, bottom = next((s[2], s[3]) for s in SHOWS if s[0] == x["show"])
    if name.startswith("art-") or name == "map.jpg":
        size = (4200, 5600) if name != "map.jpg" else (1600, 1000)
        return picture(f"jrwi/{post}-{name}", size, (top, bottom), f"{name}", noise=name != "map.jpg")
    return picture(f"jrwi/{post}-{name}", (640, 360), (top, bottom), "JRWI " + x["title"][:18])


def archive_file(handler, path):
    if path.endswith(".mp4"):
        return handler.file(VIDEO)
    if path.endswith(".mp3"):
        return handler.file(AUDIO)
    if path.endswith(".pdf"):
        name = f"{DIR}/notes.pdf"
        if not os.path.exists(name):
            Image.new("RGB", (800, 1100), "white").save(name)
        return handler.file(name)
    m = re.fullmatch(r"/files/shows/([\w-]+)\.jpg", path)
    if m:
        s = next(s for s in SHOWS if s[0] == m.group(1))
        return handler.file(picture(f"jrwi/show-{s[0]}.jpg", (1000, 562), (s[2], s[3]), s[1]))
    m = re.fullmatch(r"/files/posts/(\d+)/([\w.-]+)", path)
    # The archiver sends its files with nothing on how long they may be kept, and whole every time
    return handler.file(archive_path(int(m.group(1)), m.group(2)), slow=m.group(2).startswith("art-"))


# ---------------------------------------------------------------- Jellyfin's contents

JF = {}


def jf_add(name, kind, title, parent=None, **extra):
    JF[uid(name)] = {"Id": uid(name), "Name": title, "Type": kind, "MediaType": "Video" if kind == "Episode" else "Unknown",
                     "ServerId": "server1", "ImageTags": {"Primary": "t1"}, "BackdropImageTags": [], "CanDownload": True,
                     "PlayAccess": "Full", "LocationType": "FileSystem", "_parent": parent and uid(parent), "_name": name,
                     "UserData": {"PlaybackPositionTicks": 0, "PlayCount": 0, "IsFavorite": False, "Played": False,
                                  "Key": name, "ItemId": uid(name)}} | extra


for i, (cid, name, *_rest) in enumerate(CHANNELS):
    jf_add(cid, "Series", name, Path=f"/youtube/{cid}", ProviderIds={"TubeArchivist": cid}, Status="Continuing")
    jf_add(cid + "-s", "Season", "Season 2026", parent=cid, SeriesId=uid(cid), SeriesName=name, IndexNumber=2026)
for n, v in enumerate(VIDEOS):
    cid = CHANNELS[v[1]][0]
    jf_add(v[0], "Episode", v[2], parent=cid, Path=f"/youtube/{cid}/{v[0]}.mp4", ProviderIds={"TubeArchivist": v[0]},
           SeriesId=uid(cid), SeriesName=CHANNELS[v[1]][1], SeasonId=uid(cid + "-s"), SeasonName="Season 2026",
           IndexNumber=n + 1, ParentIndexNumber=2026, RunTimeTicks=LENGTH * 10_000_000, Overview="From Jellyfin.",
           PremiereDate=iso(v[3] + 3)[:19] + ".0000000Z")
jf_add("jrwi-tide", "Series", "Tide Tables", Path="/jrwi/Tide Tables", ProviderIds={}, Status="Continuing")
jf_add("jrwi-tide-s", "Season", "Season 1", parent="jrwi-tide", SeriesId=uid("jrwi-tide"), SeriesName="Tide Tables", IndexNumber=1)
for x in ITEMS[:2]:
    jf_add(f"jrwi-{x['id']}", "Episode", x["title"], parent="jrwi-tide", Path=f"/jrwi/{x['video']['jellyfin_path']}",
           ProviderIds={"jrwi": str(x["id"])}, SeriesId=uid("jrwi-tide"), SeriesName="Tide Tables", SeasonId=uid("jrwi-tide-s"),
           SeasonName="Season 1", IndexNumber=x["episode"], ParentIndexNumber=1, RunTimeTicks=LENGTH * 10_000_000,
           Overview="From Jellyfin.", PremiereDate=iso(x["days"])[:19] + ".0000000Z")


def source(entry):
    return {"Protocol": "File", "Id": entry["Id"], "Path": entry.get("Path"), "Type": "Default", "Container": "mp4",
            "Size": os.path.getsize(VIDEO), "Name": entry["Name"], "IsRemote": False, "RunTimeTicks": LENGTH * 10_000_000,
            "ReadAtNativeFramerate": False, "IgnoreDts": False, "IgnoreIndex": False, "GenPtsInput": False,
            "SupportsTranscoding": False, "SupportsDirectStream": True, "SupportsDirectPlay": True, "IsInfiniteStream": False,
            "RequiresOpening": False, "RequiresClosing": False, "RequiresLooping": False, "SupportsProbing": True,
            "TranscodingSubProtocol": "http", "HasSegments": False, "UseMostCompatibleTranscodingProfile": False,
            "DefaultAudioIndexSource": "None", "MediaAttachments": [], "Formats": [], "Bitrate": 1_000_000,
            "MediaStreams": [
                {"Codec": "h264", "Type": "Video", "Index": 0, "IsDefault": True, "Height": 360, "Width": 640, "VideoRange": "SDR",
                 "VideoRangeType": "SDR", "AudioSpatialFormat": "None", "IsInterlaced": False, "IsForced": False,
                 "IsHearingImpaired": False, "IsExternal": False, "IsTextSubtitleStream": False, "SupportsExternalStream": False,
                 "DisplayTitle": "360p H264 SDR", "IsOriginal": False},
                {"Codec": "aac", "Type": "Audio", "Index": 1, "IsDefault": True, "Channels": 1, "SampleRate": 44100,
                 "VideoRange": "Unknown", "VideoRangeType": "Unknown", "AudioSpatialFormat": "None", "IsInterlaced": False,
                 "IsForced": False, "IsHearingImpaired": False, "IsExternal": False, "IsTextSubtitleStream": False,
                 "SupportsExternalStream": False, "DisplayTitle": "AAC mono", "IsOriginal": False}]}


def jf_item(entry):
    out = {k: v for k, v in entry.items() if not k.startswith("_")}
    if entry["Type"] == "Episode":
        out["MediaSources"] = [source(entry)]
    if entry["_name"] == flag("nojf"):
        out["ImageTags"] = {}
    return out


def jf_list(entries):
    return {"Items": [jf_item(e) for e in entries], "TotalRecordCount": len(entries), "StartIndex": 0}


def jf_user():
    return {"Name": "Marlow", "ServerId": "server1", "Id": uid("user"), "HasPassword": True,
            "HasConfiguredPassword": True, "HasConfiguredEasyPassword": False, "EnableAutoLogin": False}


def jellyfin(handler, path, query, body):
    q = lambda k: next((v[0] for name, v in query.items() if name.lower() == k.lower()), None)
    low = path.lower()
    m = re.fullmatch(r"/items/([0-9a-f-]+)/images/(\w+)(?:/\d+)?", low)
    if m:
        entry = JF.get(m.group(1).replace("-", ""))
        if entry is None or m.group(2) != "primary" or entry["_name"] == flag("nojf"):
            return handler.json({}, 404)
        size = (900, 506) if entry["Type"] == "Episode" else (600, 900)
        return handler.file(picture(f"jf/{entry['Id']}.jpg", size, ((40, 60, 160), (10, 10, 40)), "JF " + entry["Name"][:14]))
    if low.startswith("/videos/") and "/stream" in low:
        if low not in STREAMED:
            STREAMED.append(low)
        return handler.file(VIDEO, video=STREAMED.index(low))
    if low == "/system/info/public":
        return handler.json({"LocalAddress": "", "ServerName": "Pretend", "Version": "12.0.0", "ProductName": "Jellyfin Server",
                             "OperatingSystem": "", "Id": "server1", "StartupWizardCompleted": True})
    if low == "/users/public":
        return handler.json([jf_user()])
    if low == "/quickconnect/enabled":
        return handler.json(False)
    if low == "/branding/configuration":
        return handler.json({"LoginDisclaimer": "A pretend server.", "CustomCss": "", "SplashscreenEnabled": False})
    if low == "/users/authenticatebyname":
        return handler.json({"User": jf_user(), "SessionInfo": None, "AccessToken": "jf-token", "ServerId": "server1"})
    if low == "/items":
        found = list(JF.values())
        kinds = [k for name, v in query.items() if name.lower() == "includeitemtypes" for part in v for k in part.split(",")]
        if kinds:
            found = [e for e in found if e["Type"] in kinds]
        if q("parentId"):
            parent = q("parentId").replace("-", "")
            found = [e for e in found if e["_parent"] == parent]
        if q("searchTerm"):
            found = [e for e in found if q("searchTerm").lower() in e["Name"].lower()]
        return handler.json(jf_list(found))
    m = re.fullmatch(r"/items/([0-9a-f-]+)", low)
    if m:
        entry = JF.get(m.group(1).replace("-", ""))
        return handler.json(jf_item(entry)) if entry else handler.json({}, 404)
    m = re.fullmatch(r"/items/([0-9a-f-]+)/playbackinfo", low)
    if m:
        return handler.json({"MediaSources": [source(JF[m.group(1).replace("-", "")])], "PlaySessionId": "p1"})
    m = re.fullmatch(r"/shows/([0-9a-f-]+)/(seasons|episodes)", low)
    if m:
        parent = m.group(1).replace("-", "")
        kind = "Season" if m.group(2) == "seasons" else "Episode"
        return handler.json(jf_list([e for e in JF.values() if e["_parent"] == parent and e["Type"] == kind]))
    if low.startswith("/mediasegments/") or low == "/shows/nextup":
        return handler.json(jf_list([]))
    if low.startswith("/sessions/playing") or (low.startswith("/displaypreferences/") and handler.command == "POST"):
        return handler.empty()
    if low.startswith("/displaypreferences/"):
        return handler.json({"Id": "tubedroid", "RememberIndexing": False, "PrimaryImageHeight": 250, "PrimaryImageWidth": 250,
                             "CustomPrefs": {}, "ScrollDirection": "Horizontal", "ShowBackdrop": True, "RememberSorting": False,
                             "SortOrder": "Ascending", "ShowSidebar": False, "Client": "tubedroid"})
    return handler.json({}, 404)


# ---------------------------------------------------------------- serving

# The videos streamed, in the order they were first asked for
STREAMED = []


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    timeout = 30

    def log_message(self, *args):
        pass

    def answer(self):
        parts = urlsplit(self.path)
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b""
        try:
            body = json.loads(raw) if raw else None
        except ValueError:
            body = None
        self.what = f"{time.time():.1f} {self.server.name} {self.command} {self.path}"
        if body is not None:
            self.what += " " + json.dumps(body)[:200]
        try:
            self.server.app(self, parts.path, parse_qs(parts.query, keep_blank_values=True), body)
        except (BrokenPipeError, ConnectionResetError):
            LOG.write(f"{self.what} -> gone\n")
        except Exception as e:  # noqa: BLE001 the log says what the pretend server lacks
            LOG.write(f"{self.what} -> failed {e!r}\n")
            self.json({"error": repr(e)}, 500)

    do_GET = do_POST = do_PUT = do_DELETE = do_PATCH = do_HEAD = answer

    def json(self, value, code=200):
        data = json.dumps(value).encode()
        LOG.write(f"{self.what} -> {code}\n")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def empty(self):
        LOG.write(f"{self.what} -> 204\n")
        self.send_response(204)
        self.end_headers()

    def file(self, path, slow=False, video=None):
        size = os.path.getsize(path)
        kind = {"jpg": "image/jpeg", "mp4": "video/mp4", "mp3": "audio/mpeg", "pdf": "application/pdf"}[path.rsplit(".", 1)[1]]
        start, end, code = 0, size - 1, 200
        m = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range") or "")
        if m:
            start, code = int(m.group(1)), 206
            end = int(m.group(2)) if m.group(2) else end
        if start >= size:
            self.send_response(416)
            self.send_header("Content-Range", f"bytes */{size}")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        LOG.write(f"{self.what} -> {code} {end - start + 1} bytes\n")
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(end - start + 1))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("ETag", f'"{size}"')
        if code == 206:
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        self.end_headers()
        if self.command == "HEAD":
            return
        with open(path, "rb") as f:
            f.seek(start)
            left = end - start + 1
            while left > 0:
                # "1:0.25" holds back the second video streamed from a quarter in, while it's set
                stall = (flag("stall") or "").split(":") if video is not None else [""]
                if stall[0] == str(video) and end + 1 - left >= size * float(stall[1]):
                    time.sleep(0.2)
                    continue
                # Holds back every video and audio from half in, so a queue stays as it is
                if flag("hold") is not None and kind[:5] in ("video", "audio") and left <= size / 2:
                    time.sleep(0.2)
                    continue
                chunk = f.read(min(65536, left))
                self.wfile.write(chunk)
                left -= len(chunk)
                if slow:
                    time.sleep(0.022)


def serve(name, port, app):
    server = ThreadingHTTPServer(("0.0.0.0", port), Handler)
    server.name, server.app, server.daemon_threads = name, app, True
    threading.Thread(target=server.serve_forever, daemon=True).start()


serve("ta", 8000, ta)
serve("jellyfin", 8096, jellyfin)
serve("jrwi", 8090, archiver)
serve("coordinator", 8095, coordinator)
# Made beforehand, so the first showing isn't kept waiting
for n in ("art-1.jpg", "art-2.jpg", "art-3.jpg"):
    archive_path(105, n)
print("ready", {n: os.path.getsize(archive_path(105, n)) for n in ("art-1.jpg", "art-2.jpg", "art-3.jpg")}, flush=True)
while True:
    time.sleep(60)
