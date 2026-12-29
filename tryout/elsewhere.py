#!/usr/bin/env python3
"""Another device plays on what waits here: both players catch up, close when it's finished, and never put the older place back."""
from kit import *  # noqa: F403


def seen(*parts):
    flat = " | ".join(words())
    return all(p in flat for p in parts)


def playing():
    return session().get("state") in ("PLAYING", "3")


def at():
    return session().get("position") or 0


def near(value, wanted, by=6):
    return value is not None and abs(value - wanted) <= by


def away(seconds=4):
    """Leaves the app for a moment and comes back to where it was, as from the recent apps."""
    shell("input keyevent HOME")
    time.sleep(seconds)
    if VIDEO:
        shell(f"am start -W -n {APP}/dev.jdtech.jellyfin.PlayerActivity")
    else:
        shell(f"am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {APP}/dev.jdtech.jellyfin.MainActivity")
    time.sleep(6)


def open_video(jrwi):
    stop()
    start("Watch Later", 60)
    if jrwi:
        tap("Switch to JRWI")
        time.sleep(2)
        open_page("lighthouse", "Tide Tables 1: The Lighthouse")
    else:
        open_page("owls", "Listening for owls")
    listed = nodes()
    tap_at(*(find("Play", True, among=listed) or find("left", among=listed)), pause=7)
    pause()
    seek(.2, controls())
    resume()
    time.sleep(4)
    pause()
    time.sleep(4)


def open_audio():
    stop()
    start("Watch Later", 60)
    tap("Switch to JRWI")
    time.sleep(2)
    open_page("sparks", "Lantern Company 1: Sparks")
    listed = nodes()
    tap_at(*(find("Play", True, among=listed) or find("left", among=listed)), pause=6)
    if not seen("Playback speed"):
        tap("Now playing", must=False, seconds=3)
        time.sleep(1)
    seek(.2)
    if not playing():
        resume()
    time.sleep(4)
    pause()
    time.sleep(3)


WHERE = {
    "a TubeArchivist video": (lambda: open_video(False), {"video": "fn_owls0009"}, lambda: kept()["coordinator"].get("fn_owls0009")),
    "a JRWI video": (lambda: open_video(True), {"post": 101}, lambda: kept()["archive"].get("101")),
    "a JRWI audio": (open_audio, {"post": 204}, lambda: kept()["archive"].get("104")),
}

setup(pref_player_autoplay=True, pref_player_autoplay_jrwi=True,
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("stream")

for name, (open_it, where, place) in WHERE.items():
    VIDEO = "video" in name
    step(f"{name}: nothing happened elsewhere")
    open_it()
    here = at()
    mine = place()
    print("here", here, "kept", mine)
    result(mine is not None and near(mine["position"], here, 3), f"{name}: paused, its place is kept", f"{here} {mine}")
    away()
    result(near(at(), here, 2) and not playing(), f"{name}: stays where it was", session())
    shot(f"{name[2:8]}-same")

    step(f"{name}: played on elsewhere while the app was away")
    shell("input keyevent HOME")
    time.sleep(8)
    elsewhere(position=45, **where)
    away(3)
    result(near(at(), 45, 2), f"{name}: goes to the newer place", session())
    shot(f"{name[2:8]}-caught-up")

    step(f"{name}: played on elsewhere while it waits here, then closed")
    time.sleep(3)
    elsewhere(position=33, **where)
    time.sleep(4)
    if "audio" in name:
        back()
        time.sleep(1)
        tap("Close", must=False, seconds=4) or tap("Stop", must=False, seconds=3)
        print("mini player", words()[-20:])
    else:
        for _ in range(3):
            if seen("Exit player") or not seen("Download"):
                back()
                time.sleep(1.5)
    time.sleep(4)
    now = place()
    result(near(now["position"], 33, 1) and now.get("device") == "Living room", f"{name}: closing doesn't put it back", str(now))
    told = kept()["jellyfin"][-3:]
    print("jellyfin", told)
    if "audio" not in name:
        result(told and told[-1]["what"] == "stopped" and near(told[-1]["position"], 33, 1), f"{name}: Jellyfin's session ends there", str(told[-1:]))

    step(f"{name}: finished elsewhere while it waits here")
    open_it()
    elsewhere(finished=1, **where)
    time.sleep(5)
    shot(f"{name[2:8]}-finished")
    result(session().get("state") in (None, "NONE", "0", "STOPPED", "1") or not session().get("title"), f"{name}: it closes", f"{session()} {words()[:20]}")
    time.sleep(2)
    result(place()["finished"] is True, f"{name}: stays finished", str(place()))

    step(f"{name}: finished elsewhere while the app was away")
    open_it()
    shell("input keyevent HOME")
    time.sleep(8)
    elsewhere(finished=1, **where)
    away(3)
    shot(f"{name[2:8]}-finished-away")
    result(place()["finished"] is True, f"{name}: stays finished after coming back", str(place()))
    print("then", session(), words()[:15])

crashed()
app_log(40)
print("problems:", problems)
sys.exit(1 if problems else 0)
