#!/usr/bin/env python3
"""The file viewer: what's looked at comes in however slowly the archiver draws it, and what's flicked past isn't asked for."""
from kit import *  # noqa: F403


def drawn():
    try:
        with open(f"{MOCK}/drawn.log") as file:
            return [int(line) for line in file.read().split()]
    except FileNotFoundError:
        return []


def next_page(pause):
    tap("Next", exact=True, must=False, seconds=2, pause=pause)


def busy():
    """Whether the ring is over the page."""
    return any((n.get("class") or "").endswith("ProgressBar") for n in nodes())


setup()
flag("drawing", 3)
start("Watch Later", 60)
tap("Switch to JRWI")
time.sleep(2)
open_page("finale", "Notes before the finale")
print("page", words()[:40])
step("a PDF of six pages, each drawn in 3 seconds")
tap("Finale notes.pdf", pause=1)
shot("page-1")
result(wait("page 1 of 6", 10, must=False), "the PDF's first page", words()[:20])
# On to the second while the first is still being drawn: it used to wait for good
next_page(1)
time.sleep(12)
shot("page-2")
result(not busy(), "the second page is in", drawn())
result(1 in drawn() or 2 in drawn(), "drawn", drawn())

step("flicked past")
before = drawn()
next_page(0)
next_page(0)
next_page(0)
time.sleep(12)
shot("page-5")
print("words", words()[:20])
result(not busy(), "the page it stopped on is in", drawn())
print("drawn since", drawn()[len(before):])

step("an archiver that doesn't get to it")
stop()
shell(f"rm -rf /data/data/{APP}/cache/*")
flag("drawing", 100)
start()
if not find("Switch to TubeArchivist"):
    tap("Switch to JRWI", seconds=40, pause=2)
open_page("finale", "Notes before the finale")
tap("Finale notes.pdf", pause=1)
time.sleep(6)
result(busy(), "a ring while it waits")
time.sleep(62)
shot("failed")
result(find("Retry", True), "says so after a minute, with Retry", words())

crashed()
print("problems:", problems)
