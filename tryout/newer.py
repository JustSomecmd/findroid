#!/usr/bin/env python3
"""Downloads opens a channel's or show's page, a queued video says it isn't downloaded, unwatched dots, marking picked
videos watched, and the time left on its own."""
from kit import *  # noqa: F403

shell("cmd uimode night yes")
setup(pref_player_autoplay=False, pref_player_picture_in_picture_gesture=False)


def toast():
    """What the last small message said."""
    text = shell("dumpsys notification")
    at = text.find("Toast Queue")
    return re.findall(r"text=([^}\n]*)|TextToastRecord\{([^}]*)\}", text[at:at + 900])


def asked(part):
    with open(f"{MOCK}/requests.log") as file:
        return [l.strip() for l in file if part in l]


def pick(title):
    """Picks a video of the server's list, scrolled clear of the bar for the picked ones."""
    for up in (300, 300, 300, 300, -500, -500, -500, 300):
        place = find(title)
        if place and 400 < place[1] < 1700:
            break
        scroll(up)
    tap_at(*(find(title) or wait(title)), pause=1)


def home(jrwi=False):
    stop()
    start()
    if jrwi and not find("Switch to TubeArchivist"):
        tap("Switch to JRWI", seconds=40, pause=2)
    elif not jrwi and not find("Switch to JRWI"):
        tap("Switch to TubeArchivist", seconds=40, pause=2)


step("a channel's and a show's page from Downloads")
home()
for word, title in (("dinghy", "Rebuilding a wooden dinghy, part 1"), ("knots", "Five knots worth knowing"),
                    ("chisel", "Sharpening a chisel in a minute"), ("dinghy", "Rebuilding a wooden dinghy, part 2")):
    home()
    open_page(word, title)
    tap("Download", exact=True)
    print(title, "downloaded:", bool(wait("Delete", 60, exact=True, must=False)), flush=True)
home()
tap("Downloads", exact=True, last=True, pause=4)
shot("downloads")
tap("2 more", must=False, pause=2)
result("Show less" in words(), "N more still opens the rest")
tap("Show less", must=False, pause=2)
tap("Harbour Workshop", exact=True, pause=5)
seen = " | ".join(words())
shot("channel-from-downloads")
result("subscribers" in seen and "Subscribed" in seen, "the name opens the channel", seen[:200])
back()
time.sleep(2)
result("4 downloads" in " | ".join(words()), "back on Downloads")
x, y = find("Harbour Workshop", True)
tap_at(x, y - 130, pause=5)
result("subscribers" in " | ".join(words()), "the banner opens it too")
home(jrwi=True)
open_page("lighthouse", "Tide Tables 1: The Lighthouse")
tap("Audio", exact=True, last=True, must=False, seconds=4)
tap("Download", exact=True)
wait("Downloaded", 60, exact=True, must=False)
home(jrwi=True)
tap("Downloads", exact=True, last=True, pause=4)
tap("Tide Tables", exact=True, pause=5)
seen = " | ".join(words())
shot("show-from-downloads")
result("Episodes" in seen and "downloads" not in seen, "the name opens the show", seen[:200])

step("a video in the queue")
home()
tap("Downloads", exact=True, last=True, pause=3)
tap("Server", exact=True, pause=3)
tap("Waiting to be downloaded", pause=0.8)
shot("not-downloaded")
print("toast", toast())
time.sleep(1.5)
result("Rescan subscriptions" in words(), "stays on the queue")
tap("More options", pause=1.5)
shot("queue-menu")
tap("Go to channel", pause=4)
result("Field Notes" in words() and "subscribers" in " ".join(words()), "its channel from the menu")
back(2)
flag("queue_id", "nr_static05")
flag("queue_title", "Downloaded by now")
home()
tap("Downloads", exact=True, last=True, pause=3)
tap("Server", exact=True, pause=3)
tap("Downloaded by now", pause=5)
seen = " | ".join(words())
result("Mark as watched" in seen or "left" in seen, "one that's on the server opens", seen[:200])

step("no dots: everything there is counts as seen on a fresh phone")
home()
tap("Channels", exact=True, last=True, pause=2)
tap("Harbour Workshop", pause=5)
shot("channel")
scroll(900)
listed = words()
result("Unseen" not in listed and "Watched" in listed, "ticks and no dots", [w for w in listed if "atched" in w or w == "Unseen"])
shot("channel-dots")

step("marking the picked ones")
tap("Server", exact=True, pause=4)
for _ in range(8):
    if find("Select all"):
        break
    scroll(900)
scroll(500)
shot("server-list")
before = len(asked("/api/watched/"))
listed = nodes()
for title in ("Rebuilding a wooden dinghy, part 1", "Rebuilding a wooden dinghy, part 2"):
    pick(title)
shot("picked")
tap("Mark watched", exact=True, pause=0.8)
shot("marked")
print("toast", toast())
time.sleep(3)
print("on screen", words())
result(len(asked("/api/watched/")) == before + 2, "TubeArchivist was told of both", asked("/api/watched/")[before:])
print("jellyfin", asked("PlayedItems")[-4:])
result("Cancel" not in words(), "the bar is gone")
shot("ticks")
for title in ("Rebuilding a wooden dinghy, part 1", "Rebuilding a wooden dinghy, part 2"):
    pick(title)
result("Mark unwatched" in words(), "watched ones offer the way back", words()[-12:])
shot("way-back")
tap("Mark unwatched", exact=True, pause=4)
print("on screen", words())
result(len(asked("/api/watched/")) == before + 4, "and back", asked("/api/watched/")[before + 2:])

step("the time left on its own")
home()
open_page("knots", "Five knots worth knowing")
if find("Play", True):
    tap("Play", exact=True, pause=6)
else:
    tap("mins left", pause=6)
pause()
listed = controls()
times = [w for w in words() if re.search(r"\d:\d\d", w) or w == "/"]
print("times", times)
shot("time")
result(times[-2:] == ["/", "01:00"], "how far it is and its length", times)
place = next((middle(n) for n in nodes() if re.fullmatch(r"\d+:\d\d", n.get("text") or "")), None)
tap_at(*place, pause=1)
controls()
times = [w for w in words() if re.search(r"\d:\d\d", w) or w == "/"]
shot("time-left")
result(times[-1].startswith("−") and "/" not in times and "01:00" not in times, "only what's left", times)
crashed()
print("problems:", problems)
