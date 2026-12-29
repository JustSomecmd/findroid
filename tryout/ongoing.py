#!/usr/bin/env python3
"""Continue watching on TubeArchivist Home: taking something off it, Undo, and what puts it back."""
from kit import *  # noqa: F403

REMOVE = "Remove from Continue watching"
BOAT, WAVES, OWLS = "Rebuilding a wooden dinghy, part 1", "Shortwave for beginners", "Listening for owls"


def home(pause=4):
    stop()
    start("Watch Later", 60)
    time.sleep(pause)


def ongoing():
    """What's on Continue watching, the big one at the top first."""
    listed = [w for w in words() if w]
    end = next((i for i, w in enumerate(listed) if w.startswith("Latest videos")), len(listed))
    return [next((t for t in (BOAT, WAVES, OWLS) if t in w), None) or w for w in listed[:end]
            if any(t in w for t in (BOAT, WAVES, OWLS)) or "quiet evenings" in w.lower()]


def titles():
    out = []
    for w in ongoing():
        if w not in out:
            out.append(w)
    return out


def off():
    return [l for l in asked("POST /api/continue/remove")]


setup(pref_player_autoplay=False, pref_player_picture_in_picture_gesture=False,
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("stream")
flag("continue", "remove")
elsewhere(video="nr_waves006", position=20, ta=1)
time.sleep(1.2)
elsewhere(video="hw_boat0001", position=25, ta=1)
time.sleep(1.2)
elsewhere(video="fn_owls0009", position=30, ta=1)

step("three on Continue watching")
home()
shot("home")
print("home", words()[:40])
result(titles() == [OWLS, BOAT, WAVES], "the last played first", titles())

step("off it, from the menu")
hold(WAVES)
shot("menu")
listed = words()
print("menu", listed[-14:])
result(REMOVE in listed, "the menu has it")
tap(REMOVE, exact=True, pause=1)
shot("removed")
seen = words()
result("Removed from Continue watching" in seen and "Undo" in seen, "says so, with Undo", seen[-8:])
result(WAVES not in titles(), "and it's gone", titles())
result("nr_waves006" in (off() or [""])[-1], "through the coordinator", off()[-1:])
time.sleep(6)
result(WAVES not in titles() and not find("Undo", True), "it stays off, and the message goes", titles())
result(kept()["coordinator"]["nr_waves006"]["position"] == 20, "its place is as it was", kept()["coordinator"]["nr_waves006"])

step("Undo")
hold(BOAT)
tap(REMOVE, exact=True, pause=.6)
tap("Undo", exact=True, pause=3)
result(titles() == [OWLS, BOAT], "back in its old spot", titles())
result(bool(asked("POST /api/continue/restore")), "through the coordinator")

step("the big one at the top")
hold(OWLS)
shot("menu-of-the-hero")
tap(REMOVE, exact=True, pause=3)
result(titles() == [BOAT], "the next one takes its place", titles())
shot("next-in-its-place")

step("played again, it's back")
open_page("shortwave", WAVES)
print("page", words()[:14])
play()
s = session()
result(17 < s.get("position", 0) < 40, "it goes on from where it was", s)
resume(); time.sleep(3); pause()
back(3)
start("Watch Later", 40)
time.sleep(4)
shot("back-on-it")
result(titles()[:1] == [WAVES], "and leads Continue watching", titles())

step("another device takes one off, and puts it back")
ask_server("/api/continue/remove?id=hw_boat0001")
time.sleep(5)
result(BOAT not in titles(), "gone here too", titles())
ask_server("/api/continue/restore?id=hw_boat0001")
time.sleep(5)
result(BOAT in titles(), "and back", titles())

step("a playlist")
tap("Channels", exact=True, last=True)
tap("Playlists", exact=True, pause=2)
tap("Quiet evenings", pause=3)
tap("Play all", exact=True, pause=6)
time.sleep(12)
pause()
back(3)
home()
shot("with-a-playlist")
print("home", words()[:30])
result(any("quiet evenings" in w.lower() for w in words()), "the playlist is on it", titles())
hold(next(w for w in words() if "quiet evenings" in w.lower()))
shot("menu-of-a-playlist")
listed = words()
result(REMOVE in listed and "Open the playlist" in listed, "its menu has both", listed[-14:])
tap("Open the playlist", exact=True, pause=3)
result("Play all" in words(), "opens the playlist's page", words()[:12])
back()
time.sleep(2)
hold(next(w for w in words() if "quiet evenings" in w.lower()))
tap(REMOVE, exact=True, pause=1)
shot("playlist-removed")
tap("Undo", exact=True, pause=3, must=False)
result(any("quiet evenings" in w.lower() for w in words()), "Undo puts it back", titles())
hold(next(w for w in words() if "quiet evenings" in w.lower()))
tap(REMOVE, exact=True, pause=6)
result(not any("quiet evenings" in w.lower() for w in words()), "off it", titles())
result("The station that never signed off" not in " ".join(words()[:12]), "and its video doesn't take its place", words()[:14])
home()
result(not any("quiet evenings" in w.lower() for w in words()[:20]), "still off after a restart", titles())

step("nowhere else")
scroll(900)
place = next((n for n in nodes() if "Salt Road" in (n.get("text") or "") and middle(n)[1] < 1900), None)
if place is not None:
    hold(middle(place))
    listed = words()
    shot("menu-of-a-latest-video")
    result(REMOVE not in listed and "Watch Later" in " ".join(listed), "not in the menu of a latest video", listed[-12:])
    back()
tap("Switch to JRWI", pause=5, must=False)
print("jrwi", words()[:20])
crashed()

step("without the coordinator's call")
flag("continue", "on")
elsewhere(video="fn_owls0009", position=30, ta=1)
home()
hold(OWLS)
listed = words()
result(REMOVE not in listed and len(listed) > 5, "the menu is without it", listed[-12:])
back()

step("offline, what was taken off stays off")
flag("continue", "remove")
home()
tap("Search", exact=True)
shell("input text 'dinghy'")
time.sleep(2)
shell("input keyevent ENTER")
time.sleep(1.5)
tap_at(*wait(BOAT, last=True), pause=2.5)
tap("Download", exact=True)
result(bool(wait("Delete", 90, exact=True, must=False)), "downloaded")
back(3)
home()
result(BOAT in titles(), "on it while online", titles())
offline(True)
start("Watch Later", 60) if False else start()
time.sleep(5)
print("offline before", words()[:20])
result(BOAT in " ".join(words()[:16]), "on it offline too", words()[:16])
offline(False)
home()
hold(BOAT)
tap(REMOVE, exact=True, pause=7)
offline(True)
start()
time.sleep(5)
shot("offline")
flat = " ".join(words())
cut = flat.split("Latest videos")[0]
print("offline after", words()[:20])
result("Continue watching" not in cut, "off it offline", words()[:16])
crashed()
app_log()
print("problems:", problems)
