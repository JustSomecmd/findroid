#!/usr/bin/env python3
"""The question about a played download over other apps, as a video ends in the small window."""
import re
import sys
import time

from helpers import *  # noqa: F403
import helpers


def files():
    return shell(f"find /sdcard/Android/data/{APP}/files {DATA}/files -name '*.mp4*' -o -name '*-*-*-*-*' -type f 2>/dev/null | sort").split()


def waiting():
    return shell(f"cat {DATA}/shared_prefs/played_downloads.xml")[:900]


def overlay():
    out = shell("dumpsys window windows")
    return [w.split("\n")[0].strip() for w in out.split("Window #")[1:] if "ty=APPLICATION_OVERLAY" in w and APP in w]


def note():
    return [l.strip()[:200] for l in shell("dumpsys notification --noredact").splitlines() if "Delete the download" in l][:3]


def get(word, title):
    tap("Search", exact=True)
    shell(f"input text '{word}'")
    time.sleep(2)
    shell("input keyevent ENTER")
    time.sleep(1.5)
    tap_at(*wait(title, last=True), pause=2.5)
    tap("Download", exact=True)
    print(title, "downloaded:", bool(wait("Delete", 60, exact=True, must=False)), flush=True)


def play_to_the_end_in_the_small_window(name):
    if not tap("Play", exact=True, seconds=3, must=False, pause=5):
        # Played before: the button says how much is left
        problems.pop()
        tap("left", pause=5)
    # Only a video that's playing goes into the small window
    for _ in range(20):
        if re.search(r"state=(PLAYING|PlaybackState \{state=(3|PLAYING))", shell("dumpsys media_session")):
            break
        time.sleep(1)
    print("HOME at", shell("date +%H:%M:%S"))
    shell("input keyevent HOME")
    time.sleep(3)
    shot(f"{name}-small-window")
    print("pinned:", "pinned" in shell("dumpsys activity activities"), flush=True)
    began = time.time()
    while time.time() - began < 90 and not overlay() and not note():
        time.sleep(1)
    print(f"RESULT {name}: after {time.time() - began:.0f}s, overlay {overlay()}, notification {note()}", flush=True)
    time.sleep(1)
    shot(f"{name}-asked")
    print("WAITING", waiting())
    print("GATE", shell("logcat -d -v time | grep -E 'OverApps|ON_USER_LEAVE|PlayerActivity' | tail -40"))


shell("settings put secure immersive_mode_confirmations confirmed")
shell("settings put global hide_error_dialogs 1")
adb("root")
time.sleep(3)
print(adb("install", "-r", "-g", sys.argv[1]))
start()
time.sleep(5)
stop()
helpers.SETTINGS["pref_player_picture_in_picture_gesture"] = True
helpers.SETTINGS["pref_player_autoplay"] = False
seed()

step("allowed over other apps")
shell(f"appops set {APP} SYSTEM_ALERT_WINDOW allow")
start("Watch Later", 60)
get("dinghy", "Rebuilding a wooden dinghy, part 1")
print("files", files())
play_to_the_end_in_the_small_window("popup")
frame = [w for w in shell("dumpsys window windows").split("Window #")[1:] if "ty=APPLICATION_OVERLAY" in w and APP in w][0]
frame = re.search(r"\bframe=\[(\d+),(\d+)\]\[(\d+),(\d+)\]", frame)
print("RESULT popup's window", frame.groups())
left, top, right, bottom = map(int, frame.groups())
tap_at(right - 150, (top + bottom) // 2, pause=0.5)
shot("popup-deleted")
time.sleep(4)
print("RESULT after Delete: overlay", overlay(), "files", files(), flush=True)
crashed()

step("left without an answer")
shell(f"am start -W -n {APP}/dev.jdtech.jellyfin.MainActivity")
time.sleep(2)
for _ in range(4):
    if find("Search", True):
        break
    back()
get("signed", "The station that never signed off")
play_to_the_end_in_the_small_window("unanswered")
time.sleep(32)
print("RESULT half a minute later: overlay", overlay(), flush=True)
shell(f"am start -W -n {APP}/dev.jdtech.jellyfin.MainActivity")
time.sleep(2)
shot("asked-in-the-app")
print("RESULT in the app:", [w for w in words() if "elete" in w or "Keep" in w], "overlay", overlay(), flush=True)
crashed()

step("not allowed: a notification")
shell(f"appops set {APP} SYSTEM_ALERT_WINDOW deny")
if find("Keep", True):
    tap("Keep", exact=True)
for _ in range(4):
    if find("Search", True):
        break
    back()
get("knots", "Five knots worth knowing")
play_to_the_end_in_the_small_window("notification")
shell("cmd statusbar expand-notifications")
time.sleep(2)
shot("shade")
print("shade", words()[:40])
if not tap("Delete", exact=True, seconds=5, must=False):
    tap("Expand", seconds=3, must=False)
    tap("Delete", exact=True, seconds=5, must=False)
time.sleep(3)
print("RESULT after Delete in the notification:", note(), "files", files(), flush=True)
shell("cmd statusbar collapse")

step("the setting")
shell("input keyevent HOME")
start()
time.sleep(2)
shot("app")
crashed()
print("problems:", problems)
