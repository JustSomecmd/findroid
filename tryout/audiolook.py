#!/usr/bin/env python3
"""The audio player's play button and sleep timer, in both looks, with the accent setting on and off, dark and light, upright and sideways."""
from kit import *  # noqa: F403

shell("cmd uimode night yes")
setup(pref_player_autoplay=False, pref_player_autoplay_jrwi=False)


def middle_of(text):
    return find(text, True)


def sleep_for(length):
    tap("Sleep timer", exact=True, pause=1.5)
    tap(length, exact=True, must=False, pause=1.5)
    if find("Turn off", True):
        back()
        time.sleep(1)


def jrwi():
    if not find("Switch to TubeArchivist"):
        tap("Switch to JRWI", seconds=40, pause=2)
    open_page("lighthouse", "Tide Tables 1: The Lighthouse")
    # The page's Video or Audio, and not the thumbnail's badge
    tap("Audio", exact=True, last=True, pause=2)
    print("page", words()[:16])
    shot("page")
    tap("Listen" if find("Listen") else "Resume" if find("Resume") else "Play", pause=5)
    if not find("Playing from"):
        tap("The Lighthouse", last=True, must=False, seconds=4, pause=3)


def tubearchivist():
    if not find("Switch to JRWI"):
        tap("Switch to TubeArchivist", seconds=40, pause=2)
    open_page("signed", "The station that never signed off")
    tap("Play" if find("Play", True) else "left", pause=6)
    pause()
    controls()
    press("Sound only", pause=5)


def look(name):
    shot(name + "-off")
    before = middle_of("Sleep timer")
    sleep_for("15 min")
    shot(name + "-timer")
    result(any(re.fullmatch(r"1[45]:\d\d", w) for w in words()), "the time left shows", words()[-14:])
    print("where", before, middle_of("Sleep timer"))


step("JRWI")
start("Watch Later", 60)
jrwi()
look("jrwi")
tap("Sleep timer", exact=True, pause=1.5)
tap("Turn off", exact=True, pause=1.5)
if not find("When this ends"):
    tap("Sleep timer", exact=True, pause=1.5)
tap("90 min", exact=True, must=False, seconds=3, pause=1.5)
if find("Turn off", True):
    back()
shot("jrwi-hour")
pause()
shot("jrwi-paused")
back()
time.sleep(2)
shot("jrwi-mini")
crashed()

step("TubeArchivist")
restart()
start("Watch Later", 60)
tubearchivist()
look("ta")
shell("cmd uimode night no")
time.sleep(3)
shot("ta-light")
shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
time.sleep(4)
shot("ta-sideways")
shell("settings put system user_rotation 0; cmd uimode night yes")
time.sleep(3)
back()
time.sleep(2)
shot("ta-mini")

step("the accent setting off")
restart(pref_player_accent_controls=False)
start("Watch Later", 60)
jrwi()
sleep_for("15 min")
shot("jrwi-plain")
restart(pref_player_accent_controls=False)
start("Watch Later", 60)
tubearchivist()
sleep_for("15 min")
shot("ta-plain")
shell("cmd uimode night no")
time.sleep(3)
shot("ta-plain-light")
crashed()
print("problems:", problems)
