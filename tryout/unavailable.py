#!/usr/bin/env python3
"""Videos that can't be watched on YouTube any more: the button on Home's server side, the page, its filter."""
from kit import *  # noqa: F403

NAME = "Unavailable on YouTube"


def server_side():
    start("Watch Later", 60)
    swipe(left=False)
    time.sleep(3)
    if not find("Your archive"):
        swipe(left=False)
        time.sleep(3)
    shot("top")


def to_the_card():
    """Down to Video types, which has its size and playing time."""
    for _ in range(4):
        if find("Regular videos") and (find(NAME, True) or find("Removed from YouTube", True)):
            break
        scroll(500)
        time.sleep(1)
    # Past the bar at the bottom, with the line under its name
    scroll(300)
    time.sleep(1)


setup(pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")
flag("inactive", "1")
step("the coordinator still asks YouTube about some, and doesn't count them by itself yet")
flag("removed_old")
flag("removed", "63")
server_side()
to_the_card()
listed = words()
shot("card-checking")
result(NAME in listed and "63 more to check" in listed, "the card says how many are left to check", listed)
scroll(-1000); scroll(-1000); scroll(-1000)
tap(NAME + ", 3", exact=True, pause=3)
listed = words()
shot("page-checking")
result("YouTube hasn't been asked about 63 more yet" in listed, "so does the page", listed)
stop()

step("all of them checked, by one that counts them")
flag("removed_old", None)
flag("removed", "0")
server_side()
listed = words()
shot("button")
result(NAME + ", 3" in listed, "the button, with the coordinator's count and not TubeArchivist's", listed)
asked = [l.strip() for l in requests() if "/api/removed" in l]
result(asked and "size=1" in asked[-1] and "size=100" not in asked[-1], "only the counts are asked for", asked[-3:])
result("YOUR ARCHIVE" in listed and any(w.endswith(" left") for w in listed), "the numbers across the top", listed)
shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(3)
shot("top-sideways")
shell("settings put system user_rotation 0; cmd uimode night yes"); time.sleep(3)
shot("top-dark")
shell("cmd uimode night no"); time.sleep(2)
tap("Waiting in the queue", pause=3)
result(bool(find("Rescan subscriptions")), "the queue's button opens it", words())
shot("queue")
tap("Home", exact=True, last=True, pause=2)
swipe(left=False); time.sleep(3)
tap(NAME + ", 3", exact=True, pause=3)
listed = words()
shot("page")
result("3 videos" in listed, "how many, without the one for members only", listed)
result("Private" in listed and not any("been asked" in w for w in listed), "the reason under a video", listed)
tap("Filter by reason", pause=2)
listed = words()
shot("menu")
result(all(w in listed for w in ("All unavailable", "Removed", "Private", "Members only", "Account terminated")), "every reason in the menu", listed)
tap("Members only", exact=True, last=True, pause=2)
listed = words()
shot("members")
result("Members only" in listed and "1 video" in listed and NAME not in listed, "only those", listed)
tap("Filter by reason", pause=2)
tap("All unavailable", exact=True, pause=2)
result("3 videos" in words(), "all the others again", words())
shell("cmd uimode night yes"); time.sleep(3)
shot("page-dark")
shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(3)
shot("page-sideways")
shell("settings put system user_rotation 0; cmd uimode night no"); time.sleep(2)
stop()

step("a coordinator that doesn't ask YouTube")
flag("removed", None)
server_side()
listed = words()
shot("button-older")
result("Removed from YouTube, 46" in listed and NAME + ", 3" not in listed, "TubeArchivist's count, as before", listed)
crashed()
print("problems:", problems)
