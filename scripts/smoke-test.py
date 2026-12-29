#!/usr/bin/env python3
"""Exercise the disposable populated fixture described in docs/testing.md."""

import argparse
import copy
from contextlib import closing
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import sqlite3
import subprocess
import time
import urllib.error
import urllib.request


from fixture import ARTIFACT, BUILDS, RELEASE, ROOT, WORLD_EDIT, prefix, verify

if not __debug__:
    raise SystemExit("Assertions are required for verification")
ERRORS = re.compile(
    r"(?:/|\s)ERROR\]|UnsupportedClassVersionError|NoSuchMethodError|"
    r"NoClassDefFoundError|ClassNotFoundException|Error occurred while (?:enabling|disabling)|"
    r"generated an exception|PLOT AREA CANNOT BE NULL|Incorrect argument for command"
)


PROVIDER_ENABLE = re.compile(r"Enabling (BlueMap|PlotSquared|WorldEdit|Multiverse-Core) v(\S+)")
PAPER_RUNTIME = re.compile(r"Paper version (\S+) .*?\(Implementing API version (\S+)\)")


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


def player_files(fixture):
    players = fixture / "spawn/players"
    return {f.relative_to(players): digest(f.read_bytes()) for f in players.rglob("*") if f.is_file()}


def check_paper_config(fixture, paper_target):
    global_config = (fixture / "config/paper-global.yml").read_text()
    unsupported = re.search(r"^unsupported-settings:\n(.*?)(?=^\S|\Z)", global_config, re.M | re.S)
    assert unsupported, "Missing Paper unsupported-settings section"
    settings = unsupported[1]
    for key in ("allow-headless-pistons", "allow-permanent-block-break-exploits", "allow-piston-duplication",
                "allow-unsafe-end-portal-teleportation", "skip-tripwire-hook-placement-validation"):
        assert re.search(rf"^  {key}: false$", settings, re.M), f"Unsafe or missing Paper setting: {key}"
    sanitizer = re.search(r"^  oversized-item-component-sanitizer:\n((?:    .*\n)+)", settings, re.M)
    assert sanitizer and re.search(r"^    dont-sanitize: \[\]$", sanitizer[1], re.M), (
        "Paper has oversized-item sanitizer exclusions"
    )
    assert paper_target == "26.4.1"
    world_config = (fixture / "config/paper-world-defaults.yml").read_text()
    assert re.search(r"^_version: 32$", global_config, re.M), "Expected global configuration schema 32"
    assert re.search(r"^_version: 33$", world_config, re.M), "Expected world configuration schema 33"
    print("PASS: Paper configuration schema and safe exploit-protection settings", flush=True)


def comparable(data, legacy=False):
    """Compare user-visible marker data independently of internal IDs or polygon winding."""
    def polygon(points):
        pairs = [(point["x"], point["z"]) for point in points]
        if pairs[0] == pairs[-1]:
            pairs.pop()
        return min(tuple(seq[i:] + seq[:i]) for seq in (pairs, pairs[::-1]) for i in range(len(seq)))

    result = {}
    for key, layer in data.items():
        labels = []
        for marker in layer["markers"].values():
            item = marker.copy()
            # Compare legacy geometry and styling separately from the changed popup format.
            if legacy:
                item.pop("label")
                item.pop("detail")
            if "shape" in item:
                item["shape"] = polygon(item["shape"])
                item["holes"] = sorted(polygon(hole) for hole in item["holes"])
            labels.append(json.dumps(item, sort_keys=True))
        result[key] = {**layer, "markers": sorted(labels)}
    return result


