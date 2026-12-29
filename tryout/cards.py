#!/usr/bin/env python3
"""What Android's media controls keep of the app: over an update, an unfinished video, and finished ones."""
import sys
import time

from helpers import *  # noqa: F403
import helpers

apk = sys.argv[1]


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


def kept(when):
    text = shell("dumpsys activity service com.android.systemui/.SystemUIService MediaDataManager")
    found = []
    for data in re.findall(r"MediaData\(.*?(?=MediaData\(|$)", text, re.S):
        if APP not in data:
            continue
        get = lambda name: (re.search(rf"\b{name}=([^,\n]*)", data) or [None, "?"])[1][:60]
        found.append({n: get(n) for n in ("song", "active", "resumeAction", "resumption", "hasCheckedForResume")})
    print("CARDS", when, "|", found or "none", flush=True)
    if not found and "MediaData(" not in text:
        print("   dump:", text[:600].replace("\n", " / "))
    return found


def controls(name):
    shell("cmd statusbar expand-settings")
    time.sleep(2.5)
    shot(name)
    shell("cmd statusbar collapse")
    time.sleep(1.5)


def playing():
    text = shell("dumpsys media_session")
    lines = [l.strip()[:170] for l in text.splitlines()]
    return [l for i, l in enumerate(lines) if APP in l or ("state=PlaybackState" in l and any(APP in m for m in lines[max(0, i - 12):i]))][:12]


def play(word, title):
    start()
    for _ in range(4):
        if find("Watch Later"):
            break
        back()
        if APP not in shell("dumpsys activity activities | grep topResumed"):
            start()
    wait("Watch Later", 40)
    open_page(word, title)
    if not tap("Play", exact=True, seconds=4, must=False, pause=4):
        problems.pop()
        tap("left", pause=4)


def to_the_end(_=0):
    """Until the video has ended and the player's closed by itself."""
    began = time.time()
    while time.time() - began < 160 and "PlayerActivity" in shell("dumpsys activity activities | grep topResumed"):
        time.sleep(2)
    print("  player closed after", int(time.time() - began), "s", flush=True)
    time.sleep(4)


shell("settings put secure immersive_mode_confirmations confirmed")
shell("settings put global hide_error_dialogs 1")
adb("root")
time.sleep(3)
print(adb("install", "-r", "-g", apk))
start()
time.sleep(5)
stop()
helpers.SETTINGS.update({"pref_player_background_playback": True, "pref_player_autoplay": False,
                         "pref_player_picture_in_picture_gesture": False})
seed()
D1, KNOTS, CHISEL = "Rebuilding a wooden dinghy, part 1", "Five knots worth knowing", "Sharpening a chisel in a minute"

step("a first video, nothing left over from before, to its end")
play("chisel", CHISEL)
kept("chisel plays")
time.sleep(3)
shell("input tap 300 330")
time.sleep(0.6)
shot("player-shade")
to_the_end(62)
kept("chisel finished")

step("updated in the middle of a video, carried on, finished")
stop()
play("knots", KNOTS)
time.sleep(18)
kept("knots plays")
print(adb("install", "-r", "-g", apk))
time.sleep(4)
kept("just updated")
play("knots", KNOTS)
time.sleep(3)
kept("knots carried on after the update")
to_the_end(62)
kept("knots finished")
controls("controls-after-update-and-end")

step("the next video, to its end")
play("dinghy", D1)
time.sleep(3)
kept("dinghy plays")
to_the_end(62)
kept("dinghy finished")
controls("controls-after-next")

step("a video closed unfinished, as when going on elsewhere, then another to its end")
stop()
play("knots", KNOTS)
time.sleep(8)
print("  ", playing())
back(1)
time.sleep(4)
kept("knots closed unfinished")
controls("controls-closed-unfinished")
play("chisel", CHISEL)
kept("chisel plays, knots unfinished")
to_the_end(66)
kept("chisel finished after it")

step("play on headphones after closing an unfinished video")
stop()
play("signed", "The station that never signed off")
time.sleep(12)
print("  ", playing())
back(1)
time.sleep(3)
shell("input keyevent HOME")
time.sleep(2)
shell(f"am kill {APP}")
time.sleep(3)
print("  process:", shell(f"pidof {APP}").strip() or "gone", playing())
shell("input keyevent KEYCODE_MEDIA_PLAY")
time.sleep(12)
print("  after play:", shell(f"pidof {APP}").strip() or "gone", playing())
kept("carried on by headphones")
controls("controls-headphones")
print(shell(f"cat {DATA}/shared_prefs/last_played.xml"))
print("  sound:", [l.strip()[:200] for l in shell("dumpsys audio").splitlines() if "state:started" in l][-3:])
crashed()
print("problems:", problems)
