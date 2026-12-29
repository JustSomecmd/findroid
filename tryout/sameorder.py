#!/usr/bin/env python3
"""Continue watching has the same order with and without a connection."""
from kit import *  # noqa: F403

BOAT, STATION, LIST = "Rebuilding a wooden dinghy, part 1", "The station that never signed off", "quiet evenings"
ONE, SPARKS = "Tide Tables 1: The Lighthouse", "Lantern Company 1: Sparks"


def order(names, pause=5):
    """In which order these are on Home, each where it comes first."""
    time.sleep(pause)
    listed = [w.lower() for w in words()]
    end = next((i for i, w in enumerate(listed) if w.startswith("latest")), len(listed))
    found = {n: next((i for i, w in enumerate(listed[:end]) if n.lower() in w), None) for n in names}
    print("home", listed[:end], found, flush=True)
    return sorted((n for n in names if found[n] is not None), key=found.get)


def to_home():
    """Back to the tabs, whichever page is open."""
    for _ in range(5):
        if find("Switch to JRWI") or find("Switch to TubeArchivist"):
            break
        back()
    tap("Home", exact=True, last=True, pause=2)


def fetch(word, title, label="Delete"):
    open_page(word, title)
    tap("Download", exact=True)
    result(bool(wait(label, 90, exact=True, must=False)), f"{title} downloaded")
    to_home()


def home(offline_mode, jrwi=False):
    offline(offline_mode)
    start()
    time.sleep(3)
    if jrwi and find("Switch to JRWI"):
        tap("Switch to JRWI", pause=3)
    if not jrwi and find("Switch to TubeArchivist"):
        tap("Switch to TubeArchivist", pause=3)


def play_list():
    tap("Channels", exact=True, last=True)
    tap("Playlists", exact=True, pause=2)
    tap("Quiet evenings", pause=3)
    tap("Play all", exact=True, pause=6)
    time.sleep(10)
    pause()
    to_home()


setup(pref_player_autoplay=False, pref_player_picture_in_picture_gesture=False,
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("stream")
flag("continue", "remove")
start("Watch Later", 60)
fetch("dinghy", BOAT)
fetch("signed", STATION)
fetch("shortwave", "Shortwave for beginners")

step("a single video played after a playlist")
play_list()
time.sleep(1.2)
elsewhere(video="hw_boat0001", position=30, ta=1)
home(False)
online = order((BOAT, LIST))
shot("video-first-online")
result(online == [BOAT, LIST], "the video first", online)
home(True)
shown = order((BOAT, LIST))
shot("video-first-offline")
result(shown == online, "the same offline", shown)
home(False)
result(order((BOAT, LIST)) == online, "and online again")

step("the playlist after that")
play_list()
home(False)
online = order((BOAT, LIST))
result(online == [LIST, BOAT], "the playlist first", online)
home(True)
shown = order((BOAT, LIST))
result(shown == online, "the same offline", shown)

step("played offline")
open_page("dinghy", BOAT)
play()
resume(); time.sleep(5); pause()
to_home()
home(True)
shown = order((BOAT, LIST))
result(shown == [BOAT, LIST], "first offline", shown)
home(False)
shown = order((BOAT, LIST), 6)
result(shown == [BOAT, LIST], "first online too, as soon as it's sent", shown)
shot("played-offline-first-online")
crashed()

step("JRWI: played last on another device")
home(False, jrwi=True)
open_page("sparks", SPARKS)
tap("Download", exact=True)
result(bool(wait("Downloaded", 90, exact=True, must=False) or find("Delete", True)), "one downloaded")
tap("Play", exact=True, pause=6)
time.sleep(12)
pause()
to_home()
open_page("lighthouse", ONE)
tap("Audio", exact=True, last=True, must=False, seconds=4)
tap("Download", exact=True, pause=3)
result(bool(wait("Downloaded", 90, exact=True, must=False) or find("Delete", True)), "the other downloaded", words()[:16])
elsewhere(post=101, position=33)
home(False, jrwi=True)
online = order((ONE, SPARKS))
shot("jrwi-online")
result(online == [ONE, SPARKS], "the other device's first", online)
home(True, jrwi=True)
shown = order((ONE, SPARKS))
shot("jrwi-offline")
result(shown == online, "the same offline", shown)
crashed()
app_log()
print("problems:", problems)
