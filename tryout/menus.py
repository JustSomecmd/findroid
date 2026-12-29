#!/usr/bin/env python3
"""The menus of a video, a channel, a topic and a playlist: their groups, two lines side by side, and what a topic's and a playlist's do."""
import json
import urllib.request

from kit import *  # noqa: F403

WAVES, STATIC = "Shortwave for beginners", "The station that never signed off"
WORKSHOP = "UCharbourworkshop0000001"[:24]
REMOVE = "Remove from Continue watching"


def places(*names):
    """Where each of these lines of the open menu is, or None for one it doesn't have."""
    listed = nodes()
    head = max((middle(n)[1] for n in listed if n.get("content-desc") == "Drag handle"), default=0)
    out = {}
    for name in names:
        out[name] = next((tuple(map(int, re.findall(r"-?\d+", n.get("bounds")))) for n in listed
                          if n.get("text") == name and middle(n)[1] > head), None)
    return out


def in_rows(rows, what):
    """The lines in [rows], from top to bottom, those of a row side by side."""
    at = places(*[n for row in rows for n in row])
    print(what, at, flush=True)
    if not result(all(at.values()), f"{what}: every line", [n for n, p in at.items() if not p]):
        return
    middles = [[(at[n][1] + at[n][3]) // 2 for n in row] for row in rows]
    result(all(len({y // 12 for y in row}) == 1 or max(row) - min(row) < 12 for row in middles), f"{what}: side by side", middles)
    result(all(a[0] < b[0] for a, b in zip(middles, middles[1:])), f"{what}: in their order", middles)
    second = [at[row[1]][0] for row in rows if len(row) > 1]
    result(len(set(second)) <= 1, f"{what}: one second column", second)
    width = size()[0]
    result(all(p[2] <= width for p in at.values()), f"{what}: within the screen")


def hold_video(title):
    """Holds a video on Home, whose name the play queue's card may have too."""
    for _ in range(5):
        listed = nodes()
        named = [n for n in listed if (n.get("text") or "") or (n.get("content-desc") or "")]
        for i, node in enumerate(named):
            card = i > 0 and (named[i - 1].get("text") or "").startswith("Play queue")
            if title in (node.get("text") or "") and "Play queue" not in node.get("text") and not card and middle(node)[1] < size()[1] * .85:
                hold(middle(node))
                if result(find("Drag handle", True), f"a menu for {title}"):
                    return
        scroll(400)
    result(False, f"{title} on Home")


def vibrations():
    """When the phone vibrated for the app, as far as Android remembers."""
    listed = [l for l in (shell("dumpsys vibrator_manager") or "").splitlines() if APP in l]
    return {m.group(0) for l in listed for m in [re.search(r"\d\d:\d\d:\d\d\.\d{3}", l)] if m}


def topics():
    return [t["name"] for t in ask_server("/api/topics")["topics"]]


def tell_server(path, body, method="PUT"):
    urllib.request.urlopen(urllib.request.Request(f"http://localhost:8095{path}", method=method, headers={"Content-Type": "application/json"},
                                                  data=json.dumps(body).encode()))


def channels(tab):
    if not find("Switch to JRWI"):
        tap("Switch to TubeArchivist", seconds=40, pause=2)
    tap("Channels", exact=True, last=True, pause=3)
    listed = nodes()
    height = middle(next(n for n in listed if n.get("text") == "Playlists"))[1]
    tap_at(*next(middle(n) for n in listed if n.get("text") == tab and abs(middle(n)[1] - height) < 20), pause=3)


def in_playlist(name):
    """The videos TubeArchivist has in the playlist of this name, or none when there's no such playlist."""
    ask = urllib.request.Request("http://localhost:8000/api/playlist/", headers={"Authorization": "Token ta-token"})
    found = json.load(urllib.request.urlopen(ask))["data"]
    return next(([e["youtube_id"] for e in p["playlist_entries"]] for p in found if p["playlist_name"] == name), [])


def name_it(name):
    """Another name in the dialog's field, in place of what's in it."""
    field = next(n for n in nodes() if (n.get("class") or "").endswith("EditText"))
    tap_at(*middle(field))
    shell("input keyevent KEYCODE_MOVE_END")
    shell("input keyevent " + " ".join(["67"] * (len(field.get("text") or "") + 2)))
    type_in(name)


setup(pref_player_autoplay=False, pref_player_picture_in_picture_gesture=False,
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
for name in ("stream", "seen", "sizes", "topics", "own_playlist"):
    flag(name)
flag("continue", "remove")
elsewhere(video="nr_static05", position=20, ta=1)
time.sleep(1.2)
elsewhere(video="nr_waves006", position=25, ta=1)

step("a video's menu")
start("Watch Later", 60)
time.sleep(4)
hold_video(STATIC)
shot("video")
in_rows([("Play next", "Add to queue"), ("Watch Later", "Save to playlist"), ("Move to topic",), ("Mark watched", "Mark unseen"), ("Share",), (REMOVE,)], "a video")
tap("Add to queue", exact=True, pause=3)
hold_video(STATIC)
shot("video-queued")
in_rows([("Play next",), ("Remove from the queue",), ("Open the play queue (1)",), ("Watch Later", "Save to playlist")], "a video in the queue")
back()
time.sleep(1.5)
stop()
start("Watch Later", 60)
time.sleep(4)
hold_video(WAVES)
shot("video-with-queue")
in_rows([("Play next", "Add to queue"), ("Open the play queue (1)",), ("Watch Later", "Save to playlist"), ("Move to topic",),
         ("Mark watched", "Mark unseen"), ("Share",), (REMOVE,)], "a video while something waits")
tap("Mark watched", exact=True, pause=4)
result(any("nr_waves006" in l for l in asked("PUT /api/progress") + asked("/api/watched/")), "the right one of two is done")

step("a narrow phone")
shell("wm density 480")
time.sleep(3)
stop()
start("Watch Later", 60)
time.sleep(4)
hold_video(STATIC)
shot("narrow")
at = places("Watch Later", "Save to playlist", "Mark watched", "Mark unseen")
print("narrow", at)
result(all(at.values()) and at["Watch Later"][1] == at["Save to playlist"][1] and at["Mark watched"][1] == at["Mark unseen"][1], "still side by side", at)
back()
shell("wm density reset")

step("large text")
shell("settings put system font_scale 2.0")
time.sleep(3)
stop()
start("Watch Later", 60)
time.sleep(4)
hold_video(STATIC)
shot("large")
listed = words()
print("large", listed[-14:])
result("Save to Watch Later" in listed and "Watch Later" not in listed[listed.index("Save to Watch Later"):], "each on a row of its own, with its whole name", listed[-14:])
back()
shell("settings put system font_scale 1.0")
time.sleep(3)

step("a hold vibrates once")
stop()
start("Watch Later", 60)
time.sleep(4)
before = vibrations()
hold_video(STATIC)
time.sleep(1)
felt = sorted(vibrations() - before)
if before or felt:
    result(len(felt) == 1, "once for a video", felt)
else:
    print("this Android doesn't say when it vibrated", (shell("dumpsys vibrator_manager") or "")[-1500:])
back()

step("a channel's menu")
IN = "Take out of Radio"
tell_server(f"/api/topics/pins/{WORKSHOP}", {"pinned": True})
tell_server("/api/topics/place", {"topic_id": "t_radio00002", "channel_ids": [WORKSHOP]}, "POST")
stop()
start("Watch Later", 60)
channels("Channels")
time.sleep(2)
hold("Harbour Workshop")
shot("channel")
in_rows([("Move to topic", "Unpin"), (IN,), ("Mark all as seen",), ("Unsubscribe",)], "a channel")
tap("Unpin", exact=True, pause=4)
result(ask_server(f"/api/topics/of?channel_ids={WORKSHOP}")["channels"][0]["pinned"] is False, "unpinned")

step("a topic's menu")
tap("Topics", exact=True, pause=3)
hold("Unsorted", True)
shot("unsorted")
result(not find("Drag handle", True), "Unsorted has none", words()[:20])
if not find("New topic", True):
    back()
hold("Radio", True)
shot("topic")
in_rows([("Channels in this topic",), ("Rename topic",), ("Move up", "Move down"), ("Move to top",), ("Delete topic",)], "a topic")
tap("Move down", exact=True, pause=2)
result(topics() == ["Boats", "Radio"], "the last one can't go lower", topics())
if not find("Move up", True):
    hold("Radio", True)
tap("Move up", exact=True, pause=4)
result(topics() == ["Radio", "Boats"], "one higher", topics())
hold("Radio", True)
tap("Channels in this topic", exact=True, pause=3)
shot("topic-channels")
result(find("Harbour Workshop", True, last=True) and find("Take out", True), "the channels in it", words()[-8:])
back()
time.sleep(1.5)
hold("Radio", True)
tap("Rename topic", exact=True, pause=2)
name_it("Waves")
shot("topic-rename")
tap("Rename", exact=True, pause=4)
result(topics() == ["Waves", "Boats"] and find("Waves", True), "another name, on the page too", topics())
hold("Waves", True)
tap("Delete topic", exact=True, pause=2)
shot("topic-delete")
tap("Delete topic", exact=True, last=True, pause=4)
result(topics() == ["Boats"] and not find("Waves", True), "gone after asking", topics())
tap("Boats", exact=True, pause=4)
tap("More options", exact=True, pause=2)
shot("topic-from-its-page")
listed = words()
result("Rename topic" in listed and "Move up" not in listed, "the same menu on its page, without places to move the only one to", listed[-8:])
back(2)
time.sleep(1.5)

step("a playlist's menu")
channels("Playlists")
time.sleep(2)
shot("playlists")
hold("Sunday evening")
shot("playlist")
listed = words()
result(any("Your playlist · 3 videos" == w for w in listed), "whose it is and how many", listed[-14:])
in_rows([("Play next", "Add to queue"), ("Open the play queue (1)",), ("Save to playlist", "Make a copy"), ("Rename",), ("Remove watched videos",), ("Delete playlist",)], "a playlist")
tap("Add to queue", exact=True, pause=5)
hold("Sunday evening")
result(find("Open the play queue (4)", True), "its three videos in the queue", words()[-10:])
tap("Make a copy", exact=True, pause=2)
name_it("Monday")
tap("Create", exact=True, pause=6)
shot("playlist-copied")
result(find("Monday", True) and len(in_playlist("Monday")) == 3, "copied with its videos", words()[:40])
hold("Monday", True)
tap("Remove watched videos", exact=True, pause=6)
left = in_playlist("Monday")
result("hw_knots003" not in left and "hw_boat0002" in left, "without those watched", left)
hold("Monday", True)
tap("Rename", exact=True, pause=2)
name_it("Tuesday")
tap("Rename", exact=True, last=True, pause=6)
shot("playlist-renamed")
result(find("Tuesday", True) and not find("Monday", True) and in_playlist("Tuesday") == left, "another name", words()[:40])
hold("Tuesday", True)
tap("Save to playlist", exact=True, pause=4)
shot("playlist-save")
result(find("New playlist") and find("Watch Later", True, last=True), "its videos to another playlist", words()[-12:])
tap("Done", exact=True, pause=2)
hold("Tuesday", True)
tap("Delete playlist", exact=True, pause=2)
shot("playlist-delete")
tap("Delete playlist", exact=True, last=True, pause=6)
result(not find("Tuesday", True) and not in_playlist("Tuesday"), "deleted after asking", words()[:40])
hold("Quiet evenings")
shot("playlist-youtube")
listed = words()
result(find("Share", True) and find("Make a copy", True) and not find("Rename", True) and not find("Delete playlist", True), "one from YouTube is shared, not changed", listed[-10:])
back()
time.sleep(1.5)
tap("Sunday evening", pause=4)
tap("Playlist options", exact=True, pause=2)
shot("playlist-from-its-page")
in_rows([("Play next",), ("Remove from the queue",), ("Save to playlist", "Make a copy"), ("Rename",), ("Remove watched videos",), ("Delete playlist",)], "a playlist on its page")
back(2)
time.sleep(1.5)

step("JRWI's menus")
tap("Home", exact=True, last=True, pause=3)
tap("Switch to JRWI", pause=5)
shot("jrwi-home")
print("jrwi", words()[:40])
open_page("salt", "Tide Tables 3: The Salt Road")
tap("Queue", exact=True, pause=4)
shot("jrwi-page-menu")
for _ in range(4):
    back()
    if find("Shows", True, last=True) and find("Switch to TubeArchivist"):
        break
tap("Shows", exact=True, last=True, pause=3)
tap("Tide Tables", pause=4)
scroll(500)
hold("Tide Tables 3: The Salt Road", pause=5)
shot("jrwi-menu")
in_rows([("Play next", "Add to queue"), ("Open the play queue (4)",)], "an episode")
result(not any(find(w, True) for w in ("Watch Later", "Save to playlist", "Move to topic", "Share")), "nothing of TubeArchivist's")
crashed()
print("problems:", problems)
