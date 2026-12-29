#!/usr/bin/env python3
"""Topics: the Channels tab with only the followed ones, a topic's page, Unsorted, moving, pinning, the queue's pick."""
from kit import *  # noqa: F403

shell("cmd uimode night yes")
for name in ("seen", "sizes", "topics"):
    flag(name)
setup(pref_player_autoplay=False, pref_player_picture_in_picture_gesture=False,
      pref_coordinator_url="http://10.0.2.2:8095", pref_coordinator_token="t")

MARSH, OWLS = "A year in the salt marsh", "Listening for owls"


def topics():
    return {t["name"]: t["videos"] for t in ask_server("/api/topics")["topics"]}


def channels(tab):
    if not find("Switch to JRWI"):
        tap("Switch to TubeArchivist", seconds=40, pause=2)
    tap("Channels", exact=True, last=True, pause=3)
    # On the page's own switch, which Playlists is on too: the title and the bar have its name as well
    listed = nodes()
    height = middle(next(n for n in listed if n.get("text") == "Playlists"))[1]
    tap_at(*next(middle(n) for n in listed if n.get("text") == tab and abs(middle(n)[1] - height) < 20), pause=3)


def name_it(name):
    field = next(n for n in nodes() if (n.get("class") or "").endswith("EditText"))
    tap_at(*middle(field))
    type_in(name)


step("the Channels tab")
start("Watch Later", 60)
channels("Channels")
shot("channels")
result(find("Harbour Workshop") and not find("Field Notes"), "only those subscribed to", words()[:40])
result(find("Topics", True) and not find("All channels"), "Topics beside it")

step("Topics")
tap("Topics", exact=True, pause=3)
shot("topics")
listed = words()
print("topics", listed[:40])
result([w for w in listed if w in ("Unsorted", "Boats", "Radio")] == ["Unsorted", "Boats", "Radio"], "Unsorted first, then the user's order")
result("2 videos" in listed and "1 video" in listed, "with their counts")

step("Unsorted")
tap("Unsorted", exact=True, pause=4)
shot("unsorted")
print("unsorted", words()[:40])
result(find(MARSH) and find(OWLS), "both of Field Notes' videos", words()[:30])
result(sum(w == "Topic" for w in words()) == 2 and not find("Nature"), "a Topic button on each, and no suggestions", words()[:40])
tap_at(*find("Topic", True), pause=3)
shot("sheet")
print("sheet", words()[:40])
result(find("Move to topic", True) and find("All of Field Notes") and find("New topic"), "which opens the topics")
tap("New topic", pause=2)
name_it("Nature")
tap("Create", exact=True, pause=5)
shot("moved")
result(topics().get("Nature") == 1 and not (find(MARSH) and find(OWLS)), "one is in a new topic, and gone from here", topics())
tap("Topic", exact=True, pause=3)
tap("All of Field Notes", pause=1)
tap("Boats", exact=True, pause=5)
result(ask_server("/api/topics/of?channel_ids=" + "UCfieldnotes00000000003b")["channels"][0]["topic_id"] == "t_boats00001",
       "the whole channel put in Boats", topics())
result(find("Every video is in a topic"), "and Unsorted is empty", words()[:20])
back()
time.sleep(2)

step("a topic's page")
tap("Boats", exact=True, pause=4)
shot("boats")
print("boats", words()[:40])
LEFT = OWLS if find(OWLS) else MARSH
result(find("Rebuilding a wooden dinghy, part 1") and find(LEFT), "its own video and the channel's")
tap("Order", exact=True, pause=1.5)
tap("Oldest download", pause=4)
shot("boats-oldest")
listed = words()
result(listed.index(LEFT) < listed.index("Rebuilding a wooden dinghy, part 1"), "the oldest download first", listed[:20])
tap("More options", exact=True, pause=1.5)
shot("boats-menu")
result(all(w in words() for w in ("Rename topic", "Move to top", "Move up", "Move down", "Delete topic")), "its menu", words()[-10:])
tap("Move down", exact=True, pause=3)
result(list(topics())[:2] == ["Radio", "Boats"], "one lower", topics())
tap("More options", exact=True, pause=1.5)
tap("Rename topic", pause=2)
name_it("-yard")
shot("rename")
tap("Rename", exact=True, pause=3)
result(any("yard" in t for t in topics()), "with another name", topics())
result(any("yard" in w for w in words()), "in its bar too", words()[:6])

step("from one topic to another")
tap("More about this video", pause=2)
shot("video-menu")
result(find("Move to topic", True), "in the video's menu too", words()[-12:])
back()
result(find("Topic", True), "a Topic button on a topic's videos too")
tap("Topic", exact=True, pause=3)
shot("sheet-current")
print("sheet", words()[:40])
result(find("It's here now"), "where it is now is ticked")
tap("Radio", exact=True, pause=4)
result(topics()["Radio"] == 1, "moved to Radio", topics())
back()

step("a channel's page")
channels("Channels")
open_page("owls", OWLS)
tap("Field Notes", pause=4)
tap("More options", exact=True, pause=1.5)
shot("channel-menu")
result(find("Move to topic", True) and find("Pin to Channels", True), "moves and pins", words()[-8:])
tap("Pin to Channels", exact=True, pause=4)
back(3)
channels("Channels")
time.sleep(3)
shot("channels-pinned")
result(find("Field Notes"), "on the Channels tab once it's pinned", words()[:40])

