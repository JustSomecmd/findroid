#!/usr/bin/env python3
"""No connection on both Homes: the page in their place, the line under the bar, and what comes back by itself."""
from kit import *  # noqa: F403

TURN_ON, ONE = "Turn on Offline mode", "1 video is on this phone. Offline mode shows and plays it."
BOAT = "Rebuilding a wooden dinghy, part 1"


def network(on):
    word = "enable" if on else "disable"
    shell(f"svc wifi {word}; svc data {word}")
    end = time.time() + 40
    while time.time() < end:
        now = "Active default network: none" not in shell("dumpsys connectivity | grep 'Active default network'")
        if now == on:
            break
        time.sleep(1)
    print("network", shell("dumpsys connectivity | grep 'Active default network'").strip(), flush=True)


def flat():
    return " | ".join(words())


def to_jrwi():
    tap("Switch to JRWI", pause=3)


setup(pref_player_autoplay=False)
step("a video on the phone")
start("Watch Later", 60)
open_page("dinghy", BOAT)
tap("Download", exact=True)
result(bool(wait("Delete", 90, exact=True, must=False)), "downloaded")
back(3)

step("no network when the app opens")
stop()
network(False)
began = time.time()
start()
result(bool(wait("No connection", 12, exact=True, must=False)), f"says so, {time.time() - began:.0f}s after opening")
shot("no-connection")
listed = words()
print("page", listed)
result(ONE in listed and TURN_ON in listed and "Retry" in listed, "how much is on the phone, and both buttons", listed)
result("Latest videos" not in listed and "Watch Later" not in listed, "in the page's place", listed)
result(bool(find("Downloads", True)), "with the tabs still there")
tap("Retry", exact=True, pause=3)
result("No connection" in words(), "Retry leaves it there", words())
shell("cmd uimode night yes"); time.sleep(3)
shot("no-connection-dark")
shell("cmd uimode night no"); time.sleep(2)
shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(3)
shot("no-connection-sideways")
listed = words()
result(TURN_ON in listed and "Retry" in listed, "both buttons sideways too", listed)
shell("settings put system user_rotation 0"); time.sleep(3)


def greyed(tab):
    """Whether the bar's tab can't be tapped: the item around its word is off."""
    return any(n.get("enabled") == "false" and tab in [n.get("content-desc")] + [c.get("content-desc") or c.get("text") for c in n.iter()]
               for n in nodes() if n.get("clickable") == "true" or n.get("enabled") == "false")


def middle_tab(tab):
    result(greyed(tab), f"{tab} is greyed out")
    place = find(tab, True, last=True)
    tap_at(*place, pause=2)
    result("No connection" in words(), "a tap on it does nothing", words())
    swipe(left=True); time.sleep(2)
    result(bool(find("On this phone")) or bool(find("downloads")) or "No connection" not in words(), "a swipe goes on to Downloads", words())
    shot(f"downloads-past-{tab}")
    swipe(left=False); time.sleep(2)
    result("No connection" in words(), "and back to Home", words())


middle_tab("Channels")
to_jrwi()
shot("jrwi-no-connection")
middle_tab("Shows")
listed = words()
print("jrwi", listed)
result("No connection" in listed and any(w.startswith("Nothing from the JRWI archive") for w in listed), "JRWI says so too, with nothing on the phone", listed)
result(TURN_ON not in listed and "Retry" in listed, "and only Retry", listed)

step("the network comes back")
network(True)
result(bool(wait("Tide Tables", 30, must=False)), "JRWI Home loads by itself")
result("No connection" not in words(), "and the page goes", words()[:20])
tap("Switch to TubeArchivist", pause=3)
result(bool(wait("Watch Later", 20, must=False)), "TubeArchivist's too")
shot("back")

step("the connection goes later")
network(False)
result(bool(wait("No connection", 15, exact=True, must=False)), "a line says so")
shot("the-line")
listed = words()
result("Watch Later" in flat() and "Offline mode" in listed and "Retry" not in listed, "over the page as it was", listed[:24])
shell("input swipe 540 900 540 1700 300"); time.sleep(3)
result("Watch Later" in flat(), "pulling to refresh leaves it", words()[:20])
to_jrwi()
time.sleep(1)
shot("the-line-jrwi")
listed = words()
result("No connection" in listed and "Tide Tables" in flat(), "on JRWI Home too", listed[:24])
result("Offline mode" not in listed, "without the button, as nothing of it is on the phone", listed[:24])
tap("Switch to TubeArchivist", pause=3)
network(True)
end = time.time() + 20
while time.time() < end and "No connection" in words():
    time.sleep(1)
result("No connection" not in words(), "the line goes by itself", words()[:20])
crashed()

step("a server that doesn't answer")
restart(pref_ta_url="http://10.0.2.2:8001", pref_jrwi_url="http://10.0.2.2:8001")
start()
result(bool(wait("Can't reach TubeArchivist", 30, must=False)), "says which one")
shot("no-answer")
listed = words()
result(any(w.startswith("It may be off, or only reachable from your home network. 1 video") for w in listed) and TURN_ON in listed, "why, and what's on the phone", listed)
to_jrwi()
result(bool(wait("Can't reach the JRWI archive", 30, must=False)), "JRWI's too")
shot("no-answer-jrwi")

step("offline mode from the page")
restart(pref_ta_url="http://10.0.2.2:8000", pref_jrwi_url="http://10.0.2.2:8090")
network(False)
start()
wait(TURN_ON, 15, exact=True)
tap(TURN_ON, exact=True, pause=5)
shot("offline")
text = shell(f"cat {DATA}/shared_prefs/{APP}_preferences.xml")
result('name="pref_offline_mode" value="true"' in text, "offline mode is on")
result(BOAT in flat() and "No connection" not in words(), "and shows what's on the phone", words()[:20])
network(True)
time.sleep(3)
tap("Offline mode", exact=True, pause=1.5)
tap("Go online", exact=True, pause=6)
result(bool(wait("Shortwave for beginners", 30, must=False)), "back online from its button", words()[:20])
crashed()
app_log()
print("problems:", problems)
