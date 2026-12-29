#!/usr/bin/env python3
"""The comments beside the video and in the audio player, hostile ones among them."""
import sys
import time

from helpers import *  # noqa: F403
import helpers


def open_page(word, title):
    tap("Search", exact=True)
    shell(f"input text '{word}'")
    time.sleep(2)
    shell("input keyevent ENTER")
    time.sleep(2)
    if "mInputShown=true" in shell("dumpsys input_method"):
        shell("input keyevent 111")
        time.sleep(1.5)
    tap_at(*wait(title, last=True), pause=3)


def top():
    return re.findall(r"topResumedActivity=.*? (\S+/\S+)", shell("dumpsys activity activities"))[:1]


PANEL = {"Show the comments": "Hide the comments", "Show the transcript": "Hide the transcript"}


def press(what, once=False, fallback=None):
    """Presses a button of the player's: found first, then pressed with the controls just brought up,
    as they fade while the screen is being read."""
    for _ in range(5):
        if find("Show player controls", True):
            tap_at(300, 330, pause=0.3)
        place = find(what, True) or fallback
        if not place:
            continue
        # Paused, the controls stay up
        if not find("Hide player controls", True):
            tap_at(300, 330, pause=0.6)
        tap_at(*place, pause=2)
        if once or find(PANEL[what]):
            return True
    print("RESULT BAD no button", what, words()[:30])
    problems.append(what)
    shot("no-" + what.split()[-1])
    return False


def result(ok, what, extra=""):
    print("RESULT", "ok " if ok else "BAD", what, extra, flush=True)
    if not ok:
        problems.append(what)


def has(*parts):
    seen = " | ".join(words())
    return {p: p in seen for p in parts}


shell("settings put secure immersive_mode_confirmations confirmed")
shell("settings put global hide_error_dialogs 1")
adb("root")
time.sleep(3)
print(adb("install", "-r", "-g", sys.argv[1]))
start()
time.sleep(5)
stop()
helpers.SETTINGS.update({"pref_player_autoplay": False, "pref_player_picture_in_picture_gesture": False})
seed()
with open(f"{MOCK}/flag-hostile", "w") as file:
    file.write("1")

step("JRWI")
stop()
start("Watch Later", 60)
tap("Switch to JRWI")
time.sleep(2)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
shot("jrwi-page")
crashed()
if not tap("Play", exact=True, seconds=3, must=False, pause=5):
    tap("left", pause=5)
shell("input keyevent KEYCODE_MEDIA_PAUSE")
time.sleep(1)
press("Show the comments")
time.sleep(1)
shot("jrwi-comments")
print("RESULT jrwi comments", has("Can't wait", "Mallory", "Call me", "Spoken line"))
for link in ("Call me", "Run me", "App me"):
    tap(link, exact=True, must=False, seconds=4)
    print(f"RESULT {'ok ' if top() and 'PlayerActivity' in top()[0] else 'BAD'} after {link}: {top()}", flush=True)
# A time in a comment goes there, and the way back shows for ten seconds
tap("99:59", exact=True, must=False, seconds=6, pause=1.5)
result(not find("Go back to"), "a time past the end does nothing")
tap("05:10", exact=True, must=False, seconds=6, pause=1)
offer = find("Go back to")
result(bool(offer), "the way back shows", words()[:20])
shot("way-back")
if offer:
    tap_at(*offer, pause=2)
result(not find("Go back to"), "it went back")
shell("input keyevent KEYCODE_MEDIA_PAUSE")
tap("05:10", exact=True, must=False, seconds=6, pause=1)
tap("Close", exact=True, must=False, seconds=4, pause=1)
result(not find("Go back to"), "its cross closes it")
tap("05:10", exact=True, must=False, seconds=6, pause=5)
result(bool(find("Go back to")), "still there after 5 s")
time.sleep(9)
result(not find("Go back to"), "gone by itself")
shell("input keyevent KEYCODE_MEDIA_PAUSE")
press("Show the transcript")
time.sleep(1)
shot("jrwi-transcript")
print("RESULT transcript took its place", has("Call me", "Spoken line"))
press("Show the comments", fallback=(1060, 912))
time.sleep(1)
print("RESULT comments took its place", has("Call me", "Spoken line"))
print("RESULT the heading counts them", [w for w in words() if w.startswith("Comments")])
shot("jrwi-comments-again")
for _ in range(2):
    tap("Fine link", exact=True, must=False, seconds=6, pause=4)
    if "PlayerActivity" not in str(top()):
        break
print("RESULT after Fine link", top())
shot("fine-link")
for _ in range(3):
    if "PlayerActivity" in str(top()):
        break
    back()
print("back in", top())
press("Switch between portrait and landscape", once=True, fallback=(1204, 912))
time.sleep(3)
shot("jrwi-upright")
print("RESULT upright", has("Call me", "Spoken line"))
tap_at(300, 330, pause=0.4)
shot("jrwi-upright-controls")
press("Show the transcript")
shot("jrwi-upright-transcript")
print("RESULT upright transcript", has("Call me", "Spoken line"))
crashed()

step("the audio player")
stop()
start("Watch Later", 60)
tap("Switch to JRWI")
time.sleep(2)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
tap("Audio", exact=True, last=True)
if not tap("Play", exact=True, seconds=3, must=False, pause=5):
    tap("left", pause=5)
shot("audio")
tap("Show the comments", exact=True, pause=2)
shot("audio-comments")
print("RESULT audio comments", has("Call me", "Spoken line"))
tap("05:10", exact=True, must=False, seconds=6, pause=1)
offer = find("Go back to")
if offer:
    tap_at(*offer, pause=2)
result(bool(offer), "the way back shows in the audio player")
result(not find("Go back to"), "it went back in the audio player")
tap("Show the transcript", exact=True, pause=2)
shot("audio-transcript")
print("RESULT audio transcript", has("Call me", "Spoken line"))
crashed()
with open(f"{MOCK}/requests.log") as file:
    print("RESULT pictures the comments asked for:", [l for l in file if "/pixel" in l])
print("problems:", problems)