step("the channels in a topic")
tap("Topics", exact=True, pause=3)
tap("Boats", pause=4)
tap("More options", exact=True, pause=1.5)
tap("Channels in this topic", exact=True, pause=3)
shot("topic-channels")
print("channels in it", words()[-12:])
result(find("Field Notes", True, last=True) and find("Take out", True), "the channel put in it whole is listed", words()[-10:])
tap("Take out", exact=True, pause=4)
result(ask_server("/api/topics/of?channel_ids=UCfieldnotes00000000003b")["channels"][0]["topic_id"] is None, "and taken out with one tap")
shot("topic-channels-after")
for _ in range(3):
    if find("New topic", True):
        break
    back()

step("holding a channel")
WORKSHOP = "UCharbourworkshop0000001"[:24]
place_of = lambda: ask_server(f"/api/topics/of?channel_ids={WORKSHOP}")["channels"][0]
channels("Channels")
hold("Harbour Workshop")
shot("channel-held")
listed = words()
print("held", listed[-14:])
result("Mark all as watched" not in listed and all(w in listed for w in ("Mark all as seen", "Move to topic", "Unsubscribe")), "its menu", listed[-14:])
result(not any(w.startswith("Take out of") for w in listed), "nothing to take it out of yet")
tap("Move to topic", exact=True, pause=3)
shot("channel-topics")
tap("Radio", exact=True, pause=5)
result(place_of()["topic_id"] == "t_radio00002", "moved to a topic from there", place_of())
time.sleep(3)
hold("Harbour Workshop")
shot("channel-held-in-topic")
tap("Take out of Radio", exact=True, pause=5)
result(place_of()["topic_id"] is None, "and out with one tap", place_of())
hold("Harbour Workshop")
tap("Mark all as seen", exact=True, pause=5)
told = asked("POST /api/seen ")
result(bool(told) and "hw_boat0001" in told[-1] and "hw_boat0002" in told[-1], "both unseen ones seen", told[-1:])
hold("Harbour Workshop")
shot("channel-held-seen")
result("Mark all as seen" not in words(), "not offered again", words()[-12:])
tap("Unsubscribe", exact=True, pause=5)
shot("unsubscribed")
print("without it", words()[:30])
crashed()

step("a new topic")
channels("Channels")
tap("Topics", exact=True, pause=2)
tap("New topic", exact=True, pause=2)
name_it("Radio")
tap("Create", exact=True, pause=2)
shot("name-taken")
result(list(topics()).count("Radio") == 1, "not twice by one name", topics())

step("the queue's card")
tap("Downloads", exact=True, last=True, pause=3)
tap("Server", exact=True, must=False, seconds=3, pause=3)
tap("Add to queue", pause=2, must=False, seconds=5)
scroll(300)
shot("queue-card")
print("card", words()[:60])
result(find("Topic", True) and find("None", True), "a topic to pick", words()[-20:])
tap("Video, playlist or channel links", pause=1)
type_in("https://youtu.be/dQw4w9WgXcQ")
hide_keyboard()
tap("None", exact=True, pause=2)
shot("queue-topics")
tap("Radio", exact=True, pause=2)
tap("Add to queue", exact=True, last=True, pause=4)
placed = ask_server("/api/topics/of?youtube_ids=dQw4w9WgXcQ")["videos"][0]["topic_id"]
result(placed == "t_radio00002", "the link's video has its place before it's downloaded", placed)

step("the rule")
stop()
start("Watch Later", 60)
tap("Settings", exact=True, pause=3)
for _ in range(6):
    if find("Media coordinator", True):
        break
    scroll(900)
tap("Media coordinator", exact=True, pause=4)
for _ in range(6):
    if find("On the Channels tab from", False):
        break
    scroll(700)
shot("rule")
print("rule", words()[:50])
result(find("On the Channels tab from 5 videos"), "from 5 videos at first")
at = find("On the Channels tab from")[1]
tap_at(*min((middle(n) for n in nodes() if n.get("text") == "Change" and middle(n)[1] > at), key=lambda p: p[1]), pause=2)
shot("rule-dialog")
tap("2", exact=True, pause=1)
tap("Save", exact=True, pause=4)
result(ask_server("/api/topics")["rule"]["channel_videos"] == 2 and find("On the Channels tab from 2 videos"), "now from 2", words()[:50])
step("a long topic opens at its first video")
import json
import urllib.request
long = ask_server("/api/topics")["topics"][0]
urllib.request.urlopen(urllib.request.Request("http://localhost:8095/api/topics/place", method="POST", headers={"Content-Type": "application/json"},
                                              data=json.dumps({"topic_id": long["id"], "channel_ids": [WORKSHOP, "UCnightradio00000000002a"[:24], "UCfieldnotes00000000003b"[:24],
                                                                                                    "UClanternfilms000000004c"[:24]]}).encode()))
stop()
start("Watch Later", 60)
channels("Topics")
time.sleep(3)
tap(long["name"], exact=True, pause=4)
shot("long-topic")
first = ask_server(f"/api/topics/{long['id']}/videos?page=1&size=25&sort=downloaded&order=asc")["videos"]
listed = words()
print("long topic", len(first), listed[:12])
result(len(first) >= 9 and any(first[0]["title"] in w for w in listed) and not any(first[-1]["title"] in w for w in listed), "at the first of many", (first[0]["title"], first[-1]["title"], listed[:14]))
restart()
flag("topics", None)
start("Watch Later", 60)
if not find("Switch to JRWI"):
    tap("Switch to TubeArchivist", seconds=40, pause=2)
tap("Channels", exact=True, last=True, pause=3)
time.sleep(4)
shot("without")
result(find("All channels", True), "a coordinator without topics has every channel again", words()[:12])
crashed()
print("problems:", problems)
