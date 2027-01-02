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
flag("text")
step("a comment lights up")
jrwi()
type_in("owner")
tap("Comments", exact=True, pause=3)
tap_at(*wait("owner painted it"), pause=.3)
for n in range(14):
    shot(f"lit{n:02}")
result(any("owner painted it" in w for w in words()), "the comment is on the screen", words())
print("problems:", problems)
