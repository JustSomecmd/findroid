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


def until(what, seconds):
    """What's on the screen once [what] is, in one look, as the row is gone in eight seconds. Empty if it never is."""
    end = time.time() + seconds
    while time.time() < end:
        listed = nodes()
        if find(what, among=listed):
            return listed
    return []


def said(listed):
    return [w for w in (n.get("text") or n.get("content-desc") for n in listed) if w]


def to_end(what=MORE, seconds=30):
    """From wherever it is to its last seconds, and on to [what]. That counts as being there."""
    pause()
    seek(.9, controls())
    resume()
    return until(what, seconds)


def open_video(word, name):
    stop()
    start("Watch Later", 60)
    open_page(word, name)
    listed = nodes()
    place = find("Play", True, among=listed) or find("left", among=listed)
    if place is None:
        return result(False, f"a play button for {name}", words())
    tap_at(*place, pause=6)


def in_row(listed, *names):
    """The videos offered, by where they are: from the left, or from the top."""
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
listed = to_end()
now = said(listed)
shot("row")
result(bool(listed), "more of the channel at the end", now)
result(bool(re.search(r"Plays in \d", " | ".join(now))), "with the seconds", now)
result("Cancel" in now and "Up next in" not in " | ".join(now), "Cancel, and no Up next")
result(find("Player settings", True, among=listed) and not find("Rewind", among=listed), "the top bar alone over it")
result("Sharpening a chisel in a minute" not in now, "no short among them")
result(in_row(listed, "Rebuilding a wooden dinghy, part 2", "Harbour log, day 0", "Harbour log, day 1"), "the unseen one first", now)
result(bool(re.search(r"[A-Z][a-z]{2} \d+, 20\d\d", " | ".join(now))), "with their dates", now)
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
result(not seen("S2026"), "by its own title", words())
result(not find("Player settings", True), "nothing of the player over it")
time.sleep(12)
result(find(QUESTION) and not playing(), "it waits")
tap("Yes, keep watching", exact=True, pause=1)
listed = until(MORE, 8)
result(bool(listed), "then the row")
result(in_row(listed, "Harbour log, day 0", "Harbour log, day 1", "Harbour log, day 2"), "the newest that weren't watched", said(listed))
third = find("Harbour log, day 2", among=listed)
if third:
    tap_at(*third, pause=6)
result("day 2" in (session().get("title") or "") and playing(), "a tap plays that one", session())

step("one that was picked isn't asked about")
listed = to_end()
result(bool(listed), "more of the channel at its end")
result(not find(QUESTION, among=listed), "without the question")
place = find("Cancel", True, among=listed)
result(place, "Cancel", said(listed))
if place:
    tap_at(*place)
time.sleep(10)
shot("cancelled")
flat = " | ".join(words())
result(MORE in flat and "Plays in" not in flat and "Harbour log, day 0" in flat, "Cancel leaves the row up", flat)
result(not playing(), "and nothing plays", session())

step("the row put away")
tap("Close", exact=True, pause=2)
shot("put-away")
result(not seen(MORE) and find("Rewind"), "the row is gone, and the controls are back", words())
result(not playing(), "it stands at its end", session())
resume()
time.sleep(4)
result("day 2" in (session().get("title") or "") and playing() and (session().get("position") or 99) < 20,
       "play starts it over", session())

step("the next button, and back")
# Paused, so the controls are still there by the time a slow emulator taps
pause()
press("Skip forward", pause=4)
result("day 0" in (session().get("title") or ""), "next is the first of the row", session())
# Paused, it's still at its start
press("Skip back", pause=4)
result("day 2" in (session().get("title") or ""), "previous is the one that played before", session())

step("a headset's next and previous")
resume()
time.sleep(4)
shell("input keyevent KEYCODE_MEDIA_NEXT")
time.sleep(6)
# Day 0 was in this player a moment ago
result("day 1" in (session().get("title") or "") and playing(), "next goes on in the video player", session())
shell("input keyevent KEYCODE_MEDIA_PREVIOUS")
time.sleep(1)
result((session().get("position") or 99) < 4, "previous starts it over", session())
shell("input keyevent KEYCODE_MEDIA_PREVIOUS")
time.sleep(4)
result("day 2" in (session().get("title") or ""), "and once more goes back", session())

