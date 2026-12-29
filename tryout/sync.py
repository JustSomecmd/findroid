#!/usr/bin/env python3
"""Sound and picture: what the player's record says over a playlist, a rebuffer, skips and the background."""
import re
import sys
import time

from helpers import *  # noqa: F403
import helpers


def flag(name, value=None):
    path = f"{MOCK}/flag-{name}"
    if value is None:
        if os.path.exists(path):
            os.remove(path)
    else:
        with open(path, "w") as file:
            file.write(str(value))


def record():
    return re.findall(r"AvSync\s*: (.*)", adb("logcat", "-d", "-s", "AvSync").replace("\r", ""))


def until(words, seconds, count=1):
    end = time.time() + seconds
    while time.time() < end:
        if sum(words in line for line in record()) >= count:
            return True
        time.sleep(0.5)
    return False


def state():
    out = shell("dumpsys media_session")
    return re.findall(r"state=PlaybackState \{state=(\w+)\(?\d*\)?, position=(\d+).*?speed=([\d.]+)", out)


shell("settings put secure immersive_mode_confirmations confirmed")
shell("settings put global hide_error_dialogs 1")
adb("root")
time.sleep(3)
print(adb("install", "-r", "-g", sys.argv[1]))
start()
time.sleep(5)
stop()
seed()
start("Watch Later", 60)
adb("logcat", "-G", "8M")

step("a playlist, with the second video's stream stopping for a while")
flag("stall", "1:0.3")
tap("Watch Later")
time.sleep(1.5)
tap("Play all")
print("RESULT first video playing:", until("Sound takes up at", 30), flush=True)
time.sleep(4)
shell("input keyevent 90")
time.sleep(5)
print("RESULT second video on:", until('Playing "', 80, 2), flush=True)
time.sleep(24)
shot("stalled")
print("states while stopped:", state())
flag("stall")
time.sleep(12)
print("RESULT rebuffer noted:", any("Rebuffered" in line for line in record()), flush=True)
shot("after-stall")

step("skips, a pause and the background")
for key in (89, 89, 90):
    shell(f"input keyevent {key}")
    time.sleep(2.5)
shell("input keyevent 85")
time.sleep(3)
shell("input keyevent 85")
time.sleep(4)
shell("input keyevent HOME")
time.sleep(6)
shell(f"am start -W -n {APP}/dev.jdtech.jellyfin.PlayerActivity")
time.sleep(5)
crashed()
if not find("Player settings"):
    tap_at(1200, 540)
if tap("Player settings", seconds=6, must=False):
    if tap("Playback info", seconds=4, must=False):
        time.sleep(1)
        shot("info")
        print("INFO", " | ".join(words()))
print("\n".join("RECORD " + line for line in record()))
stop()

step("the audio player")
adb("logcat", "-c")
start("Watch Later", 60)
tap("Home", exact=True, last=True)
tap("Switch to JRWI")
time.sleep(3)
tap("Search", exact=True)
shell("input text sparks")
time.sleep(2)
shell("input keyevent ENTER")
time.sleep(1.5)
place = wait("Lantern Company 1: Sparks", last=True)
tap_at(*place, pause=3)
print("words:", words())
if not tap("Listen", exact=True, seconds=4, must=False):
    tap("Play", seconds=4, must=False)
time.sleep(8)
shot("audio")
first = state()
time.sleep(5)
print("RESULT audio:", first, state(), flush=True)
crashed()
print(shell("logcat -d | grep -iE 'ExoPlayerImpl|Playback error|AudioTrack.*(fail|error)' | tail -20"))
print("problems:", problems)
