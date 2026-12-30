#!/usr/bin/env python3
"""Check PlotMarkers against the pinned local provider mix. Report offline gaps separately."""

import argparse
from contextlib import closing
import json
import os
import re
import runpy
import sqlite3
import subprocess
import time

from bedrock_probe import probe, request, settings
from fixture import ARTIFACT, BUILDS, MIX_MODES, RELEASE, ROOT, SERVERS, prefix, sha, verify
from scale_data import CACHED, PREFIXED, identity, owner_name

gameplay = runpy.run_path(str(ROOT / "scripts/gameplay-test.py"))
markers = runpy.run_path(str(ROOT / "scripts/verify-markers.py"))
# Retain known third-party diagnostics in the results. Any other error is a failure.
DIAGNOSTICS = {
    "PlaceholderAPI offline hash list": "[PlaceholderAPI] Failed to download anti malware hash check list",
    "HeadDatabase offline catalogue": "[HeadDatabase] Async task for HeadDatabase v4.24.0 generated an exception",
    "UltimateFireworks offline update": "Couldn't check for updates. [api.spigotmc.org",
    "Multiverse void world spawn": "[Multiverse-Core] Safe spawn NOT found!!!",
    "BentoBox empty blueprint directory": "[BentoBox] No blueprint bundles found! Creating a default one.",
}
BRIDGE_ERROR = "[Geyser-Spigot] Unable to set up encryption!"


def seed(work):
    """Use a prefixed owner alongside a same-spelling Java owner in the synthetic world."""
    plots = work / "plugins/PlotSquared"
    assert not (work / "logs").exists() and len(markers["records"](work)[0]) == 361
    with closing(sqlite3.connect(plots / "storage.db")) as db, db:
        assert db.execute("UPDATE plot SET owner=? WHERE owner=?", (PREFIXED, identity(CACHED))).rowcount > 0
    with closing(sqlite3.connect(plots / "user_cache.db")) as db, db:
        assert db.execute("UPDATE usercache SET uuid=?, username=? WHERE uuid=? AND username=?",
                          (PREFIXED, "." + owner_name(0), identity(CACHED), owner_name(CACHED))).rowcount == 1
    return markers["records"](work)


def offline_check(work, results):
    """Use the exact fixture JARs, including Netty installed by the verified Paper launch."""
    jars = [work / "plugins" / name for name in ("floodgate-spigot.jar", "Geyser-Spigot.jar")]
    for package in ("io/netty", "org/slf4j", "it/unimi", "com/google/guava"):
        jars.extend(sorted((work / "libraries" / package).rglob("*.jar")))
    assert all(jar.resolve() == jar for jar in jars)
    cp = os.pathsep.join(map(str, jars))
    test = subprocess.run(["/bin/sh", "-ec", """
        . ./scripts/java-env.sh
        plotmarkers_build_environment "$PWD"
        "$PLOTMARKERS_BUILD_JAVA_HOME/bin/javac" --release 25 -proc:none -cp "$1" -d "$2" scripts/BedrockCheck.java
        "$PLOTMARKERS_TEST_JAVA_HOME/bin/java" -ea -Djava.awt.headless=true -Djdk.net.hosts.file="$PWD/scripts/fixture.hosts" \
            -cp "$2:$1" BedrockCheck "$3" "$4" "$5"
        """, "bedrock-check", cp, results, PREFIXED, identity(0), request()[4:].hex()],
        cwd=ROOT, timeout=60, capture_output=True, text=True)
    (results / "codec.log").write_text(test.stdout + test.stderr)
    test.check_returncode()
    payload = b"\x8f\x01" + bytes.fromhex(re.search(r"^SETTINGS ([0-9a-f]+)$", test.stdout, re.M)[1])
    negotiated = settings(bytes([0xfe, len(payload)]) + payload)
    print("PASS offline Floodgate ID classification and Geyser codec", negotiated, flush=True)
    return negotiated


