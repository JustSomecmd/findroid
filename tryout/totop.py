#!/usr/bin/env python3
"""The arrow back to the top of both Homes: there after scrolling down a while, gone at the top."""
from kit import *  # noqa: F403

shell("cmd uimode night yes")
setup()
start("Watch Later", 60)
if not find("Switch to JRWI"):
    tap("Switch to TubeArchivist", seconds=40, pause=2)
for mode, top in (("TubeArchivist", "Watch Later"), ("JRWI", "Continue watching")):
    step(mode)
    if mode == "JRWI":
        tap("Switch to JRWI", pause=4)
    first = words()[:12]
    result(not find("Back to the top"), "not there at the top")
    scroll(1200)
    time.sleep(1)
    print("one screen down", bool(find("Back to the top")))
    for _ in range(7):
        scroll(1400)
    time.sleep(1.5)
    shot(f"down-{mode}")
    if not result(find("Back to the top"), "there after a while", words()[:30]):
        continue
    tap("Back to the top", pause=2.5)
    shot(f"top-{mode}")
    result(words()[:12] == first, "back at the top", words()[:12])
    result(not find("Back to the top"), "and gone")
crashed()
print("problems:", problems)