def main():
    os.umask(0o077)
    release = RELEASE
    paper_target = release["paperTarget"]
    paper_channel = release["paperChannel"]
    compiled_api = f"{paper_target}.build.{release['paperApiBuild']}-{paper_channel}"
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", nargs="?")
    parser.add_argument("--paper-build", choices=BUILDS, default=BUILDS[1])
    parser.add_argument("--counts", type=int, nargs=2, default=(361, 114), metavar=("POIS", "SHAPES"))
    parser.add_argument("--baseline", type=Path, help="Local previous markers.json for content and geometry comparison")
    parser.add_argument("--java-home", help="Explicit installed Oracle JDK 27 home (otherwise use the shared JDK resolver)")
    parser.add_argument("--runs", type=int, default=2)
    parser.add_argument("--failure-paths", action="store_true", help="Test failed icon, map and YAML loads on the first run")
    parser.add_argument("--display-browser", action="store_true", help="Check crowded layers in a fresh desktop and mobile Chrome profile")
    parser.add_argument("--map-options", action="store_true", help="Exercise a second map ID, styles and map fallback")
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--coexistence", action="store_true", help="Also require standalone MapHide and BlueMapAddons")
    modes.add_argument("--without-multiverse", action="store_true",
                        help="Expect Multiverse-Core absent in a fixture that loads the plot world separately")
    args = parser.parse_args()
    if args.display_browser and not (args.map_options and args.without_multiverse):
        parser.error("--display-browser needs --map-options and --without-multiverse")
    paper_build = args.paper_build
    paper_version = f"{paper_target}-{paper_build}"
    api = f"{paper_target}.build.{paper_build}-{paper_channel}"
    n_pois, n_shapes = args.counts
    expected_providers = {"BlueMap": "5.31", "PlotSquared": "7.6.1-Premium",
                          "WorldEdit": WORLD_EDIT[paper_build][0], "Multiverse-Core": "5.9.0"}
    if args.without_multiverse:
        del expected_providers["Multiverse-Core"]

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
    mode = "no-multiverse" if args.without_multiverse else "coexistence" if args.coexistence else "populated"
    fixture = (ROOT / (args.directory or f"servers/{prefix(paper_build)}-{mode}")).resolve()
    verify(fixture, paper_build, mode)
    if args.runs < 1:
        parser.error("--runs must be positive")
    artifact = ARTIFACT
    installed = fixture / "plugins" / artifact
    webconfig = (fixture / "plugins/BlueMap/webserver.conf").read_text()
    webport = int(re.search(r"^port:\s*(\d+)", webconfig, re.M)[1])
    base_url = f"http://127.0.0.1:{webport}/"
    config = fixture / "plugins/PlotMarkers/config.yml"
    original_config = config.read_bytes()
    database = fixture / "plugins/PlotSquared/storage.db"
    original_database = database_digest(database)
    user_database = database.with_name("user_cache.db")
    original_users = database_digest(user_database)
    original_player_files = player_files(fixture)
    original_cache = (fixture / "usercache.json").read_bytes()
    original_icons = {p.name: digest(p.read_bytes()) for p in config.parent.glob("*.png")}
    results = ROOT / "servers" / f"verification-{release['releaseBuild']}" / str(time.time_ns())
    results.mkdir(parents=True)
    first_marker_digest = None
    summaries = []

    for run in range(args.runs):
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

        def markers(map_id="builders", *, width=None):
            # BlueMap serves live markers from memory even when file exports are
            # disabled. Query the running server after its fresh creation logs.
            data = None

            def populated_response(_):
                nonlocal data
                try:
                    with urllib.request.urlopen(base_url + f"maps/{map_id}/live/markers.json", timeout=10) as response:
                        data = json.load(response)
                except (urllib.error.URLError, TimeoutError, json.JSONDecodeError):
                    return False
                if args.coexistence:
                    data = {key: data[key] for key in ("poimarkers", "shapemarkers") if key in data}
                return {key: len(value["markers"]) for key, value in data.items()} == {
                    "poimarkers": n_pois, "shapemarkers": n_shapes} and (
                        width is None or all(m["lineWidth"] == width for m in data["shapemarkers"]["markers"].values()))

            description = "live HTTP response contains both populated marker sets"
            if width is not None:
                description += f" with line width {width}"
            wait_for(populated_response, description)
            return data, digest(json.dumps(data, sort_keys=True, allow_nan=False).encode())

        def check_quit_handlers():
            start = len(read_log())
            send("paper dumplisteners org.bukkit.event.player.PlayerQuitEvent")
            sample = wait_for(lambda text: "Total listeners:" in text[start:], "Paper quit listener dump")[start:]
            handlers = re.findall(r"PlotMarkers \(com\.bobcat00\.plotmarkers\.([A-Za-z]+)\)", sample)
            assert handlers == ["Listeners"], (
                f"Expected one shared quit listener, found {handlers}; see {log}"
            )

        def reload_map(*, default_icon=False, map_id="builders", expected=None):
            before = read_log()
            pois = before.count(f"Created {n_pois} POI markers for builders.")
            shapes = before.count(f"Created {n_shapes} shape markers for builders.")
            reloads = before.count("BlueMap reloaded!")
            send("bluemap reload")
            wait_for(lambda text: text.count(f"Created {n_pois} POI markers for builders.") > pois
                     and text.count(f"Created {n_shapes} shape markers for builders.") > shapes
                     and text.count("BlueMap reloaded!") > reloads, "reload completes and recreates markers")
            current, current_digest = markers(map_id)
            if default_icon:
                assert all(icon_name not in v.get("icon", "") for v in current["poimarkers"]["markers"].values())
                assert current["shapemarkers"] == data["shapemarkers"]
            elif expected is not None:
                assert current == expected, "Unexpected map override content"
            else:
                assert current_digest == first_marker_digest, "Marker content changed after reload"
            check_quit_handlers()

        def diagnostic(command, *expected):
            before = len(read_log())
            send("plotmarkers " + command)
            wait_for(lambda text: all(item in text[before:] for item in expected), command + " / " + expected[0], 35)

        def check_admin_commands():
            # BlueMap can serve a cached response briefly. Wait for the new style, then
            # verify every marker independently of HTTP cache expiry and layer counts.
            diagnostic("worlds", "builders", "area", "private")
            diagnostic("mine", "Only players")
            diagnostic("here", "Only players")
            diagnostic("map", "No public plot maps")
            diagnostic("inspect 1;1", "Specify a world")
            diagnostic("inspect 1;1 missing", "No loaded plot world")
            diagnostic("inspect 1;1 builders unknown", "No matching plot area")
            diagnostic("inspect bad builders", "Usage: /plotmarkers inspect")
            diagnostic("inspect 1;1 builders", "Plot 1;1", "is claimed", "builders", "pin: present")
            diagnostic("refresh missing", "No active plot world")
            before = len(read_log())
            send("plotmarkers refresh builders\nplotmarkers refresh\nplotmarkers status")
            wait_for(lambda text: all(item in text[before:] for item in
                     ("Refreshing builders", "already in progress", "Refresh progress", "Refresh complete.")),
                     "scoped refresh, progress and overlap protection", 35)
            diagnostic("refresh", "Refreshing all", "Refresh complete.")
            assert markers()[1] == first_marker_digest
            initial = read_log().count("BlueMap reloaded!")
            asset = fixture / "bluemap/web/maps/builders/assets" / icon_name
            stamp = asset.stat().st_mtime_ns
            try:
                styled = original_config.replace(b"line-width: 5", b"line-width: 8")
                assert styled != original_config
                config.write_bytes(styled)
                diagnostic("check", "Check passed.", "builders -> builders")
                assert markers()[1] == first_marker_digest and config.read_bytes() == styled
                assert asset.stat().st_mtime_ns == stamp, "check published an asset"
                diagnostic("reload", "Reload complete.")
                replacement, replacement_digest = markers(width=8)
                assert all(shape["lineWidth"] == 8 for shape in replacement["shapemarkers"]["markers"].values())
                assert replacement_digest != first_marker_digest
                for candidate, reason in [
                        (b"worlds: [", "config.yml"),
                        (styled.replace(b"line-width: 8", b"line-width: -1"), "Invalid line-width"),
                        (styled.replace(b"bluemap-map-id: ''", b"bluemap-map-id: bad-id"), "Unknown BlueMap map ID"),
                        (styled.replace(icon_name.encode(), b"missing.png"), "Cannot copy custom icon"),
                        (styled + b"\n  stale: {bluemap-map-id: builders}\n", "No loaded PlotSquared area")]:
                    config.write_bytes(candidate)
                    diagnostic("check", "Check failed:", reason)
                    diagnostic("reload", "Reload failed:", reason)
                    assert config.read_bytes() == candidate
                    assert markers()[1] == replacement_digest, "A failed operation changed active layers"
                    diagnostic("status", "Markers: ready", "Last reload failed")
                diagnostic("refresh builders", "Refresh complete.")
                assert markers()[1] == replacement_digest, "Refresh read an unvalidated settings change"
                before = len(read_log())
                send("plotmarkers check\nplotmarkers reload")
                wait_for(lambda text: "already in progress" in text[before:] and "Check failed:" in text[before:],
                         "overlapping operations rejected", 25)
            finally:
                config.write_bytes(original_config)
            diagnostic("reload", "Reload complete.")
            diagnostic("status", "Markers: ready", "Pending: 0")
            assert markers(width=5)[1] == first_marker_digest
            assert read_log().count("BlueMap reloaded!") == initial
            check_quit_handlers()

        def check_display():
            # Compare the public HTTP responses, including the hidden layers and tooltip text.
            def snapshot(predicate, description):
                result = None

                def accepted(_):
                    nonlocal result
                    try:
                        with urllib.request.urlopen(base_url + "maps/builders/live/markers.json", timeout=5) as response:
                            result = json.load(response)
                    except (urllib.error.URLError, TimeoutError, json.JSONDecodeError):
                        return False
                    return isinstance(result, dict) and predicate(result)
                wait_for(accepted, description, 40)
                return result

            def apply(options):
                config.write_bytes(original_config + b"\n" + "".join(
                    f"    {key.replace('_', '-')}: {value}\n" for key, value in options.items()).encode())
                diagnostic("check", "Check passed.")
                diagnostic("reload", "Reload complete.")

            private = dict(show_owner_name="false", show_first_played="false", show_last_seen="false")
            try:
                apply(dict(**private, markers_title="Homes", outlines_title="Boundaries",
                           markers_default_hidden="true", markers_min_distance=30, markers_max_distance=800,
                           outlines_max_distance=1500))
                crowded = snapshot(lambda d: d.get("poimarkers", {}).get("label") == "Homes"
                                   and d.get("shapemarkers", {}).get("label") == "Boundaries",
                                   "custom layer titles")
                for name, count, hidden, near, far in [("poimarkers", n_pois, True, 30, 800),
                                                       ("shapemarkers", n_shapes, False, 0, 1500)]:
                    layer = crowded[name]
                    assert layer["defaultHidden"] is hidden and layer["toggleable"]
                    assert len(layer["markers"]) == count
                    for marker in layer["markers"].values():
                        assert (marker["minDistance"], marker["maxDistance"]) == (near, far)
                        assert re.fullmatch(r"Plot -?\d+;-?\d+|Multiple owners", marker["label"])
                        assert not re.search(r"Owner:|First played:|Last seen:|Alias:|[0-9a-f]{8}-[0-9a-f]{4}-",
                                             marker["detail"], re.I)
                        if marker["label"] != "Multiple owners":
                            assert re.fullmatch(r"<span style='[^']+'>Plot: -?\d+;-?\d+</span>", marker["detail"])
                assert set(crowded["poimarkers"]["markers"]) == set(data["poimarkers"]["markers"])
                print("PASS: privacy fields absent from every marker and outline, distances and IDs intact", flush=True)
                if args.display_browser:
                    subprocess.run(["node", str(ROOT / "scripts/marker-browser.cjs"), base_url, "--crowded"],
                                   cwd=run_dir, check=True, timeout=130)
                apply(dict(**private, one_pin_per_merge="true"))
                merged = snapshot(lambda d: 0 < len(d.get("poimarkers", {}).get("markers", {})) < n_pois
                                  and len(d.get("shapemarkers", {}).get("markers", {})) == n_shapes,
                                  "one pin per single-owner property")
                (run_dir / "merged-private.json").write_text(json.dumps(merged, sort_keys=True))
                assert len(merged["poimarkers"]["markers"]) == n_shapes + 38  # One mixed-owner group of 39.
                for options, key, count in [(dict(markers_enabled="false"), "shapemarkers", n_shapes),
                                            (dict(outlines_enabled="false"), "poimarkers", n_pois)]:
                    apply(dict(**private, **options))
                    snapshot(lambda d: set(d) == {key} and len(d[key]["markers"]) == count, key + " only")
                    diagnostic("status", "Markers: ready", f"Pins: {n_pois if key == 'poimarkers' else 0}, "
                               f"outlines: {n_shapes if key == 'shapemarkers' else 0}")
                for options in [dict(enabled="false"), dict(markers_enabled="false", outlines_enabled="false")]:
                    apply(options)
                    snapshot(lambda d: not d, "all layers intentionally disabled")
                    diagnostic("status", "Markers: disabled", "Active worlds: 0, maps: 0", "Pins: 0, outlines: 0")
                for bad in ["show-owner-name: 'false'", "markers-max-distance: -1", "outlines-title: '<b>'"]:
                    config.write_bytes(original_config + f"\n    {bad}\n".encode())
                    diagnostic("check", "Check failed:")
                    diagnostic("reload", "Reload failed:")
                    diagnostic("status", "Markers: disabled")
                    snapshot(lambda d: not d, "invalid options keep layers disabled")
            finally:
                config.write_bytes(original_config)
            diagnostic("reload", "Reload complete.")
            assert markers()[1] == first_marker_digest, "Could not restore original visibility and details"

        def check_map_options():
            definitions = fixture / "plugins/BlueMap/maps"
            alias = definitions / "pm_alias.conf"
            custom = original_config
            for old, new in [(b"bluemap-map-id: ''", b"bluemap-map-id: pm_alias"), (b"y: 63", b"y: 82"),
                             (b"anchor-x: 15", b"anchor-x: 4"), (b"anchor-y: 33", b"anchor-y: 9"),
                             (b"fill-color: '#3388ff'", b"fill-color: '#112233'"),
                             (b"line-color: '#3388ff'", b"line-color: '#abcd12'"),
                             (b"fill-opacity: 0.1", b"fill-opacity: 0.25"),
                             (b"line-opacity: 1.0", b"line-opacity: 0.75"), (b"line-width: 5", b"line-width: 3")]:
                assert custom.count(old) == 1, "The options test requires the original builders settings"
                custom = custom.replace(old, new)
            expected = copy.deepcopy(data)
            icon_path = "maps/pm_alias/assets/" + icon_name
            for pin in expected["poimarkers"]["markers"].values():
                pin.update(icon=icon_path, anchor={"x": 4, "y": 9})
                pin["position"]["y"] = 82
            for shape in expected["shapemarkers"]["markers"].values():
                shape["position"]["y"] = 82
                shape.update(shapeY=82, lineWidth=3, fillColor=dict(r=17, g=34, b=51, a=0.25),
                             lineColor=dict(r=171, g=205, b=18, a=0.75))
            with alias.open("xb") as target:
                target.write((definitions / "builders.conf").read_bytes())
            try:
                config.write_bytes(custom)
                reload_map(map_id="pm_alias", expected=expected)
                with urllib.request.urlopen(base_url + icon_path, timeout=10) as response:
                    assert digest(response.read()) == original_icons[icon_name]
                assert config.read_bytes() == custom
                config.write_bytes(original_config.replace(b"bluemap-map-id: ''", b"bluemap-map-id: missing-map"))
                reload_map()
                diagnostic("status", "Markers: partial", "Unknown BlueMap map ID")
            finally:
                alias.unlink()
                config.write_bytes(original_config)
            reload_map()
            print("PASS: alternate map, asset path, anchors, height, styles and map fallback", flush=True)

        print("Starting isolated Paper run", run + 1, "log:", log, flush=True)
        cold_failure = args.failure_paths and run == 1
        with log.open("w") as output:
            try:
                if cold_failure:
                    config.write_bytes(b"worlds: [")
                process = subprocess.Popen([str(ROOT / "scripts/start-test-server.sh"), str(fixture)],
                                           cwd=ROOT, env=environment, stdin=subprocess.PIPE,
                                           stdout=output, stderr=subprocess.STDOUT, text=True)
            except BaseException:
                if cold_failure:
                    config.write_bytes(original_config)
                raise
            try:
                if cold_failure:
                    try:
                        wait_for(lambda text: "Done (" in text and "Cannot prepare PlotMarkers configuration" in text
                                 and "[BlueMap] WebServer started." in text
                                 and "Cannot prepare PlotMarkers configuration" in text.split("[BlueMap] WebServer started.")[-1], "malformed startup configuration rejected", 420)
                        diagnostic("status", "Markers: failed", "Active worlds: 0, maps: 0")
                        assert config.read_bytes() == b"worlds: ["
                    finally:
                        config.write_bytes(original_config)
                    diagnostic("check", "Check passed.")
                    diagnostic("reload", "Reload complete.")
                startup = wait_for(lambda text: "Done (" in text and f"Created {n_pois} POI markers for builders." in text
                                   and f"Created {n_shapes} shape markers for builders." in text,
                                   "startup and populated marker sets", 420)
                paper = PAPER_RUNTIME.search(startup)
                assert paper and paper[1].startswith(paper_version + "-") and paper[2] == api, (
                    f"Expected Paper {paper_version} implementing {api}, see {log}"
                )
                actual_providers = dict(PROVIDER_ENABLE.findall(startup))
                assert actual_providers == expected_providers, (
                    f"Expected provider versions {expected_providers}, found {actual_providers}, see {log}"
                )
                print("PASS: exact Paper API and provider versions", flush=True)
                if args.coexistence:
                    assert "Enabling 1MB-BlueMapAddons v0.3.4-023" in startup and "Enabling 1MB-MapHide v2.0.2" in startup
                    print("PASS: standalone BlueMapAddons and MapHide loaded", flush=True)
                check_paper_config(fixture, paper_target)
                # Bare /version calls Paper's remote update service. Verify the exact boot line
                # and the plugin's local debug output instead, keeping the server offline.
                commands = ["plugins", "version BlueMap", "version PlotSquared", "version WorldEdit",
                            "version PlotMarkers", "plotmarkers", "plotmarkers info", "plotmarkers version",
                            "plotmarkers status", "plotmarkers debug", "plotmarkers invalid",
                            "plotmarkers info extra"]
                if not args.without_multiverse:
                    commands.extend(["version Multiverse-Core", "mv info minecraft:builders"])
                for command in commands:
                    send(command)
                required = [f"PlotMarkers v{release['pluginVersion']} build {release['releaseBuild']}",
                            "Artifact: " + artifact, "Compiled Paper API: io.papermc.paper:paper-api:" + compiled_api,
                            f"Paper channel: {paper_channel.upper()}", paper[1],
                            f"Java target: {release['javaTarget']}; runtime:", "Status: enabled",
                            "Docs: https://docs.1moreblock.com/player-guides/custom-server-plugins/plotmarkers/",
                            "Configured worlds: 1", "Markers: ready", "Active worlds: 1, maps: 1",
                            f"Pins: {n_pois}, outlines: {n_shapes}", "builders -> builders", "BlueMap: enabled; PlotSquared: enabled; Multiverse-Core: "
                            + ("not enabled" if args.without_multiverse else "enabled")]
                if not args.without_multiverse:
                    required.extend(["World Name: builders", "Generator: PlotSquared"])
                wait_for(lambda text: all(item in text for item in required)
                         and text.count("Usage: /plotmarkers [info|version|status|debug|map|mine|here|check|reload|worlds|inspect|refresh]") == 2,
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
                if args.baseline:
                    prior = json.loads(args.baseline.read_text())
                    legacy = "<br>Plot: " not in next(iter(prior["poimarkers"]["markers"].values()))["detail"]
                    assert comparable(data, legacy) == comparable(prior, legacy), "Marker content drift"
                    print("PASS: baseline geometry and styling" if legacy else "PASS: complete baseline", flush=True)
                print(f"PASS: {n_pois} POIs, {n_shapes} shapes, identical custom icon bytes", flush=True)
                reload_map()
                reload_map()
                if args.map_options and run == 0:
                    check_display()
                    check_map_options()
                if args.failure_paths and run == 0:
                    check_admin_commands()
                    icon = config.parent / icon_name
                    icon_bytes = icon.read_bytes()
                    try:
                        icon.unlink()
                        reload_map(default_icon=True)
                        diagnostic("status", "Markers: partial")
                        assert "Cannot copy custom icon for builders" in read_log()
                    finally:
                        icon.write_bytes(icon_bytes)
                    config.write_bytes(original_config + b"\n  plotmarkers_missing_map: {}\n")
                    try:
                        reload_map()
                        assert "No loaded PlotSquared area for plotmarkers_missing_map." in read_log()
                        diagnostic("status", "Markers: partial", "Active worlds: 1, maps: 1")
                    finally:
                        config.write_bytes(original_config)
                    reload_map()
                    malformed = b"worlds: ["
                    config.write_bytes(malformed)
                    try:
                        before = len(read_log())
                        send("bluemap reload")
                        wait_for(lambda text: "BlueMap reloaded!" in text[before:]
                                 and "Cannot prepare PlotMarkers configuration" in text[before:].split("BlueMap reloaded!")[-1],
                                 "malformed YAML rejected without overwriting the file")
                        assert config.read_bytes() == malformed
                        wait_for(lambda text: f"Created {n_shapes} shape markers for builders." in
                                 text[before:].split("BlueMap reloaded!")[-1], "rebind last valid settings")
                        diagnostic("status", "Markers: partial")
                        assert markers()[1] == first_marker_digest
                    finally:
                        config.write_bytes(original_config)
                    reload_map()
                    print("PASS: recovered from missing icon, unmatched map and malformed YAML", flush=True)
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
        for expected in [f"[PlotMarkers] Disabling PlotMarkers v{release['pluginVersion']}",
                         "[BlueMap] Saved and stopped!", "All RegionFile I/O tasks to complete"]:
            assert expected in text, expected
        for world in ["overworld", "the_nether", "the_end", "builders"]:
            assert f"Halted I/O scheduler for world 'minecraft:{world}'" in text, world + " did not save"
        assert config.read_bytes() == original_config, "Existing plugin configuration changed"
        assert database_digest(database) == original_database, "PlotSquared stored data changed"
        assert database_digest(user_database) == original_users, "PlotSquared user cache records changed"
        assert player_files(fixture) == original_player_files, "Saved player data changed"
        assert (fixture / "usercache.json").read_bytes() == original_cache, "Paper user cache changed"
        assert {p.name: digest(p.read_bytes()) for p in config.parent.glob("*.png")} == original_icons
        summaries.append({"run": run + 1, "exit": process.returncode, "marker_sha256": marker_digest,
                          "warnings": [line for line in text.splitlines() if "WARN" in line]})
        shutil.copy2(fixture / "logs/latest.log", run_dir / "paper.log")
        print("PASS: clean shutdown, four dimensions saved, config/icons/database and player data preserved", flush=True)

    summary = {"fixture": fixture.name, "paper": paper_version, "api": api, "compiled_api": compiled_api, "channel": paper_channel.upper(),
               "runtime_paper": paper[1], "runtime_api": paper[2], "plugins": actual_providers,
               "java": runtime.strip(), "java_home": java_home,
               "java_version": runtime_properties["java.version"], "java_vendor": runtime_properties["java.vendor"],
               "artifact": artifact, "artifact_sha256": digest(installed.read_bytes()),
               "poi_markers": n_pois, "shape_markers": n_shapes, "runs": summaries,
               "multiverse_expected": not args.without_multiverse, "mode": mode,
               "failure_paths": args.failure_paths, "map_options": args.map_options,
               "display_browser": args.display_browser, "database_sha256": original_database,
               "player_files": len(original_player_files), "user_database_sha256": original_users}
    (results / "summary.json").write_text(json.dumps(summary, indent=2) + "\n")
    print("PASS: all checks. Evidence:", results, flush=True)


if __name__ == "__main__":
    main()
