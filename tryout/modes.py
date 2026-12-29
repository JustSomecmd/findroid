#!/usr/bin/env python3
"""The two modes, their tabs, and the two sides of the pages: taps, double taps, holds, swipes, back, turning the
phone, offline mode, and Android closing the app."""
from kit import *  # noqa: F403

SIDES = {
    "ta home": ("Latest videos", "Biggest channels"),
    "ta downloads": ("On this phone", "Rescan subscriptions"),
    "jrwi home": ("New episodes", "Storage"),
    "jrwi downloads": ("On this phone", "Check now"),
}


def bar(name):
    return find(name, True, True)


def tap_bar(name, pause=2.0):
    x, y = bar(name)
    tap_at(x, y, pause=pause)


def double(name, turned=None):
    """A double tap that took: on a slow emulator the app can see the two too far apart, and then does what one tap
    does, which is put back before trying again. It took once the mode changed, or [turned] is on screen."""
    servers = ("YOUR ARCHIVE", "JRWI ARCHIVE", "Rescan subscriptions", "Check now")
    before = " | ".join(words())
    mode = "Switch to JRWI" in before
    for go in range(6):
        x, y = bar(name)
        double_tap(x, y)
        after = " | ".join(words())
        if turned in after if turned else ("Switch to JRWI" in after) != mode:
            break
        print(f"  the double tap on {name} came as two single ones", flush=True)
        on_server = any(s in before for s in servers)
        if not turned and on_server != any(s in after for s in servers):
            place = find("Server", True) if on_server else find("Phone", True) or find("Home", True)
            tap_at(*place, pause=2)


def hold(name):
    x, y = bar(name)
    shell(f"input swipe {x} {y - 15} {x} {y - 15} 900")
    time.sleep(2)


def state(name):
    """Which mode, tab and side is on screen, read from the page itself."""
    listed = nodes()
    seen = [w for w in (n.get("text") or n.get("content-desc") for n in listed) if w]
    mode = "jrwi" if "Switch to TubeArchivist" in seen else "ta" if "Switch to JRWI" in seen else "?"
    chosen = [n for n in listed if n.get("selected") == "true"]
    print(f"  state {name}: mode {mode}, selected {[c.get('text') or c.get('content-desc') or middle(c) for c in chosen][:6]}, "
          f"{seen[:14]}", flush=True)
    return mode, seen


def expect(name, mode, *parts, without=()):
    m, seen = state(name)
    flat = " | ".join(seen)
    result(m == mode and all(p in flat for p in parts) and not any(p in flat for p in without), name,
           f"wanted {mode} {parts} without {without}")


setup()
start("Watch Later", 60)
time.sleep(3)
step("every tab and side as they are")
for mode in ("ta", "jrwi"):
    if mode == "jrwi":
        tap("Switch to JRWI")
        time.sleep(3)
    for tab in ("Home", "Channels" if mode == "ta" else "Shows", "Downloads"):
        tap_bar(tab)
        state(f"{mode} {tab}")
        shot(f"{mode}-{tab}")
        if tab in ("Home", "Downloads"):
            if tap("Server", exact=True, must=False, seconds=4):
                time.sleep(1.5)
                state(f"{mode} {tab} server")
                shot(f"{mode}-{tab}-server")
crashed()

TA_HOME, TA_HOME_SERVER = "Watch Later", "YOUR ARCHIVE"
TA_DOWN_SERVER = "Rescan subscriptions"
J_HOME, J_HOME_SERVER = "CONTINUE WATCHING", "JRWI ARCHIVE"
J_DOWN_SERVER = "Check now"


def server():
    tap("Server", exact=True, pause=2)


def leave():
    shell("input keyevent HOME")
    time.sleep(4)
    shell(f"am kill {APP}")
    time.sleep(1)
    print("  still running:", shell(f"pidof {APP}").strip() or "no")
    start()
    time.sleep(6)


