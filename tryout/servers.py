#!/usr/bin/env python3
"""Pretend TubeArchivist (8000), Jellyfin (8096) and JRWI archiver (8090), with made-up contents.

Every request goes to requests.log, so what the app asks for can be counted.
"""
import colorsys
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
DRAWING = threading.BoundedSemaphore(2)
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
# With SCENES=1 the video is a new scene every ten seconds, each in a colour of its own and with its time
# on it, and Jellyfin has preview pictures made of the same
SCENE = 10
SCENES = -(-LENGTH // SCENE) if os.environ.get("SCENES") else 0
SHEET = 10


def scene_color(n):
    """The colour of a scene's sky at the top, nothing like that of the ones beside it."""
    return tuple(int(255 * c) for c in colorsys.hsv_to_rgb(n * 0.381966 % 1, 0.62, 0.72))


def scene(n):
    top = scene_color(n)
    image = Image.new("RGB", (640, 360), top)
    draw = ImageDraw.Draw(image)
    draw.ellipse((60 + n * 37 % 470, 60, 120 + n * 37 % 470, 120), fill=(255, 236, 190))
    for i, (x, high) in enumerate(((0, 70), (210, 110), (430, 80))):
        draw.polygon([(x - 80, 250), (x + 90 + n * 13 % 60, 250 - high), (x + 300, 250)], fill=tuple(c * (5 + i) // 10 for c in top))
    draw.rectangle((0, 246, 640, 360), fill=tuple(c * 3 // 10 for c in top))
    draw.polygon([(250, 262), (390, 262), (365, 290), (275, 290)], fill=(120, 72, 40))
    draw.polygon([(316, 256), (316, 170), (372, 250)], fill=(245, 240, 228))
    text = f"{n * SCENE // 60}:{n * SCENE % 60:02d}"
    draw.text((320, 326), text, fill="white", font=font(46), anchor="mm")
    return image


def make_scenes():
    for n in range(SCENES):
        scene(n).save(f"{DIR}/scene-{n:04d}.jpg", quality=92)
    for sheet in range(-(-SCENES // SHEET ** 2)):
        mine = range(sheet * SHEET ** 2, min(SCENES, (sheet + 1) * SHEET ** 2))
        # Jellyfin's last sheet ends below its last row
        image = Image.new("RGB", (SHEET * 320, -(-len(mine) // SHEET) * 180))
        for at, n in enumerate(mine):
            image.paste(scene(n).resize((320, 180)), (at % SHEET * 320, at // SHEET * 180))
        image.save(f"{DIR}/sheet-{sheet}.jpg", quality=88)


if SCENES and not os.path.exists(VIDEO):
    make_scenes()
    run("ffmpeg", "-y", "-framerate", f"1/{SCENE}", "-i", f"{DIR}/scene-%04d.jpg", "-f", "lavfi", "-i", f"sine=frequency=330:duration={LENGTH}",
        "-r", "12", "-t", str(LENGTH), "-c:v", "libx264", "-preset", "veryfast", "-g", "24", "-pix_fmt", "yuv420p", "-c:a", "aac",
        "-movflags", "+faststart", VIDEO)
    run("ffmpeg", "-y", "-f", "lavfi", "-i", f"sine=frequency=220:duration={LENGTH}", "-b:a", "96k", AUDIO)
if not os.path.exists(VIDEO):
    run("ffmpeg", "-y", "-f", "lavfi", "-i", f"testsrc2=size=640x360:rate=24:duration={LENGTH}",
        "-f", "lavfi", "-i", f"sine=frequency=330:duration={LENGTH}", "-c:v", "libx264", "-preset", "veryfast",
        "-pix_fmt", "yuv420p", "-b:v", "900k", *(["-c:a", "libopus", "-ar", "48000", "-strict", "-2"] if os.environ.get("OPUS") else ["-c:a", "aac"]), "-shortest", "-movflags", "+faststart", VIDEO)
    if os.environ.get("TRACKS"):
        # Two languages of sound and of captions
        for code, word in (("eng", "Caption"), ("spa", "Subtitulo")):
            with open(f"{DIR}/{code}.srt", "w") as file:
                for n in range(LENGTH // 4):
                    clock = lambda t: time.strftime("%H:%M:%S,000", time.gmtime(t))
                    file.write(f"{n + 1}\n{clock(n * 4)} --> {clock(n * 4 + 3)}\n{word} {n}\n\n")
        run("ffmpeg", "-y", "-i", VIDEO, "-i", f"{DIR}/eng.srt", "-i", f"{DIR}/spa.srt", "-map", "0:v", "-map", "0:a", "-map", "0:a",
            "-map", "1", "-map", "2", "-c:v", "copy", "-c:a", "copy", "-c:s", "mov_text",
            "-metadata:s:a:0", "language=eng", "-metadata:s:a:1", "language=spa",
            "-metadata:s:s:0", "language=eng", "-metadata:s:s:1", "language=spa",
            "-disposition:s:0", "0", "-movflags", "+faststart", f"{DIR}/tracks.mp4")
        os.replace(f"{DIR}/tracks.mp4", VIDEO)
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
if os.environ.get("MANY"):
    VIDEOS += [(f"hw_log{n:05d}", 0, f"Harbour log, day {n}", 20 + n, False, 0, "videos") for n in range(40)]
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
        "channel_description": f"{name}: a made-up channel for trying the app out."
        + "".join(f"\nLine {n} about the channel." for n in range(int(flag("lines") or 0))),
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
        "description": f"{title}.\n\nMade up for trying the app out. Chapters:\n0:00 Start\n0:30 The rest"
        + "".join(f"\nLine {n} of what there is to say about it, with https://example.org/{n}." for n in range(int(flag("lines") or 0))),
        "published": iso(days + 3, False), "date_downloaded": int(NOW - days * DAY),
        "media_size": os.path.getsize(VIDEO), "vid_thumb_url": f"/cache/videos/{vid[0].lower()}/{vid}.jpg",
        "media_url": f"/media/{CHANNELS[ch][0]}/{vid}.mp4", "comment_count": 2,
        "channel": ta_channel(ch), "player": player,
        "stats": {"view_count": 5300 + days * 811, "like_count": 410, "dislike_count": 3},
        "sponsorblock": {"is_enabled": True, "segments": [{"category": "sponsor", "segment": [40.0, 55.0], "actionType": "skip"}]} if vid == flag("sponsor") else {"is_enabled": False}, "tags": ["made up"], "category": ["Education"],
        "streams": [{"type": "video", "index": 0, "codec": "h264", "width": 640, "height": 360, "bitrate": 900000},
                    {"type": "audio", "index": 1, "codec": "aac", "bitrate": 128000}],
        "subtitles": [], "vid_last_refresh": iso(0),
        "playlist": [p for p, x in PLAYLISTS.items() if vid in x["videos"]],
    }


# Another one of the user's own is there from when a try-out asks for it
OWN_PLAYLIST = []
PLAYLISTS = {
    "PLevenings000000000000000000000001": {"name": "Quiet evenings", "type": "regular", "channel": 1,
                                           "videos": ["nr_static05", "nr_waves006", "nr_live0007"]},
    "TA_playlist_watchlater": {"name": "Watch Later", "type": "custom", "channel": None,
                               "videos": ["hw_boat0001", "nr_static05", "fn_marsh008", "fn_owls0009"]},
}


def ta_playlist_change(handler, path, body):
    """A playlist of the user's own made, changed or deleted; None for anything else."""
    if path == "/api/playlist/custom/" and handler.command == "POST":
        pid = f"TA_playlist_{uid(body['playlist_name'])[:12]}"
        PLAYLISTS[pid] = {"name": body["playlist_name"], "type": "custom", "channel": None, "videos": []}
        return pid
    m = re.fullmatch(r"/api/playlist/(custom/)?([^/]+)/", path)
    if not m or m.group(2) not in PLAYLISTS:
        return None
    videos = PLAYLISTS[m.group(2)]["videos"]
    if m.group(1) and handler.command == "POST":
        if body["action"] == "create" and body["video_id"] not in videos:
            videos.append(body["video_id"])
        if body["action"] == "remove" and body["video_id"] in videos:
            videos.remove(body["video_id"])
        return m.group(2)
    if handler.command == "DELETE":
        return m.group(2)
    return None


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
                {"comment_id": f"{vid}-t", "comment_text": "The gull at 04:20: every time.", "comment_author": "@tern",
                 "comment_likecount": 2, "comment_time_text": "1 day ago", "comment_replies": []},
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
    if flag("own_playlist") is not None and not OWN_PLAYLIST:
        OWN_PLAYLIST.append(1)
        PLAYLISTS["TA_playlist_sunday"] = {"name": "Sunday evening", "type": "custom", "channel": None,
                                           "videos": ["hw_boat0002", "hw_knots003", "nr_waves006"]}
    changed = path.startswith("/api/playlist/") and ta_playlist_change(handler, path, body)
    if changed:
        answer = ta_playlist(changed)
        if handler.command == "DELETE":
            del PLAYLISTS[changed]
        return handler.json(answer)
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
        return handler.json(paged([{"youtube_id": flag("queue_id") or "queued00001", "title": flag("queue_title") or "Waiting to be downloaded",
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
                          "active_true": total, "active_false": {"doc_count": 46, "media_size": 3_000_000_000, "duration": 9000} if flag("inactive") is not None else {"doc_count": 0}},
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
if os.environ.get("MANY"):
    ITEMS += [dict(id=900 + n, title=f"Harbour log, page {n}", show="tide", tab="art", kind="art", days=40 + n) for n in range(40)]
if os.environ.get("ROLLED"):
    # Just Rolled With It: the first is about episode 1 and only sound, the second about episode 2
    ITEMS += [
        dict(id=111, title="Rolled 1: Beacons", show="tide", tab="aftershow", kind="episode", days=29, audio=ja(211), covers=[101]),
        dict(id=112, title="Rolled 2: Ebb", show="tide", tab="aftershow", kind="episode", days=21,
             video=jv(112, "Tide Tables - S00E02 - Rolled 2"), audio=ja(212), covers=[102]),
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
        "versions": [], "transcript": (flag("hostile") or flag("text")) is not None and bool(x.get("audio")), "rolled": [y["id"] for y in ITEMS if x["id"] in y.get("covers", [])],
        "covers": x.get("covers", []),
    }
    return post


def show(s, full=False):
    mine = [x for x in ITEMS if x["show"] == s[0] or s[0] in [a for a, _ in x.get("also", [])]]
    out = {"id": s[0], "name": s[1], "description": f"{s[1]}, a made-up show.", "poster": f"/files/shows/{s[0]}.jpg",
           "banner": f"/files/shows/{s[0]}.jpg", "image": f"/files/shows/{s[0]}.jpg", "item_count": len(mine),
           "latest": iso(min(x["days"] for x in mine))}
    look = f"{DIR}/look-{s[0]}"
    look = open(look).read().strip() if os.path.exists(look) else ""
    if look == "logo":
        out.update(poster=None, banner=None, image="/files/shows/logo.jpg")
    elif look:
        out.update({k: f"/files/shows/{s[0]}--{look}.jpg" for k in ("poster", "banner", "image")})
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
    told = len(KEPT)
    while True:
        for saved in KEPT[told:]:
            handler.wfile.write(f"event: progress\ndata: {json.dumps(saved)}\n\n".encode())
            told += 1
        handler.wfile.write(b": still here\n\n")
        handler.wfile.flush()
        time.sleep(1)


# Every save the archive took, told on its stream
KEPT = []


def keep(x, post, position, finished, device, player):
    PROGRESS[x["id"]] = {"post_id": post, "position": 0 if finished else position, "duration": LENGTH, "finished": finished,
                         "device": device, "player": player, "updated_at": iso_now()}
    KEPT.append(PROGRESS[x["id"]] | {"item_id": x["id"]})


def spoken():
    """An episode's transcript, the same for all."""
    lines = [{"start": n * 4.0, "end": n * 4.0 + 4, "speaker": "Marlow" if n % 2 else "Ines", "text": f"Spoken line {n}."} for n in range(15)]
    # One long turn cut into its sentences, as the archiver has since 0.25.0
    said = [f"Sentence {k} of the long turn goes on for quite a while, past the lamp and the harbour wall and back again. " for k in range(8)]
    said[3] = said[3].rstrip() + "\n"
    long = {"start": 60.0, "end": 100.0, "speaker": "Marlow", "text": "".join(said).rstrip(), "parts": [
        {"start": 60.0 + 5 * k, "end": 65.0 + 5 * k, "from": len("".join(said[:k]))} for k in range(8)]}
    return lines + [long, {"start": 100.0, "end": 103.0, "speaker": "Ines", "text": "And after the long turn."}]


def written(x):
    """A post's comments for the search in them: forty, the one about the lamp the least liked, with a reply to it."""
    def one(name, n, text, likes, replies=()):
        return {"id": f"{x['id']}:{n}", "post_id": x["id"], "author": {"name": name, "badges": []}, "date": iso(1 + n / 10), "body_text": text,
                "body_html": f"<p>{text}</p>", "like_count": likes, "replies": list(replies)}
    return [one("Marlow", n, f"Comment {n}, for the page's length.", 90 - n) for n in range(40)] + [
        one("Ines", 40, f"Who painted the lantern in {x['title']}?", 1, [one("Marlow", 41, "The café's owner painted it.", 0)])]


def piece(text, words):
    """What was typed in a text, as the archiver gives it: the text and the marks, or None when a word isn't there."""
    found = [re.search(rf"\b{re.escape(w)}", text, re.I) for w in words]
    if not words or not all(found):
        return None
    marks = sorted([m.start(), m.end()] for m in found)
    # Around the first of them, as a turn can be a page long
    return {"near": False, "text": text[:220] + (" …" if text[220:] else ""), "marks": [m for m in marks if m[1] <= 220]}


def text_search(q, query):
    """The search in transcripts and comments (contract v0.44), with none of its accents, phrases and nearest matches."""
    words = re.findall(r"\w+", q("q") or "")
    mine = [x for x in ITEMS if q("show") in (None, x["show"])]
    lines = [(n, l, piece(l["text"], words)) for n, l in enumerate(spoken())]
    hits = [{"line": n, "part": 0 if l.get("parts") else None, "start": l["start"], "speaker": l["speaker"]} | p for n, l, p in lines if p]
    episodes = [{"item": item(x), "count": len(hits), "hits": hits if q("item") else hits[:3]} for x in mine
                if hits and x.get("audio") and q("item") in (None, str(x["id"]))]
    comments = []
    for x in mine:
        for top in written(x):
            for c, answers in [(top, None)] + [(r, top) for r in top["replies"]]:
                if (p := piece(c["body_text"], words)):
                    to = {"id": answers["id"], "author": answers["author"], "text": answers["body_text"]} if answers else None
                    comments.append({"comment": c | {"replies": []}, "post": item(x), "reply_to": to, "thread": top["id"]} | p)
    total = {"transcripts": len(episodes), "comments": len(comments)}
    return ja_paged(episodes if q("in") == "transcripts" else comments, query) | {"q": q("q"), "in": q("in"), "near": False, "total": total}


def archiver(handler, path, query, body):
    q = lambda k: query.get(k, [None])[0]
    allowed = handler.headers.get("Authorization") == "Token jrwi-token" or q("token") == "jrwi-token"
    if path == "/api/ping":
        return handler.json({"name": "jrwi-archiver", "version": "0.22.0", "contract": "0.39", "watched_left": 5,
                             "features": ["continue", "feed", "tags", "post_progress", "watched", "up_next", "next", "transcript_parts"]
                             + (["stream"] if flag("stream") is not None else []) + (["search_text"] if flag("text") is not None else [])
                             + (["rolled", "save_device"] if os.environ.get("ROLLED") else [])})
    if not allowed:
        return handler.json({"detail": "no token"}, 401)
    m = re.fullmatch(r"/api/preview/(.+)", path)
    if m:
        # A PDF of six pages, drawn one at a time as slowly as the flag says, also for an app that went away
        if q("page") is None:
            return handler.json({"name": m.group(1).split("/")[-1], "type": "pdf", "pages": 6, "page_url": f"/api/preview/{m.group(1)}?page={{n}}"})
        with DRAWING:
            time.sleep(float(flag("drawing") or 0))
        with open(f"{DIR}/drawn.log", "a") as file:
            file.write(q("page") + "\n")
        return handler.file(archive_path(105, f"art-{int(q('page')) % 3 + 1}.jpg"))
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
        # In the order the flag names, as when the site's menu changes
        order = [n for n in (flag("shows") or "").split(",") if n]
        return handler.json([show(s) for s in sorted(SHOWS, key=lambda s: order.index(s[0]) if s[0] in order else 99)])
    m = re.fullmatch(r"/api/shows/([\w-]+)(/items)?", path)
    if m:
        s = next(s for s in SHOWS if s[0] == m.group(1))
        if not m.group(2):
            return handler.json(show(s, True))
        return handler.json(ja_paged([item(x) for x in newest if x["show"] == s[0] and x["tab"] == q("tab")], query))
    if path == "/api/posts" and q("youtube_id") and q("youtube_id") == flag("upload"):
        # The YouTube upload of the first episode, whose own video is archived too
        x = dict(ITEMS[0], id=301, video={"post_id": 301, "youtube_id": flag("upload"), "duration": LENGTH}, audio=None)
        return handler.json(ja_paged([item(x) | {"item_id": 101}], query))
    if path in ("/api/posts", "/api/items", "/api/feed"):
        words = (q("q") or "").lower()
        found = [x for x in newest if words in x["title"].lower() and q("show") in (None, x["show"])
                 and q("tab") in (None, x["tab"]) and (q("youtube_id") in (None, (x.get("video") or {}).get("youtube_id")))
                 and (q("tag") is None or q("tag") in item(x)["tags"])]
        extra = {"top_comments": [], "more_comments": False} if path == "/api/feed" else {}
        return handler.json(ja_paged([item(x) | extra for x in found], query))
    if path in ("/api/latest", "/api/continue") and os.environ.get("HERO_LATE"):
        # The feed is in before what goes over it
        time.sleep(3)
    if path == "/api/latest":
        return handler.json([item(x) for x in newest][:int(q("limit") or 20)])
    if path == "/api/tags":
        return handler.json([{"name": s[1], "count": sum(x["show"] == s[0] for x in ITEMS)} for s in SHOWS])
    if path == "/api/continue":
        return handler.json({"items": [{"item": item(find(p)), "progress": v} for p, v in sorted(PROGRESS.items(), key=lambda e: e[1]["updated_at"], reverse=True) if not v["finished"]]})
    if path == "/api/up-next":
        return handler.json({"items": []})
    if path == "/api/search" and flag("text") is not None:
        return handler.json(text_search(q, query))
    m = re.fullmatch(r"/api/transcript/(\d+)", path)
    if m:
        return handler.json({"post_id": int(m.group(1)), "aligned": True, "document": "t.pdf", "lines": spoken()})
    m = re.fullmatch(r"/api/(items|posts)/(\d+)(?:/(\w+))?", path)
    if m:
        x = find(int(m.group(2)))
        if x is None:
            return handler.json({"detail": "not found"}, 404)
        part = m.group(3)
        if part is None:
            return handler.json(item(x, True))
        if part == "comments" and flag("text") is not None:
            return handler.json(ja_paged(written(x), query))
        if part == "comments":
            return handler.json(ja_paged([{"id": "c1", "post_id": x["id"], "author": {"name": "Marlow", "badges": []},
                                           "date": iso(1), "body_text": "Can't wait for the next one.",
                                           "body_html": "<p>Can't wait for the next one.</p>", "like_count": 4, "replies": []}] + ([] if flag("hostile") is None else [
                {"id": "h1", "post_id": x["id"], "author": {"name": "<i>Mallory</i>", "badges": []}, "date": iso(1), "body_text": "x", "like_count": 3,
                 "body_html": "<p><a href='tel:5550100'>Call me</a></p><p><a href='javascript:alert(1)'>Run me</a></p><p><a href='settings://x'>App me</a></p>"
                              "<p>Best laugh at 05:10, see 99:59 and 7:30 pm</p><p>05:10</p><p>99:59</p><p><a href='https://example.org/fine'>Fine link</a></p><script>alert(1)</script><img src='http://10.0.2.2:8095/pixel'>",
                 "replies": [{"id": "h1", "post_id": x["id"], "author": {"name": "Ines", "badges": []}, "date": iso(1), "body_text": "Same ID as its parent.",
                              "body_html": None, "like_count": 1, "replies": []}]}]), query))
        if part == "files":
            files = [{"name": n, "role": "image", "type": "image", "mime": "image/jpeg", "size": os.path.getsize(archive_path(x["id"], n)),
                      "url": f"/files/posts/{x['id']}/{n}", "path": f"posts/{x['id']}/{n}", "post_id": x["id"], "saved": True}
                     for n in x.get("images", [])]
            files += [{"name": d["name"], "role": "document", "type": "pdf", "mime": "application/pdf", "size": d["size"],
                       "url": d["url"], "path": d["url"][7:], "preview": "/api/preview/" + d["url"][7:], "post_id": x["id"], "saved": True} for d in x.get("documents", [])]
            return handler.json({"files": files})
        if part in ("after", "next"):
            later = [y for y in ITEMS if y["show"] == x["show"] and y.get("episode") and x.get("episode") and y["episode"] == x["episode"] + 1]
            if os.environ.get("ROLLED"):
                if part == "next" and x["tab"] == "aftershow":
                    later = [y for y in ITEMS if y["tab"] == "aftershow" and y["id"] > x["id"]]
                following = item(later[0]) if later else None
                if part == "next":
                    return handler.json(following)
                rolled = [item(y) | {"after_this": y["covers"][-1] == x["id"]} for y in ITEMS if x["id"] in y.get("covers", [])]
                return handler.json({"item_id": x["id"], "rolled": rolled, "next": following})
            return handler.json({"item_id": x["id"], "rolled": [], "next": item(later[0]) if later else None})
    m = re.fullmatch(r"/api/progress/(\d+)", path)
    if m:
        x = find(int(m.group(1)))
        if body is not None:
            keep(x, int(m.group(1)), body.get("position", 0), bool(body.get("finished")), body.get("device"), body.get("player"))
        return handler.json(PROGRESS.get(x["id"]) or {"post_id": int(m.group(1)), "position": 0, "finished": False})
    return handler.json({"detail": "not found"}, 404)


# ---------------------------------------------------------------- the media coordinator

SAVED = {}
FINISHED = []
# Seen videos: all but the first two of Harbour Workshop
SEEN = {v[0] for v in VIDEOS[2:]}
# What Jellyfin was told of its play sessions
SESSIONS = []


def finish(video, device):
    """A TubeArchivist video finished on [device], as the coordinator hears of it."""
    SAVED[video] = {"youtube_id": video, "position": 0, "finished": True, "device": device, "source": "app",
                    "updated_at": time.strftime("%Y-%m-%dT%H:%M:%S+00:00", time.gmtime())}
    WATCH[video] = {"watched": True, "position": 0}
    FINISHED.append(SAVED[video])


# Topics: which there are in the user's order, what was put in them, and what was told of it
TOPICS = [["t_boats00001", "Boats"], ["t_radio00002", "Radio"]]
IN_TOPIC = {"hw_boat0001": "t_boats00001"}
PINNED = set()
RULE = [5]
TOLD = []
# The YouTube categories, for what Unsorted suggests; owls have none
CATEGORY = {"fn_marsh008": "Nature"}


def channel_place(cid):
    videos = sum(CHANNELS[v[1]][0] == cid for v in VIDEOS)
    topic = IN_TOPIC.get(cid)
    listed = SUBSCRIBED[cid] or cid in PINNED or (topic is None and RULE[0] is not None and videos >= RULE[0])
    return {"channel_id": cid, "topic_id": topic, "pinned": cid in PINNED, "listed": listed}


def topic_of(v):
    cid = CHANNELS[v[1]][0]
    if v[0] in IN_TOPIC:
        return IN_TOPIC[v[0]], "video"
    if cid in IN_TOPIC:
        return IN_TOPIC[cid], "channel"
    return (None if channel_place(cid)["listed"] else "unsorted"), None


def topic_shape(tid):
    mine = sorted((v for v in VIDEOS if topic_of(v)[0] == tid), key=lambda v: v[3])
    return {"id": tid, "name": dict(map(tuple, TOPICS)).get(tid), "videos": len(mine), "unseen": sum(v[0] not in SEEN for v in mine),
            "channels": sum(t == tid and c.startswith("UC") for c, t in IN_TOPIC.items()),
            "newest_download": int(NOW - mine[0][3] * DAY) if mine else None,
            "thumbs": [f"/cache/videos/{v[0][0].lower()}/{v[0]}.jpg" for v in mine[:4]]}


def topics_told(what, **ids):
    TOLD.append({"what": what, "topic_ids": [t[0] for t in TOPICS] + ["unsorted"], "youtube_ids": ids.get("videos", []),
                 "channel_ids": ids.get("channels", []), "device": "This phone"})


def topic_calls(handler, path, query, body):
    q = lambda k: query.get(k, [None])[0]
    if path == "/api/topics" and handler.command == "GET":
        return handler.json({"topics": [topic_shape(t[0]) for t in TOPICS], "unsorted": topic_shape("unsorted"),
                             "rule": {"channel_videos": RULE[0]}, "indexed": iso(0)})
    if path == "/api/topics":
        if body["name"].lower() in [t[1].lower() for t in TOPICS] + ["unsorted"]:
            return handler.json({"error": "There's a topic of that name", "code": "name_taken"}, 409)
        TOPICS.append([f"t_{uid(body['name'])[:10]}", body["name"]])
        topics_told("made")
        return handler.json({"topic": topic_shape(TOPICS[-1][0])})
    if path == "/api/topics/of":
        split = lambda k: [i for v in query.get(k, []) for i in v.split(",") if i]
        videos = {v[0]: v for v in VIDEOS}
        places = [(i, topic_of(videos[i]) if i in videos else (IN_TOPIC.get(i), None)) for i in split("youtube_ids")]
        return handler.json({"videos": [{"youtube_id": i, "topic_id": None if t == "unsorted" else t, "topic_by": by} for i, (t, by) in places],
                             "channels": [channel_place(c) for c in split("channel_ids")]})
    if path == "/api/topics/place":
        ids = body.get("youtube_ids", []) + body.get("channel_ids", [])
        for i in ids:
            if body["topic_id"] is None:
                IN_TOPIC.pop(i, None)
            else:
                IN_TOPIC[i] = body["topic_id"]
        topics_told("placed", videos=body.get("youtube_ids", []), channels=body.get("channel_ids", []))
        return handler.json({"topic": body["topic_id"] and topic_shape(body["topic_id"]), "changed": len(ids), "not_taken": []})
    if path == "/api/topics/rule":
        RULE[0] = body["channel_videos"]
        topics_told("rule", channels=[c[0] for c in CHANNELS])
        return handler.json({"rule": {"channel_videos": RULE[0]}})
    m = re.fullmatch(r"/api/topics/pins/([\w-]+)", path)
    if m:
        (PINNED.add if body["pinned"] else PINNED.discard)(m.group(1))
        topics_told("pinned", channels=[m.group(1)])
        return handler.json(channel_place(m.group(1)))
    m = re.fullmatch(r"/api/topics/(\w+)(/videos)?", path)
    if not m or m.group(1) not in [t[0] for t in TOPICS] + ["unsorted"]:
        return handler.json({"error": "No such topic", "code": "not_found"}, 404)
    tid = m.group(1)
    if m.group(2):
        found = sorted((v for v in VIDEOS if topic_of(v)[0] == tid), key=lambda v: v[3], reverse=q("order") == "asc")
        page, size = int(q("page") or 1), int(q("size") or 25)
        by_name = {t[1].lower(): t[0] for t in TOPICS}
        suggest = lambda v: {"topic_id": by_name.get(CATEGORY[v[0]].lower()), "name": CATEGORY[v[0]]} if v[0] in CATEGORY else None
        return handler.json({"videos": [ta_video(v) | {"topic_by": topic_of(v)[1]} | ({"suggested": suggest(v)} if tid == "unsorted" else {})
                                        for v in found[(page - 1) * size:page * size]],
                             "page": page, "size": size, "total": len(found), "indexed": iso(0)})
    at = next(n for n, t in enumerate(TOPICS) if t[0] == tid)
    if handler.command == "DELETE":
        TOPICS.pop(at)
        for i in [i for i, t in IN_TOPIC.items() if t == tid]:
            del IN_TOPIC[i]
        topics_told("deleted")
        return handler.json({"topic": None, "deleted": tid})
    body = body or {}
    if "name" in body:
        TOPICS[at][1] = body["name"]
    if "after" in body:
        moved = TOPICS.pop(at)
        TOPICS.insert(0 if body["after"] is None else next(n for n, t in enumerate(TOPICS) if t[0] == body["after"]) + 1, moved)
    if handler.command != "GET":
        topics_told("changed")
    placed = [{"channel_id": c[0], "name": c[1], "videos": sum(CHANNELS[v[1]][0] == c[0] for v in VIDEOS)} for c in CHANNELS if IN_TOPIC.get(c[0]) == tid]
    return handler.json({"topic": topic_shape(tid), "placed": placed})


def typos(a, b):
    """Letters wrong, missing, too many or swapped between two words."""
    rows = [[max(i, j) if not i or not j else 0 for j in range(len(b) + 1)] for i in range(len(a) + 1)]
    for i in range(1, len(a) + 1):
        for j in range(1, len(b) + 1):
            rows[i][j] = min(rows[i - 1][j] + 1, rows[i][j - 1] + 1, rows[i - 1][j - 1] + (a[i - 1] != b[j - 1]))
            if i > 1 and j > 1 and a[i - 1] == b[j - 2] and a[i - 2] == b[j - 1]:
                rows[i][j] = min(rows[i][j], rows[i - 2][j - 2] + 1)
    return rows[-1][-1]


def fits(asked, name):
    """0 for a name with every word asked, more with typos, None for one without."""
    have, total = re.findall(r"\w+", name.lower()), 0
    for word in re.findall(r"\w+", asked.lower()):
        most = 0 if len(word) < 4 else 1 if len(word) < 8 else 2
        best = min([0 if h.startswith(word) else typos(word, h) for h in have] or [99])
        if best > most:
            return None
        total += best
    return total


def search_call(handler, query):
    q = lambda k, d: int(query.get(k, [d])[0])
    asked = query["q"][0]

    def found(items, name):
        hits = [(fits(asked, name(i)), n, i) for n, i in enumerate(items)]
        return sorted((h for h in hits if h[0] is not None), key=lambda h: h[:2])
    channels = found(range(len(CHANNELS)), lambda i: CHANNELS[i][1])
    playlists = found(list(PLAYLISTS), lambda p: PLAYLISTS[p]["name"])
    videos = found(VIDEOS, lambda v: v[2])
    page, size = q("videos_page", 1), q("videos", 30)
    count = lambda hits: {"channels": 0, "playlists": 0, "videos": 0} | hits
    return handler.json({
        "q": asked, "indexed": iso(0) if flag("unread") is None else None,
        "channels": [{"channel_id": CHANNELS[i][0], "name": CHANNELS[i][1], "videos": 4, "channel": ta_channel(i), "listed": True, "near": t > 0}
                     for t, _, i in channels[:q("channels", 10)]],
        "playlists": [{"playlist": ta_playlist(p) | {"entry_count": 3}, "near": t > 0} for t, _, p in playlists[:q("playlists", 10)]],
        "videos": [ta_video(v) | {"near": t > 0} for t, _, v in videos[(page - 1) * size:page * size]],
        "total": count({"channels": len(channels), "playlists": len(playlists), "videos": len(videos)}),
        "exact": count({"channels": sum(t == 0 for t, _, _ in channels), "videos": sum(t == 0 for t, _, _ in videos)})})


# The apps' configurations, newest first. /api/client-configs/seed adds another phone's
CONFIGS = []


def secret_in(value, where="", secret=False):
    if isinstance(value, dict):
        for k, v in value.items():
            named = re.search("token|password|passwd|secret|apikey", re.sub("[^a-z0-9]", "", k.lower()))
            found = secret_in(v, f"{where}.{k}", secret or bool(named))
            if found:
                return found
    elif isinstance(value, list):
        return next((f for v in value if (f := secret_in(v, where, secret))), None)
    elif isinstance(value, str) and value and (secret or re.search(r"://[^/\s:@]*:[^/\s]+@", value)):
        return where
    return None


def config_calls(handler, path, body):
    now = time.strftime("%Y-%m-%dT%H:%M:%S+00:00", time.gmtime())
    if path == "/api/client-configs/seed":
        CONFIGS.insert(0, {"id": "old-phone-3_tubedroid-20261220T090000Z", "device": "Old phone", "device_id": 3, "this_device": False,
                           "app": "tubedroid", "app_version": "1.2.0-custom.247", "format": 1, "made": "2026-12-20T09:00:00+00:00",
                           "saved": "2026-12-20T09:00:00+00:00", "checked": now, "bytes": 900, "config": body})
        CONFIGS.append(CONFIGS[0] | {"id": "pc-4_winchivist-20261220T090000Z", "app": "winchivist", "device": "PC"})
        return handler.json({})
    if path == "/api/client-configs" and handler.command == "PUT":
        where = secret_in(body["config"])
        if where:
            return handler.json({"error": f"config seems to have a token or a password in it, at {where}", "code": "has_secret"}, 400)
        mine = next((c for c in CONFIGS if c["this_device"]), None)
        if mine and mine["config"] == body["config"]:
            mine["checked"] = now
            return handler.json({"id": mine["id"], "saved": False})
        cid = f"this-phone-1_{body['app']}-{time.strftime('%Y%m%dT%H%M%SZ', time.gmtime())}"
        CONFIGS.insert(0, body | {"id": cid, "device": "This phone", "device_id": 1, "this_device": True, "saved": now, "checked": now,
                                  "bytes": len(json.dumps(body["config"]))})
        return handler.json({"id": cid, "saved": True})
    if path == "/api/client-configs":
        return handler.json({"configs": [{k: v for k, v in c.items() if k != "config"} for c in CONFIGS]})
    one = next((c for c in CONFIGS if c["id"] == path.rsplit("/", 1)[1]), None)
    return handler.json(one or {"error": "No such configuration", "code": "not_found"}, 200 if one else 404)


# Continue watching: what was taken off it, and what the stream says of the rest
OFF_CONTINUE = set()
EVENTS = []
# Parts of videos marked by hand, by video and then by their ID
MARKED = {}


def segment_calls(handler, path, query, body):
    """The segments marked by hand. /api/segments/<video>/<id>?start=&end= is another device marking one."""
    shape = lambda vid: {"youtube_id": vid, "segments": sorted(MARKED.get(vid, {}).values(), key=lambda s: s["start"])}
    parts = path.split("/")[3:]
    if not parts:
        return handler.json({"videos": [shape(v) for v in ",".join(query["youtube_ids"]).split(",") if MARKED.get(v)]})
    if len(parts) == 1:
        return handler.json(shape(parts[0]))
    vid, segment = parts
    device = "This phone" if body or handler.command == "DELETE" else "Living room"
    if handler.command == "DELETE":
        if not MARKED.get(vid, {}).pop(segment, None):
            return handler.json({"error": "No such segment", "code": "not_found"}, 404)
        answer = {"deleted": True}
    else:
        what = body or {"start": float(query["start"][0]), "end": float(query["end"][0]), "category": "sponsor"}
        answer = {"id": segment, "device": device, "changed": iso_now()} | what
        MARKED.setdefault(vid, {})[segment] = answer
    EVENTS.append(("segments_changed", {"youtube_id": vid, "device": device}))
    handler.json(answer)


def iso_now():
    return time.strftime("%Y-%m-%dT%H:%M:%S+00:00", time.gmtime())


def place_of(vid):
    """Where a video is, as saved here or as TubeArchivist had it at the start, that by its age."""
    if vid in SAVED:
        return SAVED[vid]
    v = next(v for v in VIDEOS if v[0] == vid)
    return {"youtube_id": vid, "position": WATCH[vid]["position"], "finished": WATCH[vid]["watched"], "duration": LENGTH,
            "device": "Living room", "source": "app", "updated_at": iso(v[3])}


def coordinator(handler, path, query, body):
    if path == "/api/ping":
        return handler.json({"name": "media-coordinator", "version": "0.24.0", "contract": "0.18", "progress_writes": "on",
                             "features": ["devices", "events", "stream", "progress"] + (["history"] if flag("history") is not None else [])
                             + (["seen_videos", "seen_unmark"] if flag("seen") is not None else [])
                             + (["channel_sizes", "youtube_channels"] if flag("sizes") is not None else [])
                             + (["search"] if flag("search") is not None else [])
                             + (["removed_list", "removed_checked"] + (["removed_kinds"] if flag("removed_old") is None else []) if flag("removed") is not None else [])
                             + (["continue_remove"] if flag("continue") == "remove" else [])
                             + (["client_configs"] if flag("configs") is not None else [])
                             + (["segments"] if flag("segments") is not None else [])
                             + (["topics", "topic_suggestions", "channels_changed"] if flag("topics") is not None else []), "device": {"name": "This phone"}})
    if path == "/api/search" and flag("search") is not None:
        return search_call(handler, query)
    if path == "/api/removed" and flag("removed") is not None:
        # The first four, a reason each; the flag is how many YouTube hasn't been asked about yet
        reasons = ("private", "removed", "members_only", "account_terminated")
        size = int(query.get("size", ["100"])[0])
        videos = [ta_video(v) | {"active": False, "unavailable": {
            "reason": r, "words": "Made up.", "since": iso(1), "checked": iso(0)}} for v, r in zip(VIDEOS, reasons)]
        counts = {} if flag("removed_old") is not None else {"counts": {
            r: {"videos": 1, "media_size": v["media_size"], "duration": LENGTH + .5} for v, r in zip(videos, reasons)}}
        return handler.json({"videos": videos[:size], "total": 4, "checking": int(flag("removed")), "page": 1, "page_size": size,
                             "more": len(videos) > size, "indexed": iso(0)} | counts)
    if path.startswith("/api/client-configs") and flag("configs") is not None:
        return config_calls(handler, path, body)
    if path.startswith("/api/segments") and flag("segments") is not None:
        return segment_calls(handler, path, query, body)
    if path == "/api/channels/changed":
        topics_told("videos", channels=[c[0] for c in CHANNELS])
        return handler.json({"read": True})
    if path.startswith("/api/topics") and flag("topics") is not None:
        return topic_calls(handler, path, query, body)
    if path == "/api/channels/sizes" and flag("sizes") is not None:
        # YouTube's own counts, the other way around from TubeArchivist's; the last channel has none
        mine = {c[0]: [v for v in VIDEOS if v[1] == n] for n, c in enumerate(CHANNELS)}
        return handler.json({"indexed": iso(0), "total": {}, "channels": [
            {"channel_id": c[0], "name": c[1], "media_size": len(mine[c[0]]) * os.path.getsize(VIDEO), "videos": len(mine[c[0]]),
             "duration": len(mine[c[0]]) * LENGTH, "newest_download": int(NOW - (n + 1) * DAY),
             "subscribers": [905000, 804000, 703000, None][n], "subscribers_source": ["youtube", "youtube", "youtube", None][n],
             "youtube": None, "channel": ta_channel(n)} | (channel_place(c[0]) if flag("topics") is not None else {}) for n, c in enumerate(CHANNELS)]})
    if path == "/api/seen" and body:
        new = [i for i in body["youtube_ids"] if i not in SEEN]
        SEEN.update(new)
        return handler.json({"new": len(new)})
    if path == "/api/unsee":
        SEEN.discard(query["id"][0])
        return handler.json({})
    if path == "/api/seen/unseen":
        changed = [i for i in body["youtube_ids"] if i in SEEN]
        SEEN.difference_update(changed)
        return handler.json({"changed": len(changed)})
    if path == "/api/seen":
        asked = ",".join(query.get("youtube_ids", [])).split(",")
        return handler.json({"seen": [i for i in asked if i in SEEN], "unseen": [i for i in asked if i not in SEEN]})
    if path == "/api/seen/channels":
        counts = {c[0]: sum(v[1] == n and v[0] not in SEEN for v in VIDEOS) for n, c in enumerate(CHANNELS)}
        return handler.json({"since": iso(400), "indexed": iso(0), "unseen": sum(counts.values()),
                             "channels": [{"channel_id": c, "unseen": n} for c, n in counts.items() if n]})
    if path in ("/api/continue/remove", "/api/continue/restore") and flag("continue") == "remove":
        # From another device with ?id=
        ids = body["youtube_ids"] if body else query["id"]
        gone = path.endswith("remove")
        changed = [i for i in ids if (i in OFF_CONTINUE) != gone and place_of(i)["position"]]
        (OFF_CONTINUE.update if gone else OFF_CONTINUE.difference_update)(changed)
        if changed:
            EVENTS.append(("continue_changed", {"youtube_ids": changed, "removed": gone, "device": "This phone" if body else "Living room"}))
        return handler.json({"changed": len(changed)})
    if path == "/api/continue" and flag("continue") is not None:
        places = [place_of(v[0]) for v in VIDEOS if v[0] not in OFF_CONTINUE]
        return handler.json({"items": sorted((p for p in places if (p["position"] or 0) >= 10 and not p["finished"]),
                                             key=lambda p: p["updated_at"], reverse=True)})
    if path == "/api/progress" and handler.command == "PUT":
        saved = {"updated_at": iso_now()} | body | {"device": "This phone", "finished": bool(body.get("finished"))}
        if body.get("player"):
            OFF_CONTINUE.discard(body.get("youtube_id"))
        if flag("decides") is not None and body.get("finished") is None and body.get("duration"):
            # As the coordinator decides it, by its own rule
            saved["finished"] = body["duration"] - body["position"] <= min(5, body["duration"] * .05)
        SAVED[body.get("youtube_id") or body.get("jellyfin_id")] = saved
        FINISHED.append(saved)
        return handler.json(saved)
    if path == "/api/elsewhere":
        # Another device saves: ?video= or ?post=, and ?position= or ?finished=1
        q = lambda k: query.get(k, [None])[0]
        position, finished = float(q("position") or 0), q("finished") is not None
        if q("post"):
            keep(find(int(q("post"))), int(q("post")), position, finished, "Living room", "tv")
        else:
            SAVED[q("video")] = {"youtube_id": q("video"), "position": position, "finished": finished, "device": "Living room",
                                 "player": "tv", "source": "app", "duration": LENGTH, "updated_at": iso_now()}
            OFF_CONTINUE.discard(q("video"))
            if q("ta"):
                # The coordinator writes it to TubeArchivist too
                WATCH[q("video")] = {"watched": False, "position": position}
            FINISHED.append(SAVED[q("video")])
        return handler.json({})
    if path == "/api/kept":
        return handler.json({"archive": PROGRESS, "coordinator": SAVED, "jellyfin": SESSIONS})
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
        told, topics, events = len(FINISHED), len(TOLD), len(EVENTS)
        while True:
            for kind, change in EVENTS[events:]:
                events += 1
                event = {"id": 5000 + events, "type": kind, "at": iso(0), "data": change}
                handler.wfile.write(f"id: {5000 + events}\nevent: {kind}\ndata: {json.dumps(event)}\n\n".encode())
            for change in TOLD[topics:]:
                topics += 1
                event = {"id": 100 + topics, "type": "topics_changed", "at": iso(0), "data": change}
                handler.wfile.write(f"id: {100 + topics}\nevent: topics_changed\ndata: {json.dumps(event)}\n\n".encode())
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
    if m and m.group(1) == "logo":
        return handler.file(picture("jrwi/logo.jpg", (600, 600), ((240, 200, 20), (200, 120, 0)), "LOGO"))
    if m and "--" in m.group(1):
        return handler.file(picture(f"jrwi/show-{m.group(1)}.jpg", (1000, 562), ((190, 20, 30), (90, 5, 10)), "New poster"))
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
for x in ITEMS[:2] + [x for x in ITEMS if x["id"] == 112]:
    jf_add(f"jrwi-{x['id']}", "Episode", x["title"], parent="jrwi-tide", Path=f"/jrwi/{x['video']['jellyfin_path']}",
           ProviderIds={"jrwi": str(x["id"])}, SeriesId=uid("jrwi-tide"), SeriesName="Tide Tables", SeasonId=uid("jrwi-tide-s"),
           SeasonName="Season 1", IndexNumber=x.get("episode", 90), ParentIndexNumber=1, RunTimeTicks=LENGTH * 10_000_000,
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
        out["Chapters"] = [{"StartPositionTicks": t * 10_000_000, "Name": n, "ImageDateModified": "2026-01-01T00:00:00.0000000Z"}
                           for t, n in (((0, "Start"), (30, "The rest")) if not SCENES else (
                               (0, "Stripping the old paint"), (LENGTH // 5, "New ribs"), (LENGTH // 2, "Planking the hull"),
                               (LENGTH * 4 // 5, "First coat of varnish")))]
        if entry["_name"] == flag("no_chapters"):
            out["Chapters"] = []
        if SCENES and entry["_name"] != flag("no_previews"):
            out["Trickplay"] = {entry["Id"]: {"320": {"Width": 320, "Height": 180, "TileWidth": SHEET, "TileHeight": SHEET,
                                                      "ThumbnailCount": SCENES, "Interval": SCENE * 1000, "Bandwidth": 9000}}}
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
    m = re.fullmatch(r"/videos/[0-9a-f-]+/trickplay/320/(\d+)\.jpg", low)
    if m:
        time.sleep(float(flag("previews_slow") or 0))
        sheet = f"{DIR}/sheet-{m.group(1)}.jpg"
        return handler.file(sheet) if os.path.exists(sheet) else handler.json({}, 404)
    if low.startswith("/videos/") and "/stream" in low:
        if low not in STREAMED:
            STREAMED.append(low)
        time.sleep(float(flag("picture_late") or 0))
        return handler.file(VIDEO, video=STREAMED.index(low))
    if low.startswith("/audio/") and low.endswith("/main.m3u8"):
        LOG.write(f"{handler.what} -> 200\n")
        handler.send_response(200)
        text = f"#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:{LENGTH}\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:{LENGTH}.0,\nhls/0.aac\n#EXT-X-ENDLIST\n".encode()
        handler.send_header("Content-Type", "application/vnd.apple.mpegurl")
        handler.send_header("Content-Length", str(len(text)))
        handler.end_headers()
        handler.wfile.write(text)
        return None
    if low.startswith("/audio/") and low.endswith("/hls/0.aac"):
        name = f"{DIR}/sound.aac"
        if not os.path.exists(name):
            run("ffmpeg", "-y", "-i", AUDIO, "-c:a", "aac", "-b:a", "96k", name)
        return handler.file(name)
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
        time.sleep(float(flag("jf_slow") or 0))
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
    m = re.fullmatch(r"/(useritems|userplayeditems|userfavoriteitems)/([0-9a-f-]+)(/userdata)?", low)
    if m and flag("jf_marks") is not None and JF.get(m.group(2).replace("-", "")):
        entry = JF[m.group(2).replace("-", "")]
        if m.group(1) == "userplayeditems":
            entry["UserData"] |= {"Played": handler.command == "POST", "PlaybackPositionTicks": 0}
        elif m.group(1) == "useritems" and body:
            entry["UserData"] |= {k: body[k] for k in ("Played", "IsFavorite", "PlaybackPositionTicks") if body.get(k) is not None}
        return handler.json(entry["UserData"])
    if low.startswith("/sessions/playing") and flag("jf_down") is not None:
        return handler.json({}, 503)
    if low.startswith("/mediasegments/") or low == "/shows/nextup":
        return handler.json(jf_list([]))
    if low.startswith("/sessions/playing") and body:
        SESSIONS.append({"what": low.rsplit("/", 1)[1], "name": JF.get(str(body.get("ItemId")).replace("-", ""), {}).get("_name"),
                         "position": (body.get("PositionTicks") or 0) / 10_000_000, "paused": body.get("IsPaused")})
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
        kind = {"jpg": "image/jpeg", "mp4": "video/mp4", "mp3": "audio/mpeg", "pdf": "application/pdf", "aac": "audio/aac"}[path.rsplit(".", 1)[1]]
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
