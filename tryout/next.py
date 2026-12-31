#!/usr/bin/env python3
"""Where to next? at the end of a JRWI episode in the video player: its rows, its seconds, and each pick."""
from kit import *  # noqa: F403

QUESTION = "Where to next?"


def seen(*parts):
    flat = " | ".join(words())
    return all(p in flat for p in parts)


def to_end(waits=True, at=.9):
    """From wherever it is to its last seconds, and on to the question."""
    pause()
    seek(at, controls())
    resume()
    return bool(wait(QUESTION, 25, must=False)) if waits else None


def pick(what, exact=False, pause=6):
    """To the end, and at once the answer: the seconds run."""
    pause_was = pause
    globals()["pause"]()
    seek(.9, controls())
    resume()
    began = time.time()
    while time.time() - began < 25:
        listed = nodes()
        if find(QUESTION, among=listed):
            place = find(what, exact, among=listed)
            if place is None:
                return result(False, f"'{what}' on the card", [n.get("text") for n in listed if n.get("text")])
            tap_at(*place, pause=pause_was)
            return True
        time.sleep(.3)
    return result(False, "the question comes")


def open_episode(word="lighthouse", title="Tide Tables 1: The Lighthouse", play="Play"):
    stop()
    start("Watch Later", 60)
    tap("Switch to JRWI")
    time.sleep(2)
    open_page(word, title)
    listed = nodes()
    place = find(play, True, among=listed) or find("left", among=listed)
    if place is None:
        return result(False, f"a play button for {title}", words())
    tap_at(*place, pause=6)


def title():
    return (session().get("title") or "").split(",")[0]


def until_state(state, seconds):
    end = time.time() + seconds
    while time.time() < end:
        if session().get("state") in (state, {"PLAYING": "3", "PAUSED": "2"}[state]):
            return True
        time.sleep(.3)
    return False


setup(pref_player_autoplay=True, pref_player_autoplay_jrwi=True,
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("stream")

step("the question, with its seconds")
open_episode()
result(to_end(), "asks at the end", title())
shot("question")
now = words()
print("card", now)
flat = " | ".join(now)
result("Just Rolled With It · Audio" in flat, "the Rolled, in the audio player")
result("Rolled 1: Beacons" in flat and "Tide Tables 2: Low Water" in flat, "both titles")
result(bool(re.search(r"Next episode · in \d", flat)), "the next episode has the seconds")
result("As audio instead" in flat, "the other version")
result("Up next in" not in flat, "no Up next")
time.sleep(11)
result("Low Water" in title() and session().get("state") in ("PLAYING", "3"), "the next episode plays on its own", session())
result(not seen(QUESTION), "the card is gone")
result(15 < (session().get("position") or 0) < 45, "from where it was left", session())
shot("next-on-its-own")
print("kept", kept()["archive"].get("101"))
result(kept()["archive"].get("101", {}).get("finished") is True, "the first one is finished in the archive")

step("the Rolled with a video, and what follows it")
pick("Rolled 2: Ebb")
result("Rolled 2" in title(), "the Rolled plays", session())
shot("rolled")
result(to_end(), "asks after the Rolled")
flat = " | ".join(words())
print("card", flat)
result("Tide Tables 3: The Salt Road" in flat, "goes on to the episode after the one it's about")
result("Just Rolled With It" not in flat, "no Rolled after the last one")
time.sleep(12)
result("Salt Road" in title(), "that plays on its own", session())

step("back into it, while the seconds run")
open_episode()
to_end()
shell("input keyevent KEYCODE_MEDIA_REWIND")
time.sleep(1.5)
result(not seen(QUESTION), "the card goes when it's skipped back")
shot("skipped-back")
resume()
time.sleep(1)
result("Lighthouse" in title() and session().get("state") in ("PLAYING", "3"), "it plays on", session())
result(bool(wait(QUESTION, 30, must=False)), "asks again at its end")

step("cancel closes the player")
open_episode()
pick("Cancel", True, pause=3)
result(seen("The Lighthouse") and not seen(QUESTION), "back on the page")
time.sleep(9)
result(session().get("state") not in ("PLAYING", "3"), "nothing plays", session())

step("as audio instead")
open_episode()
pick("As audio instead", pause=7)
shot("as-audio")
result("Low Water" in title(), "the next episode's audio", session())
result(seen("Playback speed") and seen("Sleep timer"), "in the audio player, opened")

step("the Rolled, in the audio player")
open_episode()
pick("Rolled 1: Beacons", pause=7)
shot("rolled-audio")
result("Rolled 1" in title(), "the Rolled plays there", session())

step("with autoplay off")
restart(pref_player_autoplay_jrwi=False)
open_episode()
result(to_end(), "asks with autoplay off too")
time.sleep(9)
shot("question-autoplay-off")
result(seen(QUESTION) and " · in " not in " | ".join(words()), "waits without seconds")
tap("Next episode", pause=6)
result("Low Water" in title(), "plays once it's picked", session())

step("the Rolled first")
restart(pref_player_autoplay_jrwi=True, pref_player_after_rolled="rolled", pref_player_jrwi_next_version="audio")
open_episode()
to_end()
shot("question-rolled-first")
flat = " | ".join(words())
result(bool(re.search(r"Just Rolled With It · Audio · in \d", flat)), "the Rolled has the seconds", flat)
result("Next episode · Audio" in flat and "As video instead" in flat, "the next episode as audio")
time.sleep(11)
result("Rolled 1" in title(), "the Rolled plays on its own", session())

step("the sleep timer stops it at the end")
restart(pref_player_after_rolled="next", pref_player_jrwi_next_version="video")
open_episode()
pause()
press("Player settings")
tap("Sleep timer", exact=True, pause=1.5)
tap("When this ends", exact=True, pause=1.5)
result(session().get("title") is not None, "still in the player", session())
to_end(waits=False)
time.sleep(12)
shot("sleep-at-end")
result(not seen(QUESTION), "no question then")

step("in the small window")
for played in (False, True):
    restart(pref_player_picture_in_picture_gesture=True)
    open_episode()
    pause()
    seek(.8, controls())
    resume()
    shell("input keyevent HOME")
    result(bool(until_state("PAUSED", 40)), "it ends there", session())
    ended = time.time()
    time.sleep(1.5)
    shot("window-play" if played else "window")
    if played:
        shell("input keyevent KEYCODE_MEDIA_PLAY")
    result(bool(until_state("PLAYING", 20)), "goes on", session())
    stood = time.time() - ended
    result(stood < 6 if played else 6 < stood < 13, "at once with play" if played else "after its seconds", stood)
    time.sleep(3)
    result("Low Water" in title(), "to the next episode", session())
    result("mode=pinned" in shell("dumpsys activity activities"), "it stays a small window")

crashed()
app_log(30)
print("problems:", problems)
sys.exit(1 if problems else 0)
