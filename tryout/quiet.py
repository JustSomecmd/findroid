#!/usr/bin/env python3
"""Nothing is asked while the sleep timer is on: where to next, and a played download."""
from kit import *  # noqa: F403

QUESTION, DELETE = "Where to next?", "Delete the download?"
LAYOUT = "autoplay:top,sleep:top,listen:top,rotate:bottom"


def title():
    return (session().get("title") or "").split(",")[0]


def playing():
    return session().get("state") in ("PLAYING", "3")


def to_the_next(first):
    """Plays its last seconds; whether anything was asked before something else played."""
    end, was_asked = time.time() + 30, False
    while time.time() < end and title() == first:
        was_asked = was_asked or bool(find(QUESTION))
    return was_asked


setup(pref_player_autoplay=False, pref_player_autoplay_jrwi=True, pref_player_picture_in_picture_gesture=False,
      pref_player_buttons_menu=LAYOUT, pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("stream")

step("where to next, in the video player")
start("Watch Later", 60)
tap("Switch to JRWI")
time.sleep(2)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
play()
first = title()
press("Sleep timer")
tap("15 min", exact=True, pause=1.5)
seek(.88, controls())
resume()
was_asked = to_the_next(first)
time.sleep(3)
print("then", first, title(), session())
result(not was_asked, "not asked with the timer on")
result("Low Water" in title() and playing(), "the next episode plays at once", session())
shot("went-on")
pause()
first = title()
press("Sleep timer on")
tap("Turn off", exact=True, pause=1.5)
seek(.88, controls())
resume()
result(bool(wait(QUESTION, 25, must=False)), "asked again with it off", title())
crashed()

step("and in the audio player")
restart(pref_player_jrwi_next_version="audio")
start("Watch Later", 60)
tap("Switch to JRWI")
time.sleep(2)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
tap("Audio", exact=True, last=True, must=False, seconds=4)
listed = nodes()
tap_at(*(find("Play", True, among=listed) or find("Listen", True, among=listed) or find("left", among=listed)), pause=6)
if not find("Playback speed"):
    tap("Now playing", must=False, seconds=3, pause=2)
pause()
first = title()
tap("Sleep timer", exact=True, pause=1.5)
tap("15 min", exact=True, pause=3)
seek(.88)
print("at", session())
resume()
was_asked = to_the_next(first)
time.sleep(3)
result(not was_asked, "not asked with the timer on")
result(title() not in ("", first) and playing(), "goes on at once", (first, session()))
shot("audio-went-on")
crashed()

step("a played download")
stop()
start()
if not find("Switch to JRWI"):
    tap("Switch to TubeArchivist", seconds=40, pause=2)
open_page("wooden", "Rebuilding a wooden dinghy, part 2")
tap("Download", exact=True)
result(bool(wait("Delete", 90, exact=True, must=False)), "downloaded")
play()
press("Sleep timer")
tap("When this ends", exact=True, pause=1.5)
seek(.88, controls())
resume()
time.sleep(16)
s = session()
listed = words()
shot("ended")
print("ended", s, listed[:20])
result(s.get("state") not in ("PLAYING", "3"), "stopped at the end", s)
result(not any(DELETE in w for w in listed), "not asked about the download", listed)
shell("input keyevent HOME")
time.sleep(3)
start()
time.sleep(3)
for _ in range(3):
    if any(DELETE in w for w in words()):
        break
    back()
    start()
    time.sleep(2)
shot("asked-after")
result(any(DELETE in w for w in words()), "asked once somebody's back", words()[:30])
crashed()


def left():
    """What the sleep timer's sheet says is left, in either player, or None while it's off."""
    tap("Sleep timer", pause=1.5)
    listed = words()
    back()
    time.sleep(1)
    return left_in(listed)


def left_in(listed):
    """The time in the sheet, which has it over its buttons while the timer is on."""
    m = next((re.fullmatch(r"(\d+):(\d\d)", w) for w in listed[listed.index("Sleep timer") + 1:] if ":" in w), None) if "Turn off" in listed else None
    return int(m[1]) * 60 + int(m[2]) if m else None


step("the timer goes along to the sound and back")
stop()
start()
if not find("Switch to JRWI"):
    tap("Switch to TubeArchivist", seconds=40, pause=2)
open_page("wooden", "Rebuilding a wooden dinghy, part 1")
play()
press("Sleep timer")
tap("15 min", exact=True, pause=1.5)
press("Sound only", pause=6)
# Back to its start, as it's short and looking takes a while
pause()
seek(.1)
s = left()
shot("timer-went-along")
result(s is not None and 780 < s < 900, "Sound only: it's on in the audio player", s)
tap("Watch the video", pause=8)
pause()
press("Sleep timer on") if find("Sleep timer on", True, among=controls()) else press("Sleep timer")
listed = words()
s = left_in(listed)
result(s is not None and 700 < s < 900, "Show the video: and back in the video player", listed)
back()
crashed()

step("and with an episode that goes on in its audio")
restart(pref_player_jrwi_next_version="audio", pref_player_autoplay_jrwi=True)
start("Watch Later", 60)
tap("Switch to JRWI")
time.sleep(2)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
tap("Video", exact=True, must=False, seconds=4)
play()
first = title()
press("Sleep timer")
tap("15 min", exact=True, pause=1.5)
seek(.88, controls())
resume()
to_the_next(first)
time.sleep(5)
shot("went-on-in-audio")
print("then", title(), session(), words()[:20])
result(title() not in ("", first) and playing() and bool(find("Playback speed")), "the next goes on in the audio player", session())
s = left()
result(s is not None and 700 < s < 900, "with the timer still on", s)
crashed()
app_log()
print("problems:", problems)
