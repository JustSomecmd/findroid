#!/usr/bin/env python3
"""When an episode's YouTube upload counts as watched, what Jellyfin missed, and a playlist's download with the screen off."""
from kit import *  # noqa: F403

KNOTS = "Five knots worth knowing"


def asked(part, since=0):
    with open(f"{MOCK}/requests.log") as file:
        return [l.strip() for l in file if part in l and float(l.split()[0]) > since]


def home():
    stop()
    start()
    if not find("Switch to JRWI"):
        tap("Switch to TubeArchivist", seconds=40, pause=2)


def play_knots():
    home()
    open_page("knots", KNOTS)
    listed = nodes()
    tap_at(*(find("Play", True, among=listed) or find("left", among=listed)), pause=7)


def leave_at(fraction):
    """Closes the player with the video there."""
    pause()
    seek(fraction, controls())
    time.sleep(2)
    print("left at", session())
    back(2)
    time.sleep(4)


setup(pref_player_autoplay=False, pref_player_picture_in_picture_gesture=False,
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("jf_marks")

step("the YouTube upload of an episode, by the archive's rule")
flag("upload", "hw_knots003")
play_knots()
leave_at(.92)
marks = asked("PUT /api/progress/101") + asked("POST /api/progress/101")
print("the archive's asked", asked("youtube_id=hw_knots003")[-3:], "saves", marks)
result(not marks, "left at 92%, over 4 s before the end: not watched", marks)
play_knots()
leave_at(.985)
marks = asked("PUT /api/progress/101") + asked("POST /api/progress/101")
print("position", session())
result(any('"finished": true' in l for l in marks), "left a second before the end: watched", marks)
flag("upload", None)

step("what Jellyfin missed goes with the next save")
restart(pref_coordinator_url="", pref_coordinator_token="")
home()
open_page("wooden", "Rebuilding a wooden dinghy, part 2")
tap("Download", exact=True)
print("downloaded:", bool(wait("Delete", 60, exact=True, must=False)), flush=True)
listed = nodes()
tap_at(*(find("Play", True, among=listed) or find("left", among=listed)), pause=7)
flag("jf_down")
time.sleep(12)
missed = [l for l in asked("/Sessions/Playing") if "503" in l]
print("missed", missed[-2:])
result(bool(missed), "a save went missing")
flag("jf_down", None)
before = time.time()
time.sleep(12)
sent = asked("/UserData", before)
print("sent", sent)
result(len(sent) == 1 and "200" in sent[0], "all of it was sent with the next one, once", sent)
back(2)
time.sleep(3)
before = time.time()
home()
time.sleep(15)
result(not asked("/UserData", before), "nothing waits for the next start", asked("/UserData", before))

step("a playlist's download with the screen off")
flag("jf_slow", 2)
home()
tap("Playlists", pause=4, must=False)
shot("playlists")
tap("Quiet evenings", pause=5)
shot("playlist")
tap("Download to phone", pause=2)
shot("ask")
place = find("Download to phone", True, last=True)
print("asked", words())
tap_at(*place, pause=1)
shell("input keyevent KEYCODE_SLEEP")
time.sleep(25)
shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
said = ""
for _ in range(8):
    text = shell("dumpsys notification")
    at = text.find("Toast Queue")
    said = text[at:at + 700]
    if "ToastRecord" in said:
        break
    time.sleep(0.3)
shot("awake")
print("said", said)
result("ToastRecord" in said, "it says what came of it once the screen is on")
crashed()
print("problems:", problems)
