#!/usr/bin/env python3
"""The player's buttons in Settings, and settings that pages follow: orders, Unwatched, SponsorBlock."""
from kit import *  # noqa: F403

setup()


def saved(name):
    line = shell(f"grep '\"{name}\"' {DATA}/shared_prefs/{APP}_preferences.xml").strip()
    m = re.search(r'value="([^"]*)"|>([^<]*)<', line)
    return (m[1] or m[2]) if m else None


start("Watch Later", 60)
step("Home's Unwatched")
for _ in range(3):
    if find("Unwatched", True):
        break
    scroll(700)
tap("Unwatched", exact=True, pause=3)
print("unwatched", saved("pref_ta_home_unwatched_only"), words())
shot("unwatched")
result("Five knots worth knowing" not in " ".join(words()), "watched videos left out")
stop(); start("Watch Later", 60)
for _ in range(3):
    if find("Unwatched", True):
        break
    scroll(700)
result("A year in the salt marsh" not in " ".join(words()), "still left out after a restart")
tap("Unwatched", exact=True, pause=3)
back_in = False
for _ in range(4):
    back_in = back_in or "A year in the salt marsh" in " ".join(words())
    scroll(700)
result(back_in, "and back in")
step("the channels' order")
tap("Channels", exact=True, last=True)
tap("Newest video first", pause=2)
print("orders", words())
shot("orders")
tap("Name", must=False, seconds=4, pause=2)
seen = [w for w in words() if w in ("Harbour Workshop", "Night Radio", "Lantern Films")]
result(seen == sorted(seen), "ordered by name", seen)
print("saved", saved("pref_ta_channel_sort"))
stop(); start("Watch Later", 60)
tap("Channels", exact=True, last=True)
seen = [w for w in words() if w in ("Harbour Workshop", "Night Radio", "Lantern Films")]
result(seen == sorted(seen), "still by name after a restart", seen)

step("every page of Settings")
tap("Settings", exact=True, pause=2)


def whole_page():
    """All that's on the page, from its top."""
    seen = []
    for _ in range(9):
        new = [w for w in words() if w not in seen]
        if not new:
            break
        seen += new
        scroll(900)
    for _ in range(9):
        before = words()
        scroll(-900)
        if words() == before:
            break
    return seen


def page(name, *within, then=()):
    for _ in range(9):
        if find(name, True):
            break
        scroll(600)
    tap(name, exact=True, pause=2)
    shot(f"page-{name.replace(' ', '-').lower()}")
    seen = whole_page()
    print(name, seen, flush=True)
    result(all(w in seen for w in within), name, [w for w in within if w not in seen])
    for further in then:
        page(*further)
    back()
    time.sleep(1.5)


shot("settings")
first = whole_page()
print("settings", first, flush=True)
result(all(w in first for w in ("Offline mode", "General", "Playback and downloads", "Servers", "Advanced", "About")), "Settings itself", first)
page("Appearance", "Theme", "Accent color", "Bottom bar", "Movies and shows", "Show cast on show pages")
page("Language", "App language", "Preferred audio language")
page("Notifications", "New episodes and movies", "YouTube bot detection", "Unavailable videos")
page("Player", "Subtitles", then=[
    ("Playback", "Streaming quality", "Autoplay", "Keep audio and video in sync", "Picture-in-picture", "Audio only in the background"),
    ("Controls", "Player buttons", "Colored controls", "Seek back", "5 sec", "15 sec", "Preview thumbnails"),
    ("Gestures", "Use gestures", "Volume and brightness", "Start zoomed in"),
    ("Intros and credits", "Show skip button", "Hide it after", "Start the next episode", "5 sec from the end", "Skip automatically", "SponsorBlock"),
    ("Sleep timer", "Fade out", "Dim the video", "Hide prompts", "Rewind", "Rewind by", "5 minutes"),
    ("JRWI episodes", "Autoplay", "Play the next episode as", "After an episode", "After a Just Rolled With It"),
])
page("Downloads", "Download over mobile data", "Ask to delete watched downloads", "Ask over other apps")
page("Advanced", "Request timeout", "Cache images", "Clear media controls")

step("seconds instead of milliseconds")
tap("Player", exact=True, pause=2)
tap("Controls", exact=True, pause=2)
tap("Seek forward", exact=True, pause=2)
shot("seconds")
shell("input keyevent KEYCODE_MOVE_END KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL")
shell("input text 7.5")
time.sleep(1)
tap("Save", exact=True, pause=2)
result("7.5 sec" in words(), "half a second too", words())
result('name="pref_player_seek_forward_inc" value="7500"' in shell(f"cat {DATA}/shared_prefs/*.xml"), "saved in milliseconds")

step("the player's buttons")
tap("Player buttons", exact=True, pause=2)
print("buttons", words())
shot("buttons")
scroll(900)
print("buttons below", words())
shot("buttons-below")
back(2)

step("the sleep timer's settings")
tap("Sleep timer", exact=True, pause=2)
shot("sleep-timer")
tap("Rewind", exact=True, pause=1.5)
shot("rewind-choices")
listed = words()
result(all(w in listed for w in ("Off", "On", "Ask every time")) and any("fallen asleep" in w for w in listed), "its three choices, with what it does", listed)
tap("Ask every time", exact=True, pause=1.5)
result("Ask every time" in words(), "shows what's picked", words())
tap("Rewind by", exact=True, pause=1.5)
shot("rewind-lengths")
listed = words()
result("75% of the timer" in listed and any("75% of an hour" in w for w in listed), "minutes or a share", listed)
tap("75% of the timer", exact=True, pause=1.5)
shot("sleep-timer-set")
result("75% of the timer" in words(), "picked", words())
back(3)
step("SponsorBlock")
for _ in range(6):
    if find("TubeArchivist", True):
        break
    back()
print("where", words())
crashed()
app_log()
print("problems:", problems)
