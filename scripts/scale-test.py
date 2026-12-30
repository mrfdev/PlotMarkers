#!/usr/bin/env python3
"""Measure a fresh synthetic 4096-cell fixture on the real Paper main loop."""
import argparse
import hashlib
import json
import os
import re
import runpy
import shutil
import subprocess
import sys
import time

from fixture import ARTIFACT, BUILDS, ROOT, SERVERS, prefix, sha, verify

game = runpy.run_path(str(ROOT / "scripts/gameplay-test.py"))
markers = runpy.run_path(str(ROOT / "scripts/verify-markers.py"))
OWNER = game["OWNER"]
UUID_TEXT = re.compile(r"[0-9a-f]{8}(?:-?[0-9a-f]{4}){3}-?[0-9a-f]{12}", re.I)
PRIVATE = b"""
    one-pin-per-merge: true
    show-owner-name: false
    show-first-played: false
    show-last-seen: false
"""


def digest(data):
    return hashlib.sha256(json.dumps(data, sort_keys=True, allow_nan=False).encode()).hexdigest()


class Benchmark(game["Session"]):
    def measure(self, phase, command=None, completion=None, player=None):
        # Give each operation a separate 100-tick window. Cold includes server startup.
        if command or player:
            time.sleep(5.2)
        start = len(self.log())
        started = time.monotonic()
        if command:
            self.command(command)
        if player:
            # Merge only after Paper has acknowledged the ongoing staged refresh.
            before = len(player.messages)
            if completion == "Refresh complete.":
                while "Refreshing builders" not in self.log()[start:]:
                    assert time.monotonic() - started < 5
                    time.sleep(.005)
                action, reply = "plot merge west false", b"merged"
            else:
                action, reply = "plot delete", b"has been deleted"
            player.command(action)

        while True:
            # Only accept a queue sample requested after the client acknowledgement.
            replied = not player or any(reply in message for message in player.messages[before:])
            offset = len(self.log())
            self.command("plotmarkers status")
            time.sleep(.055)
            log = self.log()[start:]
            assert self.process.poll() is None and not game["ERROR"].search(log)
            assert time.monotonic() - started < 60, (phase, self.path)
            if not replied or (completion and completion not in log):
                continue
            latest = log[max(offset - start, log.rfind(completion or "Markers: ready")):]
            if "Pending: 0," in latest:
                break

        elapsed = round((time.monotonic() - started) * 1000)
        self.command("tick query\nmspt", "◴")
        log = self.log()[start:]
        tick = re.search(r"P50: ([\d.]+)ms P95: ([\d.]+)ms P99: ([\d.]+)ms. Sample: 100", log)
        mspt = re.search(r"◴ ([\d.]+)/[\d.]+/([\d.]+)", log)
        assert tick and mspt, self.path
        rss = subprocess.check_output(["ps", "-o", "rss=", "-p", str(self.process.pid)], text=True)
        if completion:
            timing = re.search(re.escape(completion) + r".*? in (\d+) ms", log)
            assert timing
            elapsed = int(timing[1])
        elif not command and not player:
            elapsed = int(re.search(r"initial build: (\d+) ms", log)[1])
        pending = [int(n) for n in re.findall(r"Pending: (\d+)", log)]
        assert pending[-1] == 0
        record = dict(ms=elapsed, p50=float(tick[1]), p95=float(tick[2]), p99=float(tick[3]),
                      avg=float(mspt[1]), maximum=float(mspt[2]), rss_mib=round(int(rss) / 1024, 1),
                      queue_sample_max=max(pending), queue_samples=len(pending))
        if completion == "Refresh complete.":
            assert f"Refresh complete. Scanned {4098 if player else 4096} cells" in log
            progress = [int(n) for n in re.findall(r"Refresh progress: (\d+)", log)]
            record["scanned_samples"] = progress
            if player:
                assert re.search(r"issued server command: /plot merge west false", log.split(completion)[0])
        print(phase, record, flush=True)
        return record

    def snapshot(self, pins, shapes):
        def read():
            data = self.layers()
            if data and len(data["poimarkers"]["markers"]) == pins and len(data["shapemarkers"]["markers"]) == shapes:
                return data
        return self.wait(read, f"{pins} pins and {shapes} shapes", 30)

    def refresh_series(self, source):
        # Keep server startup and first-use costs out of the steady-state median.
        timings = []
        with self.run("refresh-series"):
            original = self.snapshot(4096, 3019)
            markers["audit"](original, *source)
            for _ in range(14):
                start = len(self.log())
                self.command("plotmarkers refresh builders", "Refresh complete.")
                response = self.log()[start:]
                timing = re.search(r"Refresh complete\. Scanned 4096 cells across 1 world\(s\) in (\d+) ms", response)
                assert timing, self.path
                timings.append(int(timing[1]))
            assert self.snapshot(4096, 3019) == original
        assert markers["records"](self.work, sizes=(4096,))[0] == source[0]
        record = dict(artifact=ARTIFACT, sha256=sha(self.work / "plugins" / ARTIFACT), paper=self.build,
                      public=digest(original), warmup_ms=timings[:3], refresh_ms=timings[3:])
        (self.results / "refreshes.json").write_text(json.dumps(record, indent=2) + "\n")
        print("PASS refresh series", record, flush=True)

    def exercise(self, source):
        cells = source[0]
        groups = list(markers["groups"](cells))
        count = len(groups)
        assert (len(cells), count, max(map(len, groups))) == (4096, 3019, 1024)
        config = self.work / "plugins/PlotMarkers/config.yml"
        original = config.read_bytes()
        samples = {}
        start = time.monotonic()
        with self.run("scale"):
            boot = round((time.monotonic() - start) * 1000)
            samples["cold"] = self.measure("cold")
            public = self.snapshot(4096, count)
            markers["audit"](public, *source)
            assert not UUID_TEXT.search(json.dumps(public))
            for phase, command, completion in (
                    ("warm", "plotmarkers refresh builders", "Refresh complete."),
                    ("reload", "plotmarkers reload", "Reload complete.")):
                samples[phase] = self.measure(phase, command, completion)
                assert self.snapshot(4096, count) == public
            try:
                config.write_bytes(original + PRIVATE)
                samples["private"] = self.measure("private", "plotmarkers reload", "Reload complete.")
                private = self.snapshot(count + 38, count)
                markers["audit_private"](private, cells)
                for key, shape in private["shapemarkers"]["markers"].items():
                    other = public["shapemarkers"]["markers"][key]
                    assert all(shape[k] == other[k] for k in ("shape", "holes", "shapeY"))
                text = json.dumps(private)
                assert not UUID_TEXT.search(text)
                assert not re.search(r"ScaleUser|Owner:|First played|Last seen", text, re.I)
            finally:
                config.write_bytes(original)
            self.command("plotmarkers reload", "Reload complete.")
            assert self.snapshot(4096, count) == public
            player = self.join(OWNER)
            self.command("op " + OWNER, "operator")
            self.command("gamemode creative " + OWNER)
            for x in (50, 155):
                self.move(player, x)
                self.claim(player)
            self.move(player, 155)
            self.snapshot(4098, count + 2)
            samples["concurrent"] = self.measure("concurrent", "plotmarkers refresh builders",
                                                 "Refresh complete.", player)
            changed = self.snapshot(4098, count + 1)
            for layer, extra in (("poimarkers", [":1:1", ":2:1"]), ("shapemarkers", ["shape::1:1:0"])):
                for key in extra:
                    assert changed[layer]["markers"].pop(key)["label"] == OWNER
            assert changed == public
            samples["delete"] = self.measure("delete", player=player)
            assert self.snapshot(4096, count) == public, "Merged deletion changed unrelated markers"
        assert markers["records"](self.work, sizes=(4096,))[0] == cells
        result = dict(artifact=ARTIFACT, sha256=sha(self.work / "plugins" / ARTIFACT), paper=self.build,
                      boot_to_markers_ms=boot, phases=samples, public=digest(public), private=digest(private))
        (self.results / "metrics.json").write_text(json.dumps(result, indent=2) + "\n")
        print("PASS scale", self.results, flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--paper-build", choices=BUILDS, required=True)
    parser.add_argument("--suffix", default="scale")
    parser.add_argument("--refresh-series", action="store_true", help="Run 3 warmups and 11 scoped refreshes only")
    args = parser.parse_args()
    os.umask(0o077)
    assert re.fullmatch("scale[a-z0-9-]*", args.suffix)
    assert shutil.disk_usage(SERVERS).free > 26 * 1024**3, "Reserve 25 GiB plus fixture headroom"
    work = SERVERS / (prefix(args.paper_build) + "-gameplay-" + args.suffix)
    assert work.resolve() == work and not (work / "logs").exists(), "Use a fresh scale fixture"
    verify(work, args.paper_build, "gameplay")
    subprocess.run([sys.executable, "-B", str(ROOT / "scripts/scale_data.py"), str(work), "--profile", "scale"],
                   check=True)
    source = markers["records"](work, sizes=(4096,))
    results = SERVERS / "scale-results" / work.name
    results.mkdir(parents=True)
    benchmark = Benchmark(work, args.paper_build, results)
    if args.refresh_series:
        benchmark.refresh_series(source)
    else:
        benchmark.exercise(source)


if __name__ == "__main__":
    main()
