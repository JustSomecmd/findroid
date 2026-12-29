#!/usr/bin/env python3
"""The sleep timer's rewind in the video player: by itself, by its button, into the video before, and when not."""
from kit import *  # noqa: F403

LAYOUT = "playlist:top,autoplay:top,sleep:top,listen:top,rotate:bottom"
setup(pref_player_autoplay=True, pref_player_buttons_menu=LAYOUT, pref_player_picture_in_picture_gesture=False,
      pref_sleep_rewind="on", pref_sleep_rewind_length="5", pref_sleep_dim="50",
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("stream")
flag("sponsor", "hw_boat0001")
flag("decides")


def title():
    return (session().get("title") or "").split(",")[0]


def playing():
    return session().get("state") in ("PLAYING", "3")


def place(video):
    return kept()["coordinator"].get(video, {})


def saves(video):
    return [l for l in asked("PUT /api/progress") if video in l]


def one_minute():
    """Sets the timer to run out a minute from now, which is the soonest it goes, and plays."""
    pause()
    press("Sleep timer")
    tap("5 min", exact=True, pause=1.5)
    press("Sleep timer on")
    tap("−5 min", exact=True, pause=1)
    back()
    resume()


def until_it_stops(seconds=80):
    end = time.time() + seconds
    while time.time() < end:
        if not playing():
            time.sleep(3)
            return True
        time.sleep(2)
    return False


def open_at(video, position, word, name):
    elsewhere(video=video, position=position, ta=1)
    stop()
    start("Watch Later", 60)
    open_page(word, name)
    play()


step("back within a video, once it stops")
open_at("hw_boat0002", 300, "dinghy", "Rebuilding a wooden dinghy, part 2")
at = session()["position"]
result(290 < at < 320, "goes on at five minutes", session())
one_minute()
began = time.time()
controls()
shot("dimmed-with-controls")
time.sleep(5)
shot("dimmed")
result(until_it_stops(), "the timer stops it")
listened = time.time() - began
s = session()
print("stopped", s, "after", round(listened))
expected = at + listened + 12 - 300
result(abs(s["position"] - expected) < 25, "five minutes back", (s, round(expected)))
shot("gone-back")
seen = " | ".join(words())
result("Go back to" in seen, "offers the way back", seen[-200:])
saved = place("hw_boat0002")
result(abs((saved.get("position") or 0) - s["position"]) < 5 and not saved.get("finished"), "saved there", saved)
place_back = find("Go back to")
if place_back:
    stopped = s["position"] + 300
    tap_at(*place_back, pause=3)
    s = session()
    result(-5 < s["position"] - stopped < 25 and playing(), "and it plays on from where it stopped", s)
pause()
crashed()

step("by hand, with its button")
elsewhere(video="hw_boat0002", position=400, ta=1)
open_at("hw_boat0002", 400, "dinghy", "Rebuilding a wooden dinghy, part 2")
press("Sleep timer")
result("Rewind 5 min" not in words(), "no button before it's set")
tap("5 min", exact=True, pause=1.5)
press("Sleep timer on")
shot("sheet-with-the-button")
before = session()["position"]
tap("Rewind 5 min", exact=True, pause=3)
s = session()
result(abs(s["position"] - (before - 300)) < 15 and s["state"] != "PAUSED", "goes back and plays on", (round(before), s))
result(find("Sleep timer on", True, among=controls()) is not None, "the timer stays on")
shot("after-the-button")

step("not when paused by hand")
pause()
press("Sleep timer on")
tap("−5 min", exact=True, pause=1)
back()
resume()
time.sleep(3)
pause()
s = session()
time.sleep(66)
after = session()
result(abs(after["position"] - s["position"]) < 3, "it stays where it was paused", (s, after))
result("Sleep timer on" not in words() and find("Sleep timer", True, among=controls()) is not None, "and the timer is off")

step("not after leaving the video")
resume()
one_minute()
time.sleep(4)
s = session()
back(2)
time.sleep(3)
left = place("hw_boat0002").get("position")
time.sleep(68)
result(abs((place("hw_boat0002").get("position") or 0) - left) < 2 and abs(left - s["position"]) < 12, "the place is where it was left", (s, left, place("hw_boat0002")))
crashed()

step("into the video before")
elsewhere(video="nr_static05", position=560, ta=1)
stop()
start("Watch Later", 60)
tap("Channels", exact=True, last=True)
tap("Playlists", exact=True, pause=2)
tap("Quiet evenings", pause=3)
tap("Play all", exact=True, pause=6)
pause()
controls()
first = title()
at = session()["position"]
print("playlist at", first, at)
result(first == "The station that never signed off" and at > 550, "the first video near its end", session())
one_minute()
time.sleep(max(0, 600 - at) + 6)
print("then", title(), session(), place("nr_static05"))
result(title() != first, "the next one plays", title())
result(place("nr_static05").get("finished") is True, "the first is watched", place("nr_static05"))
second = "nr_waves006" if "Shortwave" in title() else "nr_live0007"
result(until_it_stops(70), "the timer stops it")
time.sleep(4)
s = session()
print("after", s)
result(title() == first and 240 < s["position"] < 400, "back in the first one", s)
shot("in-the-one-before")
saved = place("nr_static05")
result(not saved.get("finished") and abs((saved.get("position") or 0) - s["position"]) < 6, "which isn't watched any more", saved)
saved = place(second)
result((saved.get("position") or 0) < 20 and not saved.get("finished"), "the second starts over", saved)
place_back = find("Go back to")
result(place_back is not None, "offers the way back")
if place_back:
    tap_at(*place_back, pause=5)
    result(title() != first and playing(), "to the second one", session())
    result(place("nr_static05").get("finished") is True, "and the first is watched again", place("nr_static05"))
pause()
crashed()

step("when this ends")
open_at("hw_knots003", 570, "knots", "Five knots worth knowing")
print("knots at", session())
count = len(saves("hw_knots003"))
press("Sleep timer")
tap("When this ends", exact=True, pause=1)
resume()
result(until_it_stops(50), "it stops at the end")
time.sleep(4)
s = session()
result(230 < s["position"] < 330, "five minutes back from the end", s)
new = saves("hw_knots003")[count:]
result(not any('"finished": true' in l for l in new), "never watched for the servers", new[-3:])
shot("back-from-the-end")
crashed()

step("a sponsor is skipped by itself while it's on")
open_at("hw_boat0001", 30, "dinghy", "Rebuilding a wooden dinghy, part 1")
resume()
end = time.time() + 25
while time.time() < end and session()["position"] < 42:
    time.sleep(.5)
pause()
controls()
seen = " | ".join(words())
s = session()
print("without the timer", s, seen[-160:])
result(s["position"] < 56 and "Skip" in seen, "without it there's a button", s)
shot("a-button")
pause()
open_at("hw_boat0001", 30, "dinghy", "Rebuilding a wooden dinghy, part 1")
press("Sleep timer")
tap("5 min", exact=True, pause=1)
resume()
end = time.time() + 25
while time.time() < end and session()["position"] < 40:
    time.sleep(.5)
time.sleep(1.5)
s = session()
result(s["position"] >= 55, "with it the sponsor is skipped", s)
crashed()
app_log()
print("problems:", problems)
