#!/usr/bin/env python3
"""The search: typos, the downloads of the channels found, more videos as it's scrolled, without the coordinator, and offline."""
from kit import *  # noqa: F403

shell("cmd uimode night yes")
for name in ("seen", "sizes", "search"):
    flag(name)
setup(pref_player_autoplay=False, pref_player_picture_in_picture_gesture=False,
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")


def ta():
    if not find("Switch to JRWI"):
        tap("Switch to TubeArchivist", seconds=40, pause=2)


def search(word):
    if not any((n.get("class") or "").endswith("EditText") for n in nodes()):
        tap("Search", exact=True)
    else:
        tap_at(*next(middle(n) for n in nodes() if (n.get("class") or "").endswith("EditText")))
        shell("input keyevent KEYCODE_MOVE_END " + "KEYCODE_DEL " * 24)
    shell("input text '%s'" % word.replace(" ", "%s"))
    time.sleep(4)
    if "mInputShown=true" in shell("dumpsys input_method"):
        shell("input keyevent 111")
        time.sleep(1.5)
    listed = words()
    print("found", word, listed[:50], flush=True)
    return listed


def asked(part):
    return [l.strip() for l in requests() if part in l]


step("downloads")
start("Watch Later", 60)
for word, title in (("dinghy", "Rebuilding a wooden dinghy, part 1"), ("dinghy", "Rebuilding a wooden dinghy, part 2"),
                    ("knots", "Five knots worth knowing"), ("day", "Harbour log, day 0"), ("day", "Harbour log, day 1"), ("owls", "Listening for owls")):
    stop()
    start()
    ta()
    open_page(word, title)
    tap("Download", exact=True)
    print(title, bool(wait("Delete", 60, exact=True, must=False)), flush=True)
stop()
start()
ta()

step("a typo")
listed = search("harbor")
shot("typo")
result(any("api/search?q=harbor" in l for l in asked("api/search?")) and not asked("/api/search/?query=harbor"), "the coordinator is asked, and not TubeArchivist", asked("search")[-4:])
result("Harbour Workshop" in listed, "the channel is found")
result("On this phone" in listed and "· 5 videos" in listed, "with its downloads", listed)
result("2 more" in listed and not find("Listening for owls"), "three of them at first, and nobody else's")
result(any(w.startswith("Harbour Workshop · ") for w in listed), "each with its channel and size", listed)
tap("2 more", exact=True, pause=2)
shot("opened")
result(find("Show less", True) and "Five knots worth knowing" in words(), "and the rest with a tap", words())
tap("Show less", exact=True, pause=2)
result(find("2 more", True), "folded again")

step("a download's row")
tap("Rebuilding a wooden dinghy, part 2", pause=4)
shot("page")
result(find("Delete", True), "opens the video's page", words()[:20])
back()
time.sleep(2)
result(find("On this phone", True), "and back where it was")
listed = nodes()
at = next(middle(n) for n in listed if n.get("text") == "Rebuilding a wooden dinghy, part 2")
dots = min((middle(n) for n in listed if n.get("content-desc") == "More about this video"), key=lambda p: abs(p[1] - at[1]), default=None)
result(dots is not None, "three dots on it")
if dots:
    tap_at(*dots, pause=2)
    shot("menu")
    result(find("Delete download"), "its menu deletes it", words()[-14:])
    tap("Delete download", pause=2)
    shot("delete")
    tap("Delete download", exact=True, last=True, pause=4)
    shot("deleted")
    result(find("· 4 videos", True), "and it's gone from here", words()[:20])

step("more videos")
for _ in range(40):
    shell("input swipe 540 1900 540 400 120")
    time.sleep(.4)
    if _ % 5 == 4 and asked("videos_page=2"):
        break
for _ in range(14):
    shell("input swipe 540 1900 540 400 120")
    time.sleep(.4)
time.sleep(3)
shot("scrolled")
result(asked("videos_page=2"), "the next page is asked for", asked("api/search?")[-3:])
result(any(re.fullmatch(r"Harbour log, day 3\d", w) for w in words()), "and shown", words()[-8:])
listed = search("harbour")
shot("top")
result("On this phone" in listed, "another search starts at its top", listed[:20])

step("two words, and none")
listed = search("feild notes")
shot("notes")
result("Field Notes" in listed and "· 1 video" in listed, "a channel of two words, with its one download", listed)
listed = search("night radio")
result("Night Radio" in listed and "On this phone" not in listed, "a channel with nothing on the phone", listed)
listed = search("qqqqqq")
result(find("Nothing found"), "nothing found", listed)

step("on its side")
search("harbor")
shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
time.sleep(4)
shot("wide")
result(find("On this phone", True), "the same", words()[:20])
shell("settings put system user_rotation 0")
time.sleep(3)

step("a coordinator that hasn't read the titles")
flag("unread")
n = len(asked("/api/search/?query="))
stop()
start()
ta()
listed = search("harbour")
result(len(asked("/api/search/?query=")) > n and "Harbour Workshop" in listed, "TubeArchivist is asked", asked("/api/search/")[-2:])
flag("unread", None)

step("without a coordinator")
restart(pref_coordinator_url="", pref_coordinator_token="")
start()
ta()
listed = search("harbor")
shot("without")
result("Harbour Workshop" in listed and "· 4 videos" in listed, "the app forgives the typo itself", listed)
listed = search("quiet evnings")
result("Quiet evenings" in listed, "in a playlist's name too", listed)

step("offline")
offline(True)
start()
time.sleep(3)
ta()
listed = search("harbor")
shot("offline")
for _ in range(3):
    scroll(1000)
result("Harbour Workshop" in listed and find("Rebuilding a wooden dinghy, part 1"), "the channel, and all of its videos", words())
result("On this phone" not in listed, "without saying they're on the phone, as all is", listed)
listed = search("dingy")
result("Rebuilding a wooden dinghy, part 1" in listed and "Five knots worth knowing" not in listed, "a title with a typo", listed)
crashed()
print("problems:", problems)
