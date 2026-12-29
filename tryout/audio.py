#!/usr/bin/env python3
"""The audio player: its look for the archive's and other sound, its buttons and sheets, and what it goes on to."""
from kit import *  # noqa: F403

setup(pref_player_autoplay=True, pref_player_autoplay_jrwi=True,
      pref_player_after_rolled="next", pref_player_jrwi_next_version="audio")
start("Watch Later", 60)


def seen(*parts):
    flat = " | ".join(words())
    return all(p in flat for p in parts)


step("a JRWI episode with only sound")
tap("Switch to JRWI")
time.sleep(3)
open_page("sparks", "Lantern Company 1: Sparks")
print("page", words())
tap("Play", exact=True, pause=4)
time.sleep(3)
print("audio", words(), session())
shot("jrwi-audio")
if not seen("Playback speed"):
    tap("Sparks", last=True, must=False, pause=2)
pause()
shot("jrwi-audio-open")
print("open", words())

step("speed")
tap("Playback speed", pause=1.5)
shot("jrwi-audio-speed")
tap("1.25×", exact=True, must=False)
back()
resume()
result(session().get("speed") == 1.25, "plays at 1.25", session())
tap("Playback speed", pause=1.5)
tap("1×", exact=True, must=False)
back()

step("sleep")
pause()
tap("Sleep timer", exact=True, pause=1.5)
shot("jrwi-audio-sleep")
print("sleep", words())
tap("15 min", exact=True, must=False)
if seen("Turn off"):
    back()
time.sleep(1)
print("with a timer", words())
shot("jrwi-audio-sleep-on")
tap("Sleep timer", pause=1.5)
result(seen("Turn off"), "the sleep timer is running")
tap("Turn off", exact=True, must=False)
if seen("15 min"):
    tap("When this ends", exact=True, must=False)
else:
    tap("Sleep timer", pause=1.5)
    tap("When this ends", exact=True, must=False)
time.sleep(1)
if seen("Turn off"):
    back()
shot("jrwi-audio-sleep-end")
print("at the end", words())
crashed()

step("stopping when it ends")
end = session()
shell("input keyevent KEYCODE_MEDIA_PLAY")
# To just before the end, from the bar
listed = nodes()
bar = next((n for n in listed if n.get("class", "").endswith("SeekBar")), None)
print("bar", bar.get("bounds") if bar is not None else None, session())
if bar is not None:
    l, t, r, b = map(int, re.findall(r"-?\d+", bar.get("bounds")))
    tap_at(int(l + (r - l) * .9), (t + b) // 2, pause=2)
    print("after a tap near the end", session())
time.sleep(14)
print("after the end", session(), words()[:30])
shot("after-the-end")
crashed()

step("a TubeArchivist video's sound")
stop()
start("Watch Later", 60)
open_page("signed", "The station that never signed off")
open(f"{MOCK}/flag-sponsor", "w").write("nr_static05")
tap("Play", exact=True, seconds=5, must=False, pause=6)
pause()
controls()
press("Sound only", pause=5)
print("audio", words(), session())
result(seen("Playing from"), "the audio player opens from the video player")
shot("ta-audio")
if not seen("Playing from"):
    tap("The station that never signed off", last=True, pause=2)
pause()
tap("Sleep timer", exact=True, pause=1.5)
shot("ta-audio-sleep")
back()
tap("Playback speed", pause=1.5)
shot("ta-audio-speed")
back()
resume()
print("before the sponsor", session())
time.sleep(25)
print("around the sponsor", session(), words())
shot("ta-audio-sponsor")
crashed()
app_log()
print("problems:", problems)
