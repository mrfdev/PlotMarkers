#!/usr/bin/env python3
"""Exercise real Java player commands against a fresh synthetic macOS gameplay fixture."""

import argparse
from contextlib import closing, contextmanager
import errno
import json
import os
from pathlib import Path
import re
import sqlite3
import subprocess
import time
import urllib.error
import urllib.request

from fixture import ARTIFACT, BUILDS, RELEASE, ROOT, SERVERS, prefix, properties, sha, verify
from fixture_client import Player

if not __debug__:
    raise SystemExit("Assertions are required for verification")

OWNER = "MarkerTester"
GUEST = "MarkerGuest"
ERROR = re.compile(r" ERROR\]|generated an exception|Error occurred while (?:enabling|disabling)|"
                   r"NoClassDefFoundError|NoSuchMethodError|UnsupportedClassVersionError|PLOT AREA CANNOT BE NULL")


def rows_of(marker):
    return re.sub(r"<(?:span [^>]+|/span|/?b)>", "", marker["detail"]).split("<br>")


def plot_id(marker):
    owner, plot, *_ = rows_of(marker)
    assert owner == "Owner: " + marker["label"]
    assert re.fullmatch(r"Plot: -?\d+;-?\d+", plot)
    return plot.removeprefix("Plot: ")


class Session:
    def __init__(self, work, build, results):
        self.work = work
        self.build = build
        self.results = results
        self.port = int(properties(work / "server.properties")["server-port"])
        self.url = f"http://127.0.0.1:{self.port + 3}/"
        self.checks = []
        self.players = []

    def log(self):
        return self.path.read_text(errors="replace")

    def has_error(self, text):
        return ERROR.search(text)

    def wait(self, check, description, timeout=75):
        until = time.monotonic() + timeout
        while time.monotonic() < until:
            assert self.process.poll() is None, "Premature Paper exit"
            assert not self.has_error(self.log()), f"Server error, see {self.path}"
            if value := check():
                print("PASS", description, flush=True)
                self.checks.append(description)
                return value
            time.sleep(0.2)
        raise AssertionError(f"Timed out on {description}, see {self.path}")

    def command(self, value, expected=None):
        offset = len(self.log())
        self.process.stdin.write(value + "\n")
        self.process.stdin.flush()
        if expected:
            self.wait(lambda: expected in self.log()[offset:], value.split()[0] + " acknowledged")

    def await_release(self, mode="gameplay"):
        # macOS retains the server end of a kicked player's TCP connection in TIME_WAIT.
        # Require a normal bind on all four ports again before the restart.
        deadline = time.monotonic() + 140
        while True:
            try:
                verify(self.work, self.build, mode)
                return
            except OSError as error:
                if error.errno != errno.EADDRINUSE or time.monotonic() >= deadline:
                    raise
                time.sleep(3)

    @contextmanager
    def run(self, phase):
        self.path = self.results / f"{phase}.log"
        print("Starting", self.path, flush=True)
        with self.path.open("w") as log:
            self.process = subprocess.Popen([str(ROOT / "scripts/start-test-server.sh"), str(self.work)],
                                            cwd=ROOT, stdin=subprocess.PIPE, stdout=log, stderr=subprocess.STDOUT,
                                            text=True)
            try:
                self.wait(lambda: "Done (" in self.log() and " POI marker" in self.log()
                          and " shape marker" in self.log(), f"Paper {self.build} {phase}", 420)
                assert f"Paper version 26.4.1-{self.build}-" in self.log()
                yield
            finally:
                for player in self.players:
                    player.close()
                if self.players:
                    # Preserve only synthetic client replies in the ignored, private run directory.
                    with (self.results / f"{phase}-clients.log").open("w") as trace:
                        for player in self.players:
                            print(player.name, player.position, repr(player.failure), file=trace)
                            for message in player.messages:
                                print(repr(message), file=trace)
                self.players.clear()
                if self.process.poll() is None:
                    self.command("stop")
                    try:
                        self.process.wait(timeout=100)
                    except subprocess.TimeoutExpired:
                        self.process.terminate()
                        self.process.wait(timeout=20)
                        raise AssertionError("Fixture did not stop cleanly")
        text = self.log()
        assert self.process.returncode == 0 and not self.has_error(text)
        assert text.count("[PlotMarkers] Enabling PlotMarkers") == 1
        assert text.count("[PlotMarkers] Disabling PlotMarkers") == 1
        for world in ("overworld", "the_nether", "the_end", "builders"):
            assert f"Halted I/O scheduler for world 'minecraft:{world}'" in text, world + " did not save"
        assert "[BlueMap] Saved and stopped!" in text and "All RegionFile I/O tasks to complete" in text
        assert not any("[PlotMarkers]" in line and " WARN]" in line for line in text.splitlines())
        self.checks.append(phase + " clean exit")
        print("PASS", self.checks[-1], flush=True)

    def join(self, name):
        player = Player(self.port, name)
        self.players.append(player)
        def joined():
            if player.failure:
                raise AssertionError(f"Fixture connection failed for {name}: {player.failure}")
            return player.ready.is_set()
        self.wait(joined, name + " joined")
        return player

    def send(self, player, command, expected):
        # Pace the non-op as a real player. Paper's normal spam protection stays enabled.
        if player.name == GUEST:
            time.sleep(1.25)
        before = len(player.messages)
        player.command(command)
        self.wait(lambda: any(expected in msg for msg in player.messages[before:]),
                  " ".join(command.split()[:2]) + " reply")

    def claim(self, player):
        before = len(player.messages)
        self.send(player, "plot claim", b"successfully claimed")
        # PlotSquared can asynchronously move a new owner onto the road after the success message.
        self.wait(lambda: any(b"You have been teleported" in msg for msg in player.messages[before:]),
                  "claim teleport completed")

    def move(self, player, x):
        # CMI also registers /tp in the purchase fixture.
        self.command(f"execute in minecraft:builders run minecraft:teleport {player.name} {x} 63 50",
                     "Teleported " + player.name)
        # Minecraft centers integer teleport coordinates on the target block.
        self.wait(lambda: int(player.position[0]) == x and int(player.position[2]) == 50,
                  "teleport into plot world")
        time.sleep(0.4)

    def layers(self):
        try:
            with urllib.request.urlopen(self.url + "maps/builders/live/markers.json", timeout=4) as response:
                data = json.load(response)
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError):
            return None
        return data if {"poimarkers", "shapemarkers"}.issubset(data) else None

    def markers(self, owners, outlines):
        def read():
            data = self.layers()
            if not data:
                return None
            pins = list(data["poimarkers"]["markers"].values())
            shapes = list(data["shapemarkers"]["markers"].values())
            if len(pins) != len(owners) or len(shapes) != len(outlines):
                return None
            for group, expected in ((pins, owners), (shapes, outlines)):
                actual = {plot_id(m): m["label"] for m in group}
                if actual != expected:
                    return None
                if any(m["position"]["y"] != 63 for m in group):
                    return None
            return data
        return self.wait(read, f"owners, IDs and height for {len(owners)} pins, {len(outlines)} shapes")

    def database(self):
        path = self.work / "plugins/PlotSquared/storage.db"
        with closing(sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)) as db:
            rows = db.execute("SELECT plot_id_x, plot_id_z, owner FROM plot WHERE world=?", ("builders",)).fetchall()
            values = {f"{x};{z}": owner for x, z, owner in rows}
            assert len(values) == len(rows), "Duplicate ownership rows"
            return values

    def server_uuid(self, name):
        return re.search(rf"UUID of player {name} is ([0-9a-f-]{{36}})", self.log())[1]

    def popup(self, *args):
        subprocess.run(["node", str(ROOT / "scripts/marker-browser.cjs"), self.url, *args],
                       cwd=self.results, check=True, timeout=100)
        self.checks.append("browser icon and owner popup")

    def merged_display(self, player):
        config = self.work / "plugins/PlotMarkers/config.yml"
        original = config.read_bytes()
        private = original + b"""
    one-pin-per-merge: true
    show-owner-name: false
    show-first-played: false
    show-last-seen: false
    show-alias: true
"""

        def expect(alias):
            def changed():
                data = self.layers()
                if not data:
                    return False
                pins, shapes = (data[key]["markers"] for key in ("poimarkers", "shapemarkers"))
                if set(pins) != {":1:1"} or set(shapes) != {"shape::1:1:0"}:
                    return False
                if pins[":1:1"]["position"] != {"x": 52, "y": 63, "z": 52}:
                    return False
                expected = ["Plot: 1;1"] + (["Alias: " + alias] if alias else []) + ["Merged plots: 2"]
                return all(m["label"] == "Plot 1;1" and rows_of(m) == expected
                           for m in [pins[":1:1"], shapes["shape::1:1:0"]])
            self.wait(changed, "private merged pin and outline, alias " + (alias or "absent"), 25)

        try:
            config.write_bytes(private)
            self.command("plotmarkers check", "Check passed.")
            self.command("plotmarkers reload", "Reload complete.")
            expect("")
            self.command("plotmarkers status", "Pins: 1, outlines: 1")
            self.move(player, 50)
            for alias in ("Garden", "Orchard"):
                player.command("plot alias set " + alias)
                expect(alias)
            self.command("bluemap reload", "BlueMap reloaded!")
            self.command("plotmarkers status")
            self.wait(lambda: "Created 1 POI marker for builders." in self.log().split("BlueMap reloaded!")[-1],
                      "merged privacy settings rebound after BlueMap reload")
            expect("Orchard")
            player.command("plot alias remove")
            expect("")
        finally:
            config.write_bytes(original)
        self.command("plotmarkers reload", "Reload complete.")
        self.markers({"1;1": OWNER, "2;1": OWNER}, {"1;1": OWNER})

    def find_plots(self, owner, guest):
        # Both players own one cell after transfer. Only the exact public binding should yield a link.
        config = self.work / "plugins/PlotMarkers/config.yml"
        original = config.read_bytes()
        public = (b"public-map-url: https://maps.example.org/server\n" + original
                  + b"\n    public-map-id: builders\n    show-owner-name: false\n"
                  + b"    show-first-played: false\n    show-last-seen: false\n")
        root = b"https://maps.example.org/server/#builders"
        def linked(player, command, suffix):
            start = len(player.messages)
            self.send(player, "plotmarkers " + command, root + suffix)
            replies = [m for m in player.messages[start:] if root in m]
            assert any(b"open_url" in msg and root + suffix in msg for msg in replies)
            assert all(b"Owner:" not in m and b"Last seen:" not in m and b"First played:" not in m for m in replies)
            return replies
        try:
            config.write_bytes(public)
            self.command("plotmarkers check", "Check passed.")
            self.command("plotmarkers reload", "Reload complete.")
            self.command("plotmarkers map builders", root.decode())
            self.command("plotmarkers worlds", "builders (public)")
            self.move(guest, 155)
            linked(guest, "map", b"")
            linked(guest, "here", b":155:63:52:260:0:0:0:0:perspective")
            for player, x in [(owner, 52), (guest, 155)]:
                replies = linked(player, "mine", f":{x}:63:52:".encode())
                assert len(replies) == 1 and f":{x}:63:52:".encode() in replies[0]
            self.send(guest, "plotmarkers mine 0", b"start at 1")
            self.send(guest, "plotmarkers mine 2", b"Choose a page from 1 to 1")
            self.send(guest, "plotmarkers map missing", b"No public plot map")
            self.move(guest, 258)
            self.send(guest, "plotmarkers here", b"This plot is unclaimed.")
            self.move(guest, 103)
            self.send(guest, "plotmarkers here", b"road")
            self.send(owner, "plotmarkers inspect 2;1", b"pin: present")
            self.send(owner, "plotmarkers refresh builders", b"Refresh complete.")
            linked(guest, "mine", b":155:63:52:")
            # Six cells owned by the operator span two pages. Keep the guest's plot out of both.
            extra = [258, 361, 464, 567, 670]
            for x in extra:
                self.move(owner, x)
                self.claim(owner)
            for page, count, button, target in [(1, 5, b"Next", 2), (2, 1, b"Previous", 1)]:
                start = len(owner.messages)
                self.send(owner, "plotmarkers mine " + str(page), button)
                replies = owner.messages[start:]
                assert any(b"run_command" in m and f"/plotmarkers mine {target}".encode() in m for m in replies)
                links = [m for m in replies if root in m]
                assert len(links) == count and all(b":155:63:52:" not in msg for msg in links)
                assert (b":670:63:52:" in links[-1]) == (page == 2)
            for x in extra:
                self.move(owner, x)
                self.send(owner, "plot delete", b"has been deleted")
            self.checks.append("public links, privacy, ownership transfer and pagination")
            print("PASS", self.checks[-1], flush=True)
        finally:
            config.write_bytes(original)
        self.command("plotmarkers reload", "Reload complete.")
        self.send(guest, "plotmarkers map builders", b"No public plot map")
        self.markers({"1;1": OWNER, "2;1": GUEST}, {"1;1": OWNER, "2;1": GUEST})

    def exercise(self, browser):
        first = {"1;1": OWNER}
        both = {**first, "2;1": OWNER}
        split = {**first, "2;1": GUEST}
        with self.run("mutations"):
            self.markers({}, {})
            user = self.join(OWNER)
            other = self.join(GUEST)
            expected_db = {"1;1": self.server_uuid(OWNER), "2;1": self.server_uuid(GUEST)}
            for command, message in [("plotmarkers", b"Shows PlotSquared"), ("plotmarkers info", b"Docs:"),
                                     ("plotmarkers status", b"Status: enabled"),
                                     ("plotmarkers version", ARTIFACT.encode()),
                                     ("plotmarkers debug", b"26.4.1.build.91-beta"),
                                     ("plotmarkers:plotmarkers status", b"Markers: ready"),
                                     ("plotmarkers invalid", b"Usage: /plotmarkers [info|version|status|debug|map|mine|here]")]:
                self.send(other, command, message)
            for command in ("plotmarkers check", "plotmarkers:plotmarkers reload", "plotmarkers worlds",
                            "plotmarkers inspect 1;1 builders", "plotmarkers refresh", "plotmarkers:plotmarkers refresh builders"):
                self.send(other, command, b"You do not have permission to use this command.")
            other.complete("/plotmarkers ")
            self.wait(lambda: other.suggestions, "non-op tab completion")
            suggestions = other.suggestions[-1]
            assert all(word in suggestions for word in (b"info", b"debug", b"version", b"status", b"mine", b"map", b"here"))
            admin = (b"check", b"reload", b"worlds", b"inspect", b"refresh")
            assert not any(word in suggestions for word in admin)
            self.send(other, "plotmarkers map builders", b"No public plot map")
            self.send(other, "plotmarkers mine", b"no claimed plots on public maps")
            self.command("op " + OWNER, "operator")
            user.complete("/plotmarkers ")
            self.wait(lambda: any(all(word in line for word in admin) for line in user.suggestions),
                      "admin tab completion")
            for player in (user, other):
                self.command("gamemode creative " + player.name)
            self.move(other, 50)
            self.send(other, "plotmarkers here", b"No public plot map")
            self.send(user, "plotmarkers worlds", b"builders")
            self.send(user, "plotmarkers inspect 1;1 builders", b"unclaimed")
            self.send(other, "plot claim", b"plots.claim")
            time.sleep(1)
            self.markers({}, {})
            self.move(user, 50)
            self.claim(user)
            self.markers(first, first)
            if browser:
                # Keep both live player name tags away from the popup while retaining online ownership.
                self.move(user, 360)
                self.move(other, 360)
                self.popup()
                self.move(other, 50)
            self.send(user, "plotmarkers inspect 1;1 builders", b"is claimed")
            # A duplicate claim and a non-owner delete must leave the plot intact.
            self.move(user, 50)
            self.send(other, "plot delete", b"plots.delete")
            self.send(user, "plot claim", b"already claimed")
            self.command("bluemap reload", "BlueMap reloaded!")
            self.markers(first, first)
            self.move(user, 155)
            self.claim(user)
            self.markers(both, both)
            self.move(user, 155)
            self.send(user, "plot merge west false", b"merged")
            merged = self.markers(both, first)
            ring = next(iter(merged["shapemarkers"]["markers"].values()))["shape"]
            assert max(p["x"] for p in ring) - min(p["x"] for p in ring) == 206
            self.merged_display(user)
            self.move(user, 155)
            self.send(user, "plot unlink false", b"unlinked")
            self.markers(both, both)
            self.move(user, 155)
            self.send(user, "plot setowner " + expected_db["2;1"], b"successfully set the plot owner")
            self.markers(split, split)
            self.find_plots(user, other)
            self.command("execute in minecraft:overworld run tp " + GUEST + " 0 100 0", "Teleported " + GUEST)
            self.command("kick " + GUEST + " fixture", "left the game")
            self.markers(split, split)
            self.join(GUEST)
            self.markers(split, split)
            self.command("bluemap reload", "BlueMap reloaded!")
            # Shutdown while the reload still has its delayed setup pending.
        assert self.database() == expected_db, "Plot ownership did not persist across shutdown"
        self.await_release()
        with self.run("restart"):
            self.markers(split, split)
            user = self.join(OWNER)
            self.command("gamemode creative " + OWNER)
            for x, remaining in ((155, first), (50, {})):
                self.move(user, x)
                self.send(user, "plot delete", b"has been deleted")
                self.markers(remaining, remaining)
            self.move(user, 50)
            self.claim(user)
            self.move(user, 155)
            self.claim(user)
            self.move(user, 155)
            self.send(user, "plot merge west false", b"merged")
            self.markers(both, first)
            self.move(user, 50)
            self.send(user, "plot delete", b"has been deleted")
            self.markers({}, {})
            self.command("bluemap reload", "BlueMap reloaded!")
            self.markers({}, {})
        assert self.database() == {}, "Deleted plots persisted"
        self.checks.append("database ownership and deletion")
        print("PASS gameplay, restart and database checks", flush=True)

    def exercise_delete(self, cell):
        # Isolate a single merged deletion. A reload can conceal a stale live layer.
        with self.run("merged-delete"):
            self.markers({}, {})
            player = self.join(OWNER)
            self.command("op " + OWNER, "operator")
            self.command("gamemode creative " + OWNER)
            for x in (50, 155):
                self.move(player, x)
                self.claim(player)
            self.move(player, 155)
            self.send(player, "plot merge west false", b"merged")
            self.markers({"1;1": OWNER, "2;1": OWNER}, {"1;1": OWNER})
            self.move(player, 50 if cell == "base" else 155)
            self.send(player, "plot delete", b"has been deleted")
            end = time.monotonic() + 30
            cleared = False
            previous = None
            while time.monotonic() < end:
                data = self.layers()
                if data:
                    cells = {key: sorted(plot_id(m) for m in data[key]["markers"].values())
                             for key in ("poimarkers", "shapemarkers")}
                    if cells != previous:
                        print("Post-delete layer cells", cells, flush=True)
                        previous = cells
                    if not any(cells.values()):
                        cleared = True
                        break
                time.sleep(0.5)
            self.command("bluemap reload", "BlueMap reloaded!")
            self.markers({}, {})
        assert self.database() == {}, "Deleted plots persisted in PlotSquared"
        assert cleared, "Merged delete left a live marker until BlueMap reload"
        self.checks.append("merged deletion cleared both layers before reload")
        print("PASS", self.checks[-1], flush=True)

    def exercise_claims(self, browser):
        # Show sub-day changes when the owner leaves, without changing production defaults.
        config = self.work / "plugins/PlotMarkers/config.yml"
        original = config.read_bytes()
        assert b"date-format: MM/dd/yy" in original
        try:
            config.write_bytes(original.replace(b"date-format: MM/dd/yy", b"date-format: 'yyyy-MM-dd HH:mm:ss'"))
            with self.run("claims"):
                self.markers({}, {})
                players = [self.join(OWNER), self.join(GUEST)]
                for player in players:
                    self.command("op " + player.name, "operator")
                    self.command("gamemode creative " + player.name)
                    self.move(player, 50)
                offsets = {p: len(p.messages) for p in players}
                for player in players:
                    player.command("plot claim")
                def replied(p, fragment):
                    return any(fragment in msg for msg in p.messages[offsets[p]:])
                def accepted(p):
                    return replied(p, b"successfully claimed")

                # PlotSquared answers "Plot not claimed" when the competing request
                # is still in flight, or "already claimed" if it finished first.
                self.wait(lambda: all(accepted(p) or replied(p, b"already claimed") or replied(p, b"Plot not claimed")
                                      for p in players), "both competing claims answered")
                assert sum(map(accepted, players)) == 1
                owner, other = sorted(players, key=accepted, reverse=True)
                expected = {"1;1": owner.name}
                previous = self.markers(expected, expected)
                def dates(data):
                    values = []
                    for layer in ("poimarkers", "shapemarkers"):
                        rows = rows_of(next(iter(data[layer]["markers"].values())))[2:]
                        assert len(rows) in (1, 2)
                        for label, row in zip(("First played", "Last seen"), rows):
                            assert re.fullmatch(label + r": \d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}", row)
                        values.append([row.split(": ", 1)[1] for row in rows])
                    return values
                before = dates(previous)
                assert before[0] == before[1]
                time.sleep(1.2)
                self.command("kick " + owner.name + " fixture", "left the game")
                def refreshed():
                    data = self.layers()
                    if not data or not all(data[layer]["markers"] for layer in ("poimarkers", "shapemarkers")):
                        return False
                    now = dates(data)
                    return (now[0] == now[1] and now[0][0] == before[0][0] and len(now[0]) == 2
                            and now[0][1] > before[0][-1])
                self.wait(refreshed, "both last-seen values advanced after quit")
                if browser:
                    # Check the offline owner popup clear of both live player overlays.
                    self.move(other, 360)
                    self.popup(owner.name)
                other.command("plot auto")
                def auto_plot():
                    data = self.layers()
                    if not data:
                        return None
                    for marker in data["poimarkers"]["markers"].values():
                        if marker["label"] == other.name:
                            return plot_id(marker)
                key = self.wait(auto_plot, "automatic claim published", 90)
                assert key != "1;1"
                expected[key] = other.name
                self.markers(expected, expected)
                self.command("bluemap reload", "BlueMap reloaded!")
                self.markers(expected, expected)
                ownership = {k: self.server_uuid(v) for k, v in expected.items()}
            assert self.database() == ownership
            self.checks.append("exactly two unique stored claims with server UUIDs")
            print("PASS", self.checks[-1], flush=True)
        finally:
            config.write_bytes(original)