class Mix(gameplay["Session"]):
    def has_error(self, text):
        # Let the mix finish starting to collect the complete provider report.
        return re.search(r"(?m)^(?:.* ERROR\].*PlotMarkers|.*Error occurred while \w+ PlotMarkers|"
                         r".*PlotMarkers.*generated an exception)", text)

    def capture(self, private=False):
        def ready():
            data = self.layers()
            if not data:
                return None
            layers = {key: data[key] for key in ("poimarkers", "shapemarkers")}
            pins = layers["poimarkers"]["markers"]
            if not pins or any(("Owner:" in m["detail"]) == private for m in pins.values()):
                return None
            return layers
        return self.wait(ready, "both private layers" if private else "both public layers")

    def bridge(self):
        try:
            settings = probe(28900 + int(self.build))
        except (ConnectionRefusedError, TimeoutError) as error:
            if BRIDGE_ERROR not in self.log():
                raise
            print("BLOCKED Geyser offline startup and Bedrock discovery", flush=True)
            return {"pre_login": "blocked", "reason": type(error).__name__}
        print("PASS Bedrock pre-login only", settings, flush=True)
        return {"pre_login": "negotiated", **settings}

    def exercise(self, records):
        with self.run("mix"):
            log = self.log()
            assert "Verified outbound denial." in log
            assert "[floodgate] Enabling floodgate" in log and "Enabling Geyser-Spigot" in log
            assert "[Vault][Economy] CMI Economy hooked." in log
            assert f"Votifier enabled on socket /127.0.0.1:{29200 + int(self.build)}" in log
            assert "Enabling DiscordSRV " not in log
            count = len(list((self.work / "plugins").glob("*.jar")))
            assert f"Initialized {count} plugins" in log
            addons = len(list((self.work / "plugins/BentoBox/addons").glob("*.jar")))
            assert addons == 16
            self.command("plugins", f"Server Plugins ({count + addons})")
            self.command("plotmarkers status", "Markers: ready")
            self.command("plotmarkers refresh builders", "Refresh complete. Scanned 361 cells")
            data = self.capture()
            markers["audit"](data, *records)
            labels = {m["label"] for m in data["poimarkers"]["markers"].values()}
            assert {owner_name(0), "." + owner_name(0)} <= labels
            assert PREFIXED not in json.dumps(data)
            bedrock = self.bridge()
            config = self.work / "plugins/PlotMarkers/config.yml"
            original = config.read_bytes()
            try:
                config.write_bytes(original + b"""
    one-pin-per-merge: true
    show-owner-name: false
    show-first-played: false
    show-last-seen: false
""")
                self.command("plotmarkers reload", "Reload complete.")
                markers["audit_private"](self.capture(private=True), records[0])
            finally:
                config.write_bytes(original)
            self.command("plotmarkers reload", "Reload complete.")
            restored = self.capture()
            markers["audit"](restored, *records)
            assert data == restored
            disabled = re.findall(r"\] Disabling (\S+) v", self.log())
            assert set(disabled) <= {"HeadDatabase"}, disabled
            if disabled:
                assert "[HeadDatabase] Could not download database" in self.log()
        markers["audit"](restored, *markers["records"](self.work))
        codec = offline_check(self.work, self.results)
        diagnostics, unexpected = [], []
        for line in self.log().splitlines():
            if gameplay["ERROR"].search(line):
                reason = next((name for name, message in DIAGNOSTICS.items() if message in line), None)
                if reason:
                    diagnostics.append(reason)
                else:
                    unexpected.append(line)
        result = {"build": self.build, "sha256": sha(self.work / "plugins" / ARTIFACT),
                  "fixture": self.work.name, "top_level": count, "addons": addons, "disabled_before_stop": disabled,
                  "diagnostics": diagnostics, "unexpected_errors": len(unexpected), "bedrock": bedrock,
                  "offline_codec": codec, "authenticated_login": "untested", "checks": self.checks}
        (self.results / "summary.json").write_text(json.dumps(result, indent=2) + "\n")
        print(result, flush=True)
        assert not unexpected, f"Unexpected errors, inspect {self.path}"
        print("PASS PlotMarkers marker checks. Review provider limitations above.", flush=True)


def main():
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--paper-build", choices=BUILDS, required=True)
    parser.add_argument("--suffix", default="")
    parser.add_argument("--mode", choices=MIX_MODES, default="mix")
    args = parser.parse_args()
    build = args.paper_build
    work = SERVERS / (prefix(build) + "-" + args.mode + ("-" + args.suffix if args.suffix else ""))
    verify(work, build, args.mode)
    results = SERVERS / ("verification-" + RELEASE["releaseBuild"]) / f"{args.mode}-{build}-{time.time_ns()}"
    results.mkdir(parents=True)
    Mix(work, build, results).exercise(seed(work))


if __name__ == "__main__":
    main()
