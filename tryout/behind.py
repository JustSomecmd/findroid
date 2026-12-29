#!/usr/bin/env python3
"""With the app away: what follows an episode plays on, as video's sound or in the audio player."""
from kit import *  # noqa: F403


def title():
    return (session().get("title") or "").split(",")[0]


def playing():
    return session().get("state") in ("PLAYING", "3")


def service(name):
    text = shell(f"dumpsys activity services {APP}")
    part = text[text.find(name):] if name in text else ""
    m = re.search(r"isForeground=(\w+)", part)
    return m[1] if m else None


def play_out(at=.85):
    stop()
    start("Watch Later", 60)
    tap("Switch to JRWI")
    time.sleep(2)
    open_page("lighthouse", "Tide Tables 1: The Lighthouse")
    listed = nodes()
    tap_at(*(find("Play", True, among=listed) or find("left", among=listed)), pause=7)
    pause()
    seek(at, controls())
    resume()
    time.sleep(2)
    shell("input keyevent HOME")


setup(pref_player_background_playback=True, pref_player_autoplay=True, pref_player_autoplay_jrwi=True,
      pref_player_jrwi_next_version="audio", pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("stream")

step("on in the audio player")
play_out()
time.sleep(40)
print("services", service("PlaybackService"), service("AudioService"))
result("Low Water" in title() and playing(), "the next episode's audio plays", session())
result(service("AudioService") == "true", "its service is in the foreground", str(service("AudioService")))
time.sleep(35)
result("Low Water" in title() and playing(), "and still does after a while", session())
shell(f"am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {APP}/dev.jdtech.jellyfin.MainActivity")
time.sleep(5)
shot("back")
result("Playback speed" in " | ".join(words()) or "Low Water" in " | ".join(words()), "the app shows it")

step("on in the video player")
restart(pref_player_jrwi_next_version="video")
play_out()
time.sleep(40)
print("services", service("PlaybackService"), service("AudioService"))
result("Low Water" in title() and playing(), "the next episode plays", session())
result(service("PlaybackService") == "true", "its service is in the foreground", str(service("PlaybackService")))

step("the picture is dropped while where to next counts down")
restart(pref_player_jrwi_next_version="audio")
play_out(.9)
time.sleep(45)
result("Low Water" in title() and playing(), "what follows still plays", session())

step("finished elsewhere while away")
restart(pref_player_jrwi_next_version="video")
play_out()
pause()
time.sleep(5)
elsewhere(post=101, finished=1)
time.sleep(5)
shell(f"am start -W -n {APP}/dev.jdtech.jellyfin.PlayerActivity")
time.sleep(5)
shot("finished-away")
flat = " | ".join(words())
result("Mark watched" in flat or "Watched" in flat, "the player closes once it's back", flat[:200])
crashed()
app_log(30)
print("problems:", problems)
sys.exit(1 if problems else 0)
