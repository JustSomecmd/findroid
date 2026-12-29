#!/usr/bin/env python3
"""Where subscriber counts come from: the coordinator's or TubeArchivist's, as its settings say, on every page."""
from kit import *  # noqa: F403

shell("cmd uimode night yes")
flag("sizes")
setup(pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t", pref_ta_channel_sort="SUBSCRIBERS")
NAMES = ("Harbour Workshop", "Night Radio", "Lantern Films", "Field Notes")


def home(tab=None):
    stop()
    start()
    if not find("Switch to JRWI"):
        tap("Switch to TubeArchivist", seconds=40, pause=2)
    if tab:
        tap(tab, exact=True, last=True, pause=4)


def channels():
    """The channels on screen from the top, and the counts."""
    listed = words()
    return [w for w in listed if w in NAMES], [w for w in listed if "subscribers" in w]


def asked(part):
    with open(f"{MOCK}/requests.log") as file:
        return len([l for l in file if part in l])


step("the coordinator's, as it is at first")
home("Channels")
order, counts = channels()
shot("channels")
print(order, counts)
result("905K subscribers" in counts and "804K subscribers" in counts, "the coordinator's counts", counts)
result("48K subscribers" in counts, "TubeArchivist's for a channel it has none of", counts)
result(order == ["Harbour Workshop", "Night Radio", "Lantern Films"], "most first by them", order)
tap("Harbour Workshop", pause=5)
result("905K subscribers" in words(), "on the channel's page", channels()[1])
home()
open_page("knots", "Five knots worth knowing")
for _ in range(3):
    if "subscribers" in " ".join(words()):
        break
    scroll(400)
result("905K subscribers" in words(), "on a video's page", channels()[1])

step("picking TubeArchivist's")
home()
tap("Settings", exact=True, pause=2)
for _ in range(6):
    if find("Media coordinator", True):
        break
    scroll(600)
tap("Media coordinator", exact=True, pause=4)
for _ in range(6):
    if find("Subscriber counts", True):
        break
    scroll(600)
scroll(300)
shot("setting")
print("setting", words())
result("From YouTube, updated daily" in words(), "says whose they are")
listed = nodes()
picked = [n.get("checked") == "true" or n.get("selected") == "true" for n in listed if n.get("class", "").endswith("RadioButton") or n.get("checkable") == "true"]
print("picked", picked)
tap("As of the channel's last refresh", pause=2)
shot("setting-ta")
back(2)
time.sleep(1)
if not find("Channels", True):
    back()
tap("Channels", exact=True, last=True, pause=4)
order, counts = channels()
shot("channels-ta")
print(order, counts)
result("12K subscribers" in counts and "905K subscribers" not in counts, "TubeArchivist's counts at once", counts)
result(order == ["Lantern Films", "Night Radio", "Harbour Workshop"], "and most first by those", order)
home("Channels")
result("12K subscribers" in channels()[1], "still after a restart", channels())

step("back, and without a connection")
restart(pref_coordinator_subscribers=True)
home("Channels")
result("905K subscribers" in channels()[1], "the coordinator's again", channels())
print("asked", asked("/api/channels/sizes"))
flag("sizes", None)
home("Channels")
result("905K subscribers" in channels()[1], "kept while the coordinator can't say", channels())
restart(pref_coordinator_url="", pref_coordinator_token="")
home("Channels")
result("12K subscribers" in channels()[1], "TubeArchivist's without a coordinator", channels())
crashed()
print("problems:", problems)
