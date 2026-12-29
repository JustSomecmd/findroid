#!/usr/bin/env python3
"""The configuration kept by the coordinator: by itself, after a change, now, and put back from another phone's."""
import json
import urllib.request

from kit import *  # noqa: F403

shell("cmd uimode night yes")
flag("configs")
setup(pref_player_autoplay=False, pref_player_picture_in_picture_gesture=False, pref_accent_color="default",
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="mc-token")


def configs():
    return ask_server("/api/client-configs")["configs"]


def whole(n=0):
    return ask_server("/api/client-configs/" + configs()[n]["id"])


def saved():
    return shell(f"cat {DATA}/shared_prefs/{APP}_preferences.xml")


def backup_section():
    tap("Settings", exact=True, pause=3)
    for _ in range(6):
        if find("Media coordinator", True):
            break
        scroll(900)
    tap("Media coordinator", exact=True, pause=4)
    for _ in range(9):
        if find("Back up now", True):
            break
        scroll(900)
    scroll(400)


step("by itself")
# As after an update: the app was set up before it knew of this, so the daily one hasn't run yet
shell(f"rm -f {DATA}/no_backup/androidx.work.workdb* {DATA}/databases/androidx.work.workdb*")
start("Watch Later", 60)
for _ in range(30):
    if configs():
        break
    time.sleep(2)
result(len(configs()) == 1, "saved soon after the app is there", configs())
first = whole()
print("CONFIG " + json.dumps({k: first[k] for k in ("app", "app_version", "format", "config")}), flush=True)
text = json.dumps(first)
result(not any(t in text for t in ("ta-token", "jrwi-token", "mc-token", "jf-token")), "without a token in it")
result(first["config"]["servers"]["tubearchivist"] == "http://10.0.2.2:8000" and first["config"]["servers"]["jellyfin"][0]["users"] == ["Marlow"],
       "with the servers", first["config"]["servers"])
result(len(first["config"]["settings"]) > 50 and "pref_ta_token" not in first["config"]["settings"], "and every setting", len(first["config"]["settings"]))

step("the page")
backup_section()
shot("section")
print("section", words()[-20:])
result(find("Last backup"), "says when it was saved", words()[-12:])
tap("Back up now", exact=True, pause=4)
result(len(configs()) == 1, "the same again isn't another file", configs())

step("after a change")
back()
shot("settings")
for _ in range(6):
    if find("Appearance", True):
        break
    scroll(-900)
tap("Appearance", exact=True, must=False, seconds=4, pause=2)
shot("interface")
print("interface", words()[:50])
place = None
for _ in range(6):
    place = find("Show media details")
    if place:
        break
    scroll(700)
if place:
    tap_at(*place, pause=2)
before = time.time()
changed = "pref_display_extra_info" in saved()
result(changed, "a setting is changed", words()[:40])
result("config_backup_changed" in shell(f"dumpsys jobscheduler | grep -c {APP}") or len(configs()) == 1, "and not sent at once", len(configs()))
while time.time() - before < 420 and len(configs()) < 2:
    time.sleep(15)
result(len(configs()) == 2, f"sent {int(time.time() - before)} s after it", [c["id"] for c in configs()])
if len(configs()) == 2:
    a, b = whole(0)["config"], whole(1)["config"]
    print("differs", [k for k in a["settings"] if a["settings"][k] != b["settings"].get(k)], flush=True)

step("another phone's")
other = json.loads(json.dumps(whole()["config"]))
other["settings"] |= {"pref_accent_color": "#D81B60", "pref_player_seek_forward_inc": 30000, "pref_hide_episode_numbers": True,
                      "pref_player_media_segments_skip_button_type": ["OUTRO"], "pref_image_cache_size": 500, "pref_from_the_future": "x"}
other["servers"] |= {"tubearchivist": "http://192.0.2.7:8000"}
other["show_colors"] = [{"show": "tide-tables", "main": "#123456", "accent": "#FEDCBA"}]
other["playlist_orders"] = [{"playlist": "PLevenings000000000000000000000001", "order": "NEWEST"}]
urllib.request.urlopen(urllib.request.Request("http://localhost:8095/api/client-configs/seed", data=json.dumps(other).encode(),
                                              headers={"Content-Type": "application/json"}, method="POST"))
stop()
start("Watch Later", 60)
backup_section()
tap("Restore", exact=True, pause=3)
shot("pick")
print("pick", words())
result(find("Old phone", True) and find("This phone (this phone)", True) and not find("PC", True), "the backups of both phones", words())
tap("Old phone", exact=True, pause=2)
shot("confirm")
print("confirm", words())
tap("Restore", exact=True, last=True, pause=8)
shot("restored")
text = saved()
result("#D81B60" in text and 'name="pref_player_seek_forward_inc" value="30000"' in text, "its settings are here")
result('name="pref_hide_episode_numbers" value="true"' in text and "from_the_future" not in text, "only those this version has")
result("<string>OUTRO</string>" in text and "INTRO" not in text.split("skip_button_type")[1][:120], "a list of picks too")
result("10.0.2.2:8000" in text and "192.0.2.7" not in text and "ta-token" in text, "the servers stay as they were")
colors = shell(f"cat {DATA}/shared_prefs/jrwi_show_colors.xml")
result("tide-tables.main" in colors and str(0x123456 - 0x1000000) in colors, "a show's colours", colors)
orders = shell(f"cat {DATA}/shared_prefs/tubearchivist_playlist_orders.xml")
result("NEWEST" in orders, "a playlist's order", orders)
result(find("Watch Later"), "and the app starts over", words()[:12])
crashed()

step("a coordinator without it")
flag("configs", None)
stop()
start("Watch Later", 60)
tap("Settings", exact=True, pause=3)
for _ in range(6):
    if find("Media coordinator", True):
        break
    scroll(900)
tap("Media coordinator", exact=True, pause=4)
for _ in range(5):
    scroll(1200)
result(not find("Back up now", True), "has no such section", words()[-8:])
crashed()
print("problems:", problems)