def main():
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--paper-build", choices=BUILDS, default=BUILDS[1])
    parser.add_argument("--suffix", default="")
    parser.add_argument("--browser", action="store_true", help="Use installed Chrome and Playwright for the test popup")
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--claims", action="store_true", help="Run competing claims, last-seen and auto-claim checks")
    modes.add_argument("--merged-delete", nargs="?", const="base", choices=("base", "second"),
                       help="Delete a fresh merge from its base or second cell")
    args = parser.parse_args()
    if args.merged_delete and args.browser:
        parser.error("Use --browser with the two-client checks")
    name = prefix(args.paper_build) + "-gameplay" + ("-" + args.suffix if args.suffix else "")
    work = (SERVERS / name).resolve()
    verify(work, args.paper_build, "gameplay")
    assert not (work / "plugins/PlotSquared/storage.db").exists(), "Prepare a fresh gameplay fixture"
    assert not (work / "spawn").exists(), "Gameplay must start with an empty world"
    data = work / "plugins/PlotMarkers"
    original = {f.name: sha(f) for f in data.iterdir() if f.is_file()}
    results = SERVERS / ("verification-" + RELEASE["releaseBuild"]) / ("players-" + str(time.time_ns()))
    results.mkdir(parents=True)
    session = Session(work, args.paper_build, results)
    if args.merged_delete:
        session.exercise_delete(args.merged_delete)
    elif args.claims:
        session.exercise_claims(args.browser)
    else:
        session.exercise(args.browser)
    assert original == {f.name: sha(f) for f in data.iterdir() if f.is_file()}
    result = {"build": args.paper_build, "sha256": sha(work / "plugins" / ARTIFACT), "checks": session.checks}
    (results / "summary.json").write_text(json.dumps(result, indent=2) + "\n")


if __name__ == "__main__":
    main()
