#!/usr/bin/env python3
"""Exercise the disposable populated fixture described in docs/testing.md."""

import argparse
from contextlib import closing
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import socket
import sqlite3
import subprocess
import time
import urllib.error
import urllib.request


ROOT = Path(__file__).resolve().parents[1]
ERRORS = re.compile(
    r"(?:/|\s)ERROR\]|UnsupportedClassVersionError|NoSuchMethodError|"
    r"NoClassDefFoundError|ClassNotFoundException|Error occurred while (?:enabling|disabling)|"
    r"generated an exception|PLOT AREA CANNOT BE NULL|Incorrect argument for command"
)


def properties(path):
    return dict(line.split("=", 1) for line in path.read_text().splitlines()
                if line and not line.startswith("#") and "=" in line)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def database_digest(path):
    # Read the fixture's actual schema. Never open the original server's database.
    with closing(sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)) as database:
        tables = database.execute("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name").fetchall()
        content = []
        for (table,) in tables:
            quoted = '"' + table.replace('"', '""') + '"'
            rows = sorted(repr(row) for row in database.execute("SELECT * FROM " + quoted))
            content.append((table, rows))
    return digest(json.dumps(content).encode())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", nargs="?", default="servers/Paper-26.3-stable-034")
    parser.add_argument("--java-home", help="Explicit installed Oracle JDK 27 home (otherwise use the shared JDK resolver)")
    parser.add_argument("--runs", type=int, default=2)
    parser.add_argument("--failure-paths", action="store_true", help="Test missing icon and unmatched map on the first run")
    parser.add_argument("--without-multiverse", action="store_true",
                        help="Expect Multiverse-Core absent in a fixture that loads the plot world separately")
    args = parser.parse_args()
    environment = os.environ.copy()
    if args.java_home is not None:
        environment["PLOTMARKERS_TEST_JAVA_HOME"] = args.java_home
    try:
        java_home = subprocess.check_output(
            ["/bin/sh", "-c", 'set -eu; . "$1"; plotmarkers_select_test_java; printf "%s\\n" "$PLOTMARKERS_TEST_JAVA_HOME"',
             "plotmarkers-java", str(ROOT / "scripts/java-env.sh")],
            cwd=ROOT, env=environment, text=True).strip()
    except subprocess.CalledProcessError:
        parser.error("An installed Oracle JDK 27 is required; see the JDK selection error above")
    environment["PLOTMARKERS_TEST_JAVA_HOME"] = environment["JAVA_HOME"] = java_home
    environment["PATH"] = str(Path(java_home) / "bin") + os.pathsep + environment.get("PATH", "")
    runtime = subprocess.check_output([str(Path(java_home) / "bin/java"), "-XshowSettings:properties", "-version"],
                                      env=environment, stderr=subprocess.STDOUT, text=True)
    runtime_properties = dict(re.findall(r"^\s*(java\.(?:home|version|vendor|specification\.version))\s*=\s*(.+)$",
                                         runtime, re.M))
    if (runtime_properties.get("java.specification.version") != "27"
            or runtime_properties.get("java.vendor") != "Oracle Corporation"
            or Path(runtime_properties.get("java.home", "")).resolve() != Path(java_home).resolve()):
        parser.error("The selected runtime must be the validated Oracle JDK 27 installation")
    fixture = (ROOT / args.directory).resolve()
    if not fixture.is_relative_to(ROOT / "servers") or fixture == ROOT / "servers":
        parser.error("Use a disposable directory under this repository's ignored servers directory")
    if fixture.name in {"Paper-26.2", "Paper-26.3", "Paper-26.3-stable", "jdk-refresh-031"}:
        parser.error("The historical rollback fixtures must remain untouched")
    if args.runs < 1:
        parser.error("--runs must be positive")
    for path in fixture.rglob("*"):
        if path.is_symlink():
            parser.error("Fixture must not contain symlinks: " + str(path))

    release = properties(ROOT / "gradle.properties")
    assert release["paperTarget"] == "26.3" and release["paperChannel"] == "stable"
    api = f"26.3.build.{release['paperApiBuild']}-stable"
    artifact = (f"{release['artifactPrefix']}-{release['pluginId']}-v{release['pluginVersion']}-"
                f"{release['releaseBuild']}-j{release['javaTarget']}-26.3.jar")
    installed = fixture / "plugins" / artifact
    assert installed.read_bytes() == (ROOT / "build/libs" / artifact).read_bytes(), "Installed artifact differs"
    assert len(list((fixture / "plugins").glob("*PlotMarkers*.jar"))) == 1
    server = properties(fixture / "server.properties")
    assert server["server-ip"] == "127.0.0.1"
    assert server["enable-query"] == server["enable-rcon"] == "false"
    webconfig = (fixture / "plugins/BlueMap/webserver.conf").read_text()
    assert re.search(r'^ip:\s*"127\.0\.0\.1"\s*$', webconfig, re.M)
    webport = int(re.search(r"^port:\s*(\d+)", webconfig, re.M)[1])
    ports = [int(server[key]) for key in ["server-port", "query.port", "rcon.port"]] + [webport]
    base_url = f"http://127.0.0.1:{webport}/"
    config = fixture / "plugins/PlotMarkers/config.yml"
    original_config = config.read_bytes()
    database = fixture / "plugins/PlotSquared/storage.db"
    original_database = database_digest(database)
    original_icons = {p.name: digest(p.read_bytes()) for p in config.parent.glob("*.png")}
    results = ROOT / "servers" / f"verification-{release['releaseBuild']}" / str(time.time_ns())
    results.mkdir(parents=True)
    first_marker_digest = None
    summaries = []

    for run in range(args.runs):
        for port in ports:
            for protocol in [socket.SOCK_STREAM, socket.SOCK_DGRAM]:
                with socket.socket(socket.AF_INET, protocol) as sock:
                    sock.bind(("127.0.0.1", port))
        run_dir = results / f"run-{run + 1}"
        run_dir.mkdir()
        log = run_dir / "console.log"
        def read_log():
            return log.read_text(errors="replace")

        def wait_for(predicate, description, timeout=180):
            deadline = time.monotonic() + timeout
            while time.monotonic() < deadline:
                text = read_log()
                assert not ERRORS.search(text), "Server error; see " + str(log)
                if predicate(text):
                    print("PASS:", description, flush=True)
                    return text
                assert process.poll() is None, "Server exited before " + description
                time.sleep(0.5)
            raise AssertionError("Timed out waiting for " + description + "; see " + str(log))

        def send(command):
            process.stdin.write(command + "\n")
            process.stdin.flush()

        def markers():
            # BlueMap serves live markers from memory even when file exports are
            # disabled. Query the running server after its fresh creation logs.
            data = None

            def populated_response(_):
                nonlocal data
                try:
                    with urllib.request.urlopen(base_url + "maps/builders/live/markers.json", timeout=10) as response:
                        data = json.load(response)
                except (urllib.error.URLError, TimeoutError, json.JSONDecodeError):
                    return False
                return {key: len(value["markers"]) for key, value in data.items()} == {
                    "poimarkers": 361, "shapemarkers": 114}

            wait_for(populated_response, "live HTTP response contains both populated marker sets")
            return data, digest(json.dumps(data, sort_keys=True, allow_nan=False).encode())

        def check_quit_handlers():
            start = len(read_log())
            send("paper dumplisteners org.bukkit.event.player.PlayerQuitEvent")
            sample = wait_for(lambda text: "Total listeners:" in text[start:], "Paper quit listener dump")[start:]
            handlers = re.findall(r"PlotMarkers \(com\.bobcat00\.plotmarkers\.(PoiMarkers|ShapeMarkers)\)", sample)
            assert sorted(handlers) == ["PoiMarkers", "ShapeMarkers"], (
                f"Expected one quit listener per marker type, found {handlers}; see {log}"
            )

        def reload_map():
            before = read_log()
            pois = before.count("Created 361 POI markers for builders.")
            shapes = before.count("Created 114 shape markers for builders.")
            reloads = before.count("BlueMap reloaded!")
            send("bluemap reload")
            wait_for(lambda text: text.count("Created 361 POI markers for builders.") > pois
                     and text.count("Created 114 shape markers for builders.") > shapes
                     and text.count("BlueMap reloaded!") > reloads, "reload completes and recreates markers")
            _, current_digest = markers()
            assert current_digest == first_marker_digest, "Marker content changed after reload"
            check_quit_handlers()

        print("Starting isolated Paper run", run + 1, "log:", log, flush=True)
        with log.open("w") as output:
            process = subprocess.Popen([str(ROOT / "scripts/start-test-server.sh"), str(fixture)],
                                       cwd=ROOT, env=environment, stdin=subprocess.PIPE,
                                       stdout=output, stderr=subprocess.STDOUT, text=True)
            try:
                wait_for(lambda text: "Done (" in text and "Created 361 POI markers for builders." in text
                         and "Created 114 shape markers for builders." in text, "startup and populated marker sets")
                commands = ["version", "plugins", "version BlueMap", "version PlotSquared", "version WorldEdit",
                            "version PlotMarkers", "plotmarkers", "plotmarkers info", "plotmarkers version",
                            "plotmarkers status", "plotmarkers debug", "plotmarkers invalid",
                            "plotmarkers info extra"]
                if not args.without_multiverse:
                    commands.extend(["version Multiverse-Core", "mv info minecraft:builders"])
                for command in commands:
                    send(command)
                required = [f"PlotMarkers v{release['pluginVersion']} build {release['releaseBuild']}",
                            "Artifact: " + artifact, "Compiled Paper API: io.papermc.paper:paper-api:" + api,
                            "Paper channel: STABLE", "Java target: 25; runtime:", "Status: enabled",
                            "Docs: https://docs.1moreblock.com/player-guides/custom-server-plugins/plotmarkers/",
                            "Configured worlds: 1", "BlueMap: enabled; PlotSquared: enabled; Multiverse-Core: "
                            + ("not enabled" if args.without_multiverse else "enabled")]
                if not args.without_multiverse:
                    required.extend(["World Name: builders", "Generator: PlotSquared"])
                wait_for(lambda text: all(item in text for item in required)
                         and text.count("Usage: /plotmarkers [info|version|status|debug]") == 2,
                         "diagnostics, integrations and invalid arguments")
                check_quit_handlers()
                data, marker_digest = markers()
                (run_dir / "markers.json").write_text(json.dumps(data, indent=2) + "\n")
                if first_marker_digest is None:
                    first_marker_digest = marker_digest
                assert marker_digest == first_marker_digest, "Markers changed after restart"
                for marker in data["poimarkers"]["markers"].values():
                    if "icon" in marker:
                        icon_url = marker["icon"]
                        assert icon_url.startswith("maps/builders/assets/")
                        icon_name = icon_url.rsplit("/", 1)[-1]
                        with urllib.request.urlopen(base_url + icon_url, timeout=10) as response:
                            assert digest(response.read()) == original_icons[icon_name], "Custom icon content changed"
                        break
                else:
                    raise AssertionError("The populated fixture must exercise custom icons")
                print("PASS: 361 POIs, 114 shapes, identical custom icon bytes", flush=True)
                reload_map()
                reload_map()
                if args.failure_paths and run == 0:
                    icon = config.parent / icon_name
                    icon_bytes = icon.read_bytes()
                    try:
                        icon.unlink()
                        reload_map()
                        assert "IOException copying " + icon_name in read_log()
                    finally:
                        icon.write_bytes(icon_bytes)
                    config.write_bytes(original_config + b"\n  plotmarkers_missing_map: {}\n")
                    try:
                        reload_map()
                        assert "No BlueMap definition for world plotmarkers_missing_map." in read_log()
                    finally:
                        config.write_bytes(original_config)
                    reload_map()
                    print("PASS: missing icon and unmatched map warn; existing markers survive recovery", flush=True)
            finally:
                if process.poll() is None:
                    send("stop")
                    try:
                        process.wait(timeout=60)
                    except subprocess.TimeoutExpired:
                        process.terminate()
                        process.wait(timeout=15)
                        raise AssertionError("Clean shutdown timed out: " + str(log))

        text = read_log()
        assert process.returncode == 0, process.returncode
        assert not ERRORS.search(text), "Server error; see " + str(log)
        if args.without_multiverse:
            assert "Loading server plugin Multiverse-Core" not in text, "Multiverse-Core was installed"
        for expected in [f"Paper version 26.3-{release['paperApiBuild']}",
                         f"[PlotMarkers] Disabling PlotMarkers v{release['pluginVersion']}",
                         "[BlueMap] Saved and stopped!", "All RegionFile I/O tasks to complete"]:
            assert expected in text, expected
        for world in ["overworld", "the_nether", "the_end", "builders"]:
            assert f"Halted I/O scheduler for world 'minecraft:{world}'" in text, world + " did not save"
        assert config.read_bytes() == original_config, "Existing plugin configuration changed"
        assert database_digest(database) == original_database, "PlotSquared stored data changed"
        assert {p.name: digest(p.read_bytes()) for p in config.parent.glob("*.png")} == original_icons
        summaries.append({"run": run + 1, "exit": process.returncode, "marker_sha256": marker_digest,
                          "warnings": [line for line in text.splitlines() if "WARN" in line]})
        shutil.copy2(fixture / "logs/latest.log", run_dir / "paper.log")
        print("PASS: clean shutdown, four dimensions saved, config/icons/database preserved", flush=True)

    summary = {"paper": "26.3-" + release["paperApiBuild"], "api": api, "channel": "STABLE",
               "java": runtime.strip(), "java_home": java_home,
               "java_version": runtime_properties["java.version"], "java_vendor": runtime_properties["java.vendor"],
               "artifact": artifact, "artifact_sha256": digest(installed.read_bytes()),
               "poi_markers": 361, "shape_markers": 114, "runs": summaries,
               "multiverse_expected": not args.without_multiverse,
               "failure_paths": args.failure_paths, "database_sha256": original_database}
    (results / "summary.json").write_text(json.dumps(summary, indent=2) + "\n")
    print("PASS: all checks. Evidence:", results, flush=True)


if __name__ == "__main__":
    main()
