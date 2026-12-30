#!/usr/bin/env python3
"""Once a video of TubeArchivist's is over: more of its channel, and whether anybody is still watching."""
from kit import *  # noqa: F403

QUESTION = "Are you still watching?"
MORE = "More from Harbour Workshop"


def title():
    return (session().get("title") or "").split(",")[0] if "Harbour log" not in (session().get("title") or "") \
        else ", ".join((session().get("title") or "").split(", ")[:2])


def playing():
    return session().get("state") in ("PLAYING", "3")


def seen(*parts):
    flat = " | ".join(words())
    return all(p in flat for p in parts)


def to_end(what=MORE, seconds=30):
    """From wherever it is to its last seconds, and on to [what]. That counts as being there."""
    pause()
    seek(.9, controls())
    resume()
    return bool(wait(what, seconds, must=False))


def open_video(word, name):
    stop()
    start("Watch Later", 60)
    open_page(word, name)
    listed = nodes()
    place = find("Play", True, among=listed) or find("left", among=listed)
    if place is None:
        return result(False, f"a play button for {name}", words())
    tap_at(*place, pause=6)


def in_row(*names):
    """The videos offered, by where they are: from the left, or from the top."""
    listed = nodes()
    places = [(find(n, among=listed), n) for n in names]
    if any(p is None for p, _ in places):
        return False
    order = sorted(places, key=lambda p: (round(p[0][1] / 60), p[0][0]))
    return [n for _, n in order] == list(names)


setup(pref_player_autoplay=True, pref_player_picture_in_picture_gesture=False,
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("seen")

step("the row, with the first one's seconds")
open_video("dinghy", "Rebuilding a wooden dinghy, part 1")
result(to_end(), "more of the channel at the end", words())
shot("row")
now = words()
print("row", now)
result(bool(re.search(r"Plays in \d", " | ".join(now))), "with the seconds")
result("Cancel" in now and "Up next in" not in " | ".join(now), "Cancel, and no Up next")
result(find("Player settings", True) and not find("Rewind", True), "the top bar alone over it")
result("Sharpening a chisel in a minute" not in now, "no short among them")
if not wait("dinghy, part 2", 1, must=False):
    result(False, "the unseen one is there", now)
for _ in range(12):
    if "part 2" in title() or not seen(MORE):
        break
    time.sleep(1)
time.sleep(3)
result("Rebuilding a wooden dinghy" in title() and playing(), "the first one plays on its own", session())
result(not seen(MORE), "the row is gone")
shot("on-its-own")

step("nobody touches anything")
# Only looked at from here: the whole of it plays
came = None
for _ in range(100):
    if find(QUESTION):
        came = True
        break
    time.sleep(1)
result(came, "asks whether anybody is still watching", words())
shot("still-watching")
print("question", words())
result(seen("After", "part 2", "Yes, keep watching", "No, stop here"), "with what ended, and both answers")
result(not find("Player settings", True), "nothing of the player over it")
time.sleep(12)
result(find(QUESTION) and not playing(), "it waits")
tap("Yes, keep watching", exact=True, pause=1)
result(bool(wait(MORE, 5, must=False)), "then the row")
shot("row-after-yes")
result(in_row("Harbour log, day 0", "Harbour log, day 1", "Harbour log, day 2"), "the newest that weren't watched", words())
tap("Harbour log, day 2", pause=6)
result("day 2" in (session().get("title") or "") and playing(), "a tap plays that one", session())

step("one that was picked isn't asked about")
result(to_end(), "more of the channel at its end")
result(not find(QUESTION), "without the question")
tap("Cancel", exact=True, pause=1)
time.sleep(10)
shot("cancelled")
flat = " | ".join(words())
result(MORE in flat and "Plays in" not in flat and "Harbour log, day 0" in flat, "Cancel leaves the row up", flat)
result(not playing(), "and nothing plays", session())

step("the row put away")
tap("Close", exact=True, pause=2)
shot("put-away")
result(not seen(MORE) and find("Rewind", True), "the row is gone, and the controls are back", words())
result(not playing(), "it stands at its end", session())
resume()
time.sleep(4)
result("day 2" in (session().get("title") or "") and playing() and (session().get("position") or 99) < 20,
       "play starts it over", session())

step("the next button, and back")
controls()
shell("input keyevent KEYCODE_MEDIA_NEXT")
time.sleep(5)
result("day 0" in (session().get("title") or ""), "next is the first of the row", session())
shell("input keyevent KEYCODE_MEDIA_PREVIOUS")
time.sleep(2)
shell("input keyevent KEYCODE_MEDIA_PREVIOUS")
time.sleep(4)
result("day 2" in (session().get("title") or ""), "previous is the one that played before", session())

step("upright")
press("Player settings")
line("Rotate screen", pause=3)
result(to_end(), "more of the channel upright")
shot("upright")
time.sleep(1)
result(bool(re.search(r"Plays in \d", " | ".join(words()))) or playing(), "with the seconds", words())

step("with autoplay off")
restart(pref_player_autoplay=False)
open_video("day", "Harbour log, day 7")
result(to_end(), "more of the channel with autoplay off too")
time.sleep(10)
shot("autoplay-off")
flat = " | ".join(words())
result(MORE in flat and "Plays in" not in flat and find("Close", True), "waits without seconds", flat)
result(not playing(), "nothing plays", session())
tap("Harbour log, day 0", pause=6)
result("day 0" in (session().get("title") or "") and playing(), "a tap plays it", session())

step("a playlist asks too")
restart(pref_player_autoplay=True)
start("Watch Later", 60)
tap("Channels", exact=True, last=True)
tap("Playlists", exact=True, pause=2)
tap("Quiet evenings", pause=3)
tap("Play all", exact=True, pause=6)
pause()
seek(.9, controls())
resume()
time.sleep(16)
result(title() == "Shortwave for beginners", "the second goes on by itself", session())
result(bool(wait(QUESTION, 100, must=False)), "asks at its end", words())
shot("playlist-still-watching")
tap("No, stop here", exact=True, pause=3)
result(not find(QUESTION) and seen("Quiet evenings") and not playing(), "the player closes", words())

step("the question turned off")
restart(pref_player_still_watching=False)
open_video("day", "Harbour log, day 9")
result(to_end(), "the row")
time.sleep(14)
result(playing(), "goes on by itself", session())
result(bool(wait(MORE, 100, must=False)) and not find(QUESTION), "and at its end there's the row, without the question", words())
shot("question-off")

step("out of sight it goes on at once")
restart(pref_player_still_watching=True, pref_player_background_playback=True)
open_video("day", "Harbour log, day 11")
pause()
seek(.8, controls())
resume()
before = session().get("title")
shell("input keyevent HOME")
time.sleep(25)
result(playing() and session().get("title") != before, "the next one's sound", session())

crashed()
app_log(30)
print("problems:", problems)
sys.exit(1 if problems else 0)
