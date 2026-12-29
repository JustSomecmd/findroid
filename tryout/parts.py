#!/usr/bin/env python3
"""A long turn of a transcript, with its parts (archiver contract v0.42): one lit at a time, tapped to play from it."""
from kit import *  # noqa: F403


def turn():
    """The long turn's bounds on the screen, or None."""
    for node in nodes():
        if "Sentence 0 of the long turn" in (node.get("text") or ""):
            return [int(n) for n in re.findall(r"\d+", node.get("bounds"))]
    return None


def tap_in(place, share, want, what):
    """Taps [share] of the way down the turn, and expects playback at about [want] seconds."""
    left, top, right, bottom = place
    tap_at((left + right) // 2, int(top + (bottom - top) * share), pause=1)
    at = session().get("position") or 0
    pause()
    result(want[0] <= at <= want[1] + 4, what, f"at {at}, wanted {want}")


setup(pref_player_autoplay_jrwi=False)
flag("hostile")  # the episodes with a transcript
step("the audio player")
start("Watch Later", 60)
tap("Switch to JRWI")
time.sleep(2)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
tap("Audio", exact=True, last=True, must=False, seconds=4)
listed = nodes()
place = find("Play", True, among=listed) or find("Listen", True, among=listed) or find("left", among=listed)
tap_at(*place, pause=6)
if not wait("Show the transcript", 4, must=False):
    tap("Now playing", must=False, seconds=3)
tap("Show the transcript", exact=True, pause=2)
shot("start")
seek(61 / LENGTH if "LENGTH" in globals() else .34)
time.sleep(3)
print("session", session())
pause()
shot("long-turn")
place = turn()
result(place is not None, "the long turn is on screen", session())
if place:
    before = place[1]
    tap_in(place, .70, (75, 90), "a tap on a later part plays from it")
    time.sleep(1)
    shot("later-part")
    place = turn()
    print("the turn was at", before, "and is at", place)
    if place:
        tap_in(place, .02, (60, 65), "a tap at its top plays from its start")
        shot("first-part")
crashed()
print("problems:", problems)