step("upright")
pause()
press("Switch between portrait and landscape", pause=3)
listed = to_end()
shot("upright")
result(bool(listed), "more of the channel upright")
result(bool(re.search(r"Plays in \d", " | ".join(said(listed)))), "with the seconds", said(listed))

step("with autoplay off")
restart(pref_player_autoplay=False)
open_video("day", "Harbour log, day 1")
result(bool(to_end()), "more of the channel with autoplay off too")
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
result(bool(until(QUESTION, 110)), "asks at its end", words())
shot("playlist-still-watching")
tap("No, stop here", exact=True, pause=3)
result(not find(QUESTION) and seen("Quiet evenings") and not playing(), "the player closes", words())

step("the question turned off")
restart(pref_player_still_watching=False)
open_video("day", "Harbour log, day 1")
result(bool(to_end()), "the row")
time.sleep(14)
result(playing(), "goes on by itself", session())
listed = until(MORE, 110)
result(bool(listed) and not find(QUESTION, among=listed), "and at its end there's the row, without the question", said(listed))
shot("question-off")

step("out of sight it goes on at once")
restart(pref_player_still_watching=True, pref_player_background_playback=True)
open_video("day", "Harbour log, day 1")
pause()
seek(.8, controls())
resume()
before = session().get("title")
shell("input keyevent HOME")
time.sleep(25)
result(playing() and session().get("title") != before, "the next one's sound", session())

step("the small window counts down")
restart(pref_player_picture_in_picture_gesture=True, pref_player_background_playback=False)


def in_window(name):
    """Plays into the small window from near the end. How long it stands still there, and what plays after."""
    open_video("day", "Harbour log, day 1")
    pause()
    seek(.8, controls())
    resume()
    shell("input keyevent HOME")
    before, ended = session().get("title"), None
    until_ = time.time() + 40
    while time.time() < until_:
        now = session()
        if ended is None and now.get("title") == before and now.get("state") not in ("PLAYING", "3"):
            ended = time.time()
            time.sleep(1.5)
            shot(name)
            if name == "window-play":
                shell("input keyevent KEYCODE_MEDIA_PLAY")
        elif now.get("title") != before and playing():
            return before, ended and time.time() - ended, now
        time.sleep(.3)
    return before, None, session()


before, stood, now = in_window("window")
print("stood still for", stood)
result(stood is not None and 6 < stood < 13, "the seconds run before the next one starts", (stood, now))
result("mode=pinned" in shell("dumpsys activity activities"), "it stays a small window")
shot("window-next")
before, stood, now = in_window("window-play")
result(stood is not None and stood < 6, "play starts it at once", (stood, now))

step("a headset's next while only the sound plays")
restart(pref_player_picture_in_picture_gesture=False)
open_video("day", "Harbour log, day 1")
press("Sound only", pause=6)
before = session().get("title")
shell("input keyevent KEYCODE_MEDIA_NEXT")
time.sleep(8)
print("from", before)
result(playing() and before and session().get("title") != before, "next goes on in the audio player", session())
shot("sound-next")

step("more from the channel turned off")
restart(pref_player_more_of_channel=False)
open_video("day", "Harbour log, day 1")
# The card is there for eight seconds, and reading the screen takes a slow machine some of them
pause()
seek(.75, controls())
resume()
listed = until("Up next in", 40)
result(bool(listed) and "Harbour log, day 2" in " | ".join(said(listed)), "Jellyfin's next is up next", said(listed))
shot("turned-off")
time.sleep(14)
result("day 2" in (session().get("title") or "") and playing() and not seen(MORE), "and plays, without the row", session())

crashed()
app_log(30)
print("problems:", problems)
sys.exit(1 if problems else 0)
