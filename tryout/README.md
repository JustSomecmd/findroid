# Try-outs

These run the app on an Android emulator, tap through it, and check what it shows and what it tells the servers. The servers are made up (`servers.py`): TubeArchivist, Jellyfin, a JRWI archive and a media coordinator, with a few videos, channels and episodes that don't exist.

They run on GitHub, one emulator for each test. Nothing here runs by itself: a test is pushed to the branch `try-out` with the app as it is in the working tree, and the log has the results and the pictures.

```sh
bash tryout/push.sh modes lists       # start these two
bash tryout/results.sh modes lists    # wait for them, and see how they went
python3 tryout/sheet.py modes /tmp/modes.jpg 6    # their pictures side by side
bash tryout/push-update.sh            # from the last release to this one
```

It needs [`gh`](https://cli.github.com), signed in. The first test of a version builds the app, which the next ones take over.

- `kit.py` and `helpers.py` have what the tests share: finding and tapping what's on the screen, the player's controls, and the settings the app starts with.
- `tests.txt` has how each test is run. A new test goes in there.
- `vpn/` is a small app that turns a VPN on, for `vpn.py`.
- `tryout.p12` signs the two builds of the update test. No release is signed with it.

The rules that need no screen have unit tests in `src/test` of their module.