step("always the phone's side (as set to begin with)")
tap("Switch to TubeArchivist")
time.sleep(2)
tap_bar("Home")
expect("home", "ta", TA_HOME)
server()
expect("home's server side", "ta", TA_HOME_SERVER)
tap("Switch to JRWI", pause=3)
expect("the switch from a server side", "jrwi", J_HOME)
tap("Switch to TubeArchivist", pause=3)
expect("and back, on the phone's side", "ta", TA_HOME)
server()
tap_bar("Home", pause=3)
expect("a tap on the open tab, from its server side", "ta", TA_HOME)
double("Channels")
expect("a double tap on Channels opens Shows", "jrwi", "Lantern Company", "Shows")
tap_bar("Home")
hold("Home")
expect("holding JRWI's Home", "jrwi", J_HOME_SERVER)
hold("Home")
expect("holding it again", "jrwi", J_HOME)
hold("Downloads")
expect("holding Downloads from Home", "jrwi", J_DOWN_SERVER)
double("Home")
expect("a double tap on Home from there", "ta", TA_HOME)
step("swipes")
swipe(left=False)
expect("a swipe right from Home", "ta", TA_HOME_SERVER)
swipe(left=True)
expect("and left again", "ta", TA_HOME)
swipe(left=True)
expect("on to Channels", "ta", "3 channels")
swipe(left=True)
expect("on to All channels", "ta", "Field Notes")
swipe(left=True)
expect("on to Playlists", "ta", "Quiet evenings")
swipe(left=True)
expect("on to Downloads", "ta", without=("Quiet evenings", TA_DOWN_SERVER))
swipe(left=True)
expect("on to Downloads' server side", "ta", TA_DOWN_SERVER)
swipe(left=True)
expect("nothing after that", "ta", TA_DOWN_SERVER)
step("back")
back()
expect("back from Downloads", "ta", TA_HOME)
tap("Switch to JRWI", pause=3)
tap_bar("Shows")
back()
expect("back from Shows", "jrwi", J_HOME)
back()
expect("back from JRWI's Home", "ta", TA_HOME)
step("a page opened over the tabs, and back")
tap_bar("Channels")
tap("All channels", exact=True, pause=2)
tap("Field Notes", pause=3)
print("channel page", words()[:20])
shot("channel")
if find("Server", True):
    server()
    print("channel's server side", words()[:20])
    shot("channel-server")
    tap("Channel", exact=True, last=True, must=False, pause=2)
back()
expect("back on All channels", "ta", "Field Notes")
step("turning the phone")
tap_bar("Home")
server()
shell("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
time.sleep(4)
state("sideways")
shot("sideways-server")
shell("settings put system user_rotation 0")
time.sleep(4)
expect("upright again on the server's side", "ta", TA_HOME_SERVER)
step("Android closes the app")
leave()
expect("opened again on the phone's side", "ta", TA_HOME)
tap("Switch to JRWI", pause=3)
tap_bar("Shows")
leave()
expect("opened again in JRWI's Shows", "jrwi", "Lantern Company", "Shows")
crashed()

step("sides kept")
restart(tabs_open_on_phone=False)
start("Watch Later", 60)
server()
tap("Switch to JRWI", pause=3)
expect("the switch keeps the server side", "jrwi", J_HOME_SERVER)
double("Home")
expect("a double tap keeps it too", "ta", TA_HOME_SERVER)
tap_bar("Downloads", pause=3)
server()
expect("Downloads' server side", "ta", TA_DOWN_SERVER)
tap_bar("Downloads", pause=3)
expect("a tap on the open tab turns it", "ta", without=(TA_DOWN_SERVER,))
tap_bar("Downloads", pause=3)
expect("and back", "ta", TA_DOWN_SERVER)
tap_bar("Home", pause=3)
expect("another tab on the phone's side", "ta", TA_HOME)
tap_bar("Downloads", pause=3)
expect("Downloads left behind on the phone's side", "ta", without=(TA_DOWN_SERVER,))
tap_bar("Home")
server()
leave()
expect("opened again on the side it was on", "ta", TA_HOME_SERVER)
x, y = bar("Channels")
hx, hy = bar("Home")
shell(f"input tap {x} {y} & sleep 0.15; input tap {hx} {hy} & sleep 0.15; input tap {x} {y}; wait")
time.sleep(3)
expect("three quick taps", "ta", "3 channels")

step("double tap and hold swapped")
restart(tabs_open_on_phone=True, bar_gestures_swapped=True)
start("Watch Later", 60)
double("Home", TA_HOME_SERVER)
expect("a double tap turns the side", "ta", TA_HOME_SERVER)
hold("Downloads")
expect("holding switches the mode", "jrwi", without=(J_DOWN_SERVER,))
shot("swapped")

step("offline")
restart(tabs_open_on_phone=False, bar_gestures_swapped=False, pref_offline_mode=True)
start()
time.sleep(6)
state("offline")
shot("offline-home")
result(not find("Server", True), "no server side to switch to offline")
hold("Home")
state("held offline")
result(not find(TA_HOME_SERVER), "holding does nothing offline")
swipe(left=False)
result(not find(TA_HOME_SERVER), "nor does a swipe")
tap("Switch to JRWI", pause=3)
state("JRWI offline")
shot("offline-jrwi")
hold("Downloads")
result(not find(J_DOWN_SERVER), "nor in JRWI's Downloads")

step("dark")
shell("cmd uimode night yes")
restart(pref_offline_mode=False)
start("Watch Later", 60)
shot("dark-home")
server()
shot("dark-home-server")
crashed()
app_log()
print("problems:", problems)
