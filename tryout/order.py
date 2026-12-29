#!/usr/bin/env python3
"""JRWI's Downloads in the order Shows and each show's page have, also after the archiver's order changed and offline."""
from kit import *  # noqa: F403

NAMES = ("Tide Tables", "Lantern Company", "Bright Lanterns!")


def names():
    """The shows on screen from the top down, each once."""
    places = {}
    for n in nodes():
        text = n.get("text") or ""
        if text in NAMES:
            places.setdefault(text, middle(n)[1])
    return sorted(places, key=places.get)


def order():
    """The shows on Downloads, read while scrolling down."""
    found = []
    for _ in range(4):
        found += [n for n in names() if n not in found]
        scroll(700)
    for _ in range(4):
        scroll(-900)
    return found


def jrwi(tab):
    stop()
    start()
    if not find("Switch to TubeArchivist"):
        tap("Switch to JRWI", seconds=40, pause=2)
    if tab:
        tap(tab, exact=True, last=True, pause=4)


def get(word, title, audio=False):
    jrwi(None)
    open_page(word, title)
    if audio:
        tap("Audio", exact=True, last=True, must=False, seconds=4)
    if not tap("Download", exact=True, must=False, seconds=5):
        problems.pop()
        tap("Download, to read")
    done = any(wait(w, 25, exact=True, must=False) for w in ("Downloaded",) ) or bool(find("Delete", True))
    print(title, "downloaded:", done, flush=True)


setup()
step("downloads")
get("pitch", "Bright Lanterns, the pitch")
get("sparks", "Lantern Company 1: Sparks", audio=True)
get("finale", "Notes before the finale")
get("harbour", "Harbour at night, three paintings")
get("lighthouse", "Tide Tables 1: The Lighthouse")
get("lighthouse", "Tide Tables 1: The Lighthouse", audio=True)
get("water", "Tide Tables 2: Low Water", audio=True)
get("salt", "Tide Tables 3: The Salt Road", audio=True)
problems.clear()

step("the shows")
jrwi("Shows")
shown = names()
shot("shows")
tap("Downloads", exact=True, last=True, pause=4)
shot("downloads")
listed = order()
result(listed == shown == list(NAMES), "Downloads as Shows", f"{shown} | {listed}")

step("a show's downloads, opened")
more = next((w for w in words() if re.fullmatch(r"\d+ more", w)), None)
if more:
    tap(more, exact=True, pause=3)
shot("opened")
seen = []
for _ in range(4):
    for n in sorted(nodes(), key=lambda n: middle(n)[1]):
        text = n.get("text") or ""
        if re.match(r"Tide Tables \d|Notes before|Harbour at night", text) and text not in seen:
            seen.append(text)
    scroll(500)
print("rows", seen)
result([s[:13] for s in seen] == ["Tide Tables 1", "Tide Tables 2", "Tide Tables 3", "Harbour at ni", "Notes before "], "in episode order, then by title", seen)

step("the archiver's order changed, seen by Shows")
flag("shows", "company,bright-lanterns,tide")
jrwi("Shows")
shown = names()
tap("Downloads", exact=True, last=True, pause=4)
listed = order()
shot("changed")
result(shown == listed == ["Lantern Company", "Bright Lanterns!", "Tide Tables"], "the new order in both", f"{shown} | {listed}")

step("changed again, and only Downloads opened")
flag("shows", "bright-lanterns,tide,company")
jrwi("Downloads")
time.sleep(6)
listed = order()
result(listed == ["Bright Lanterns!", "Tide Tables", "Lantern Company"], "the new order in Downloads", listed)

step("offline")
stop()
restart(pref_offline_mode=True)
jrwi("Shows")
shown = names()
shot("offline-shows")
tap("Downloads", exact=True, last=True, pause=4)
listed = order()
shot("offline-downloads")
result(shown == listed == ["Bright Lanterns!", "Tide Tables", "Lantern Company"], "the same offline", f"{shown} | {listed}")
crashed()
print("problems:", problems)
