#!/usr/bin/env python3
"""The JRWI search in transcripts and comments (archiver contract v0.44): what's found, playing from a line and back, a comment on its post's page, offline."""
from kit import *  # noqa: F403

AT, LEFT = 57, 20  # three seconds before the line, and where the second episode was left


def type_in(text):
    field = next((middle(n) for n in nodes() if (n.get("class") or "").endswith("EditText")), None)
    if field is None:
        tap("Search", exact=True)
    else:
        tap_at(*field)
        shell("input keyevent KEYCODE_MOVE_END " + "KEYCODE_DEL " * 24)
    shell("input text '%s'" % text.replace(" ", "%s"))
    time.sleep(4)
    if "mInputShown=true" in shell("dumpsys input_method"):
        shell("input keyevent 111")
        time.sleep(1.5)
    return words()


def jrwi():
    start("Watch Later", 60)
    tap("Switch to JRWI")
    time.sleep(3)


def near(seconds, want):
    return seconds is not None and want - 2 <= seconds <= want + 9


setup(pref_player_autoplay_jrwi=False, pref_player_picture_in_picture_gesture=False)
step("an archiver that can't search them")
jrwi()
listed = type_in("tide")
result("Transcripts" not in listed and any(w.endswith(" posts") for w in listed), "only the posts, as before", listed)
stop()

flag("text")
step("what was said")
jrwi()
listed = type_in("long turn")
shot("posts")
result(all(w in listed for w in ("Posts", "Transcripts", "Comments")), "three places to look", listed)
result("4" in listed and listed.count("0") == 2, "each with its count", listed)
tap("Transcripts", exact=True, pause=3)
listed = words()
shot("transcripts")
result("Tide Tables 2: Low Water" in listed and "Marlow" in listed and "01:00" in listed, "the episodes, who says it and when", listed)
result("Every tab" not in listed and "Best match first" in listed, "only the filters that go with it", listed)
tap("Best match first", exact=True, pause=1)
shot("order")
tap("Oldest first", exact=True, last=True, pause=3)
listed = words()
result([w for w in listed if w.startswith("Tide Tables") or w.startswith("Lantern Company")][0].startswith("Tide Tables"), "oldest first", listed)

step("more than three lines")
listed = type_in("spoken line")
tap("12 more lines", exact=True, pause=3)
listed = words()
result("Spoken line 5." in listed, "all of them with a tap", listed)
shot("opened")
for _ in range(6):
    if find("Show fewer lines", True):
        break
    scroll(900)
result(find("Show fewer lines", True), "and fewer again")
tap("Show fewer lines", exact=True, pause=2, must=False)

step("playing from a line")
type_in("long turn")
tap_at(*wait("Tide Tables 2: Low Water"), pause=2)
back(); time.sleep(2)
listed = nodes()
title = next(middle(n) for n in listed if n.get("text") == "Tide Tables 2: Low Water")
line = min((middle(n) for n in listed if (n.get("text") or "").startswith("Sentence 0") and middle(n)[1] > title[1]), key=lambda p: p[1])
tap_at(*line, pause=9)
at = session().get("position")
listed = words()
shot("playing")
result(near(at, AT), "the player opens three seconds before it", f"at {at}")
result(any(w.startswith("Go back to 00:2") for w in listed), "and offers the place it was left", listed)
pause()
for _ in range(3):
    place = find("Go back to")
    if place:
        tap_at(*place, pause=3)
        break
    controls()
at = session().get("position")
result(near(at, LEFT), "which it goes back to", f"at {at}")
pause()
back(); time.sleep(3)
listed = words()
result("Mark watched" in listed and "Transcripts" not in listed, "the episode's page under it", listed[:14])
back(); time.sleep(2)
result(find("Transcripts", True), "and the search under that", words()[:12])

step("a comment")
listed = type_in("lantern painted")
tap("Comments", exact=True, pause=3)
listed = words()
shot("comments")
result(any(w.startswith("Who painted the lantern in") for w in listed), "the comments that have it", listed)
listed = type_in("owner")
result(any(w.startswith("Reply to Ines: Who painted") for w in listed), "a reply says what it answers", listed)
shot("reply")
tap_at(*wait("owner painted it"), pause=1.2)
shot("comment-lit")
time.sleep(4)
shot("comment-on-page")
listed = words()
result(any("owner painted it" in w for w in listed), "its post's page opens at it, past forty others", listed)
back(); time.sleep(2)
listed = type_in("qqqq")
result(find("Nothing found"), "nothing found", listed)

step("what's on the phone")
stop()
jrwi()
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
tap("Audio", exact=True, last=True, must=False, seconds=4)
tap("Download", exact=True, pause=1)
wait("Downloaded", 60, exact=True, must=False)
time.sleep(6)  # the comments and lines come after the sound
stop()
offline(True)
jrwi()
listed = type_in("LONG turn")
tap("Transcripts", exact=True, pause=4)
listed = words()
shot("offline")
result("Tide Tables 1: The Lighthouse" in listed and "Tide Tables 2: Low Water" not in listed, "only the downloaded episode", listed)
listed = type_in("cafe owner")
tap("Comments", exact=True, pause=3)
result(any("owner painted it" in w for w in words()), "its comments, whatever the accents", words())
tap("Transcripts", exact=True, pause=2)
type_in('sentence')
line = next((middle(n) for n in nodes() if (n.get("text") or "").startswith("Sentence 0")), None)
if result(line is not None, "a line of it", words()):
    tap_at(*line, pause=7)
    at = session().get("position")
    shot("offline-playing")
    result(near(at, AT), "plays from there", f"at {at}")
crashed()
print("problems:", problems)
