#!/usr/bin/env python3
"""Where to next? in the audio player, and its Up next."""
from kit import *  # noqa: F403

QUESTION = "Where to next?"


def seen(*parts):
    flat = " | ".join(words())
    return all(p in flat for p in parts)


def title():
    return (session().get("title") or "").split(",")[0]


def playing():
    return session().get("state") in ("PLAYING", "3")


def open_player():
    if not seen("Playback speed"):
        tap("Now playing", must=False, seconds=3) or tap(title()[:12], last=True, must=False, seconds=5)
        time.sleep(2)


def to_end(waits=True, at=.9):
    open_player()
    seek(at)
    if not playing():
        resume()
    return bool(wait(QUESTION, 25, must=False)) if waits else None


def pick(what, exact=False, pause=6):
    """To the end, and at once the answer: the seconds run."""
    open_player()
    seek(.9)
    if not playing():
        resume()
    began = time.time()
    while time.time() - began < 25:
        listed = nodes()
        if find(QUESTION, among=listed):
            place = find(what, exact, among=listed)
            if place is None:
                return result(False, f"'{what}' on the card", [n.get("text") for n in listed if n.get("text")])
            tap_at(*place, pause=pause)
            return True
        time.sleep(.3)
    return result(False, "the question comes")


def open_audio(word="lighthouse", name="Tide Tables 1: The Lighthouse"):
    stop()
    start("Watch Later", 60)
    tap("Switch to JRWI")
    time.sleep(2)
    open_page(word, name)
    tap("Audio", exact=True, last=True, must=False, seconds=4)
    listed = nodes()
    place = find("Play", True, among=listed) or find("Listen", True, among=listed) or find("left", among=listed)
    tap_at(*place, pause=6)
    open_player()


setup(pref_player_autoplay=True, pref_player_autoplay_jrwi=True, pref_player_jrwi_next_version="audio",
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("stream")

step("the question, with its seconds")
open_audio()
print("open", words(), session())
result(to_end(), "asks at the end", title())
shot("question")
flat = " | ".join(words())
print("card", flat)
result("Just Rolled With It" in flat and "Rolled 1: Beacons" in flat, "the Rolled")
result(bool(re.search(r"Next episode · in \d", flat)), "the next episode has the seconds")
time.sleep(11)
result("Low Water" in title() and playing(), "the next episode plays on its own", session())
result(not seen(QUESTION), "the card is gone")
result(kept()["archive"].get("101", {}).get("finished") is True, "the first one is finished in the archive", kept()["archive"].get("101"))

step("the Rolled, then the episode after")
open_audio()
pick("Rolled 1: Beacons")
result("Rolled 1" in title() and playing(), "the Rolled plays", session())
result(to_end(), "asks after the Rolled")
flat = " | ".join(words())
result("Next Just Rolled With It" in flat and "Rolled 2: Ebb" in flat and "Tide Tables 2: Low Water" in flat, "the next Rolled, or the episode after the first", flat)
place = find("Next episode")
if place:
    tap_at(*place, pause=4)
time.sleep(8)
result("Low Water" in title(), "that episode plays", session())

step("played again while the seconds run")
open_audio()
to_end()
# The card is over the bar, so from headphones
for _ in range(6):
    shell("input keyevent KEYCODE_MEDIA_REWIND")
time.sleep(1)
shot("again")
result(not seen(QUESTION) and "Lighthouse" in title(), "the card goes", session())
time.sleep(4)
result("Lighthouse" in title() and playing(), "it plays on", session())
result(bool(wait(QUESTION, 25, must=False)), "asks again at its end")

step("cancel stops here")
open_audio()
pick("Cancel", True, pause=2)
result(not seen(QUESTION), "the card is gone")
time.sleep(9)
result("Lighthouse" in title() and not playing(), "nothing goes on", session())

step("with autoplay off")
restart(pref_player_autoplay_jrwi=False)
open_audio()
result(to_end(), "asks with autoplay off too")
time.sleep(9)
result(seen(QUESTION) and " · in " not in " | ".join(words()), "waits without seconds")
shot("question-autoplay-off")


restart(pref_player_autoplay_jrwi=True)
crashed()
app_log(30)
print("problems:", problems)
sys.exit(1 if problems else 0)
