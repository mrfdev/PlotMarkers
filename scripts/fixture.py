#!/usr/bin/env python3
"""Prepare or check a disposable, loopback-only macOS Paper fixture."""

import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import socket
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
SERVERS = ROOT / "servers"
SEED = SERVERS / "Paper-26.4-alpha-036"
PROVIDERS = {
    "bluemap-5.31-paper.jar": "161b6001aa746a047bc42f4938c7f54d55bec43f380114002a6ce46522e8cc9a",
    "plotsquared-bukkit-7.6.1-Premium-PR4993-03f5ffb-lab.jar": "8601f058ee761388bed597aa4ac0a867ccf8cd97b26ff221e63f3922b66cf56b",
}
WORLD_EDIT = {
    "90": ("7.4.7-SNAPSHOT+7756-879cb2b", "08ae81db6f6a64dc25c7f4bd23b056a558df84ff3f6a5497fd41459eb1fbb475"),
    "91": ("7.4.7-SNAPSHOT+7762-ba2b907", "d2ec1cc8af2593468a8fbfc37bdbbf7c2e3034d2869cd190154443797a03effd"),
}
MAP_HIDE = {
    "90": ("030", "faefc562ef8175565783859e7b29614b30d71f14dd6ff88346f3b24045fe1af9"),
    "91": ("032", "8153f1db4d24b9a7de810798a3a5828d24ffd715a4fa05df2c7ce1064f00f122"),
}
MIX_MODES = ("mix", "mix-stock")
MODES = ("populated", "no-multiverse", "gameplay", "coexistence", "compat", *MIX_MODES)
STOCK_PLOTS = "plotsquared-bukkit-7.7.0-Premium.jar"
CLIENT_MODES = ("gameplay", "compat")
ECONOMY = ("Vault-1.7.4.jar", "CMILib1.6.1.6.jar", "CMI-9.8.12.3.jar")
LOADER = "fixture-world-loader.jar"
CACHED = {
    "cache/mojang_26.4.1.jar": "ca9ff6a1b27e603d4abb3660eb00884019675471f8cfe99a4f4659d2c79ffa96",
    "bluemap/minecraft-client-26.4.1.jar": "32a48281531d930e37901a7dda4bfa945f4ad92cbd3bd00308bfcc63a52809a1",
    "libraries/com/flowpowered/flow-math/1.0.3/flow-math-1.0.3.jar": "dea201031f7660ebcc76041365d78d74b9bfb36faec70d3ea0dcfc503d3dc674",
    "libraries/com/flowpowered/flow-math/1.0.3/flow-math-1.0.3.pom": "f0a4ce78a1155d8dd3963ded19d01e1801c840dfdd945fbfbb35ac73fbf41e58",
    "libraries/org/sonatype/oss/oss-parent/9/oss-parent-9.pom": "fb40265f982548212ff82e362e59732b2187ec6f0d80182885c14ef1f982827a",
}


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def properties(path):
    return dict(line.split("=", 1) for line in path.read_text().splitlines()
                if line and not line.startswith("#") and "=" in line)


def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


RELEASE = properties(ROOT / "gradle.properties")
ARTIFACT = ("{artifactPrefix}-{pluginId}-v{pluginVersion}-{releaseBuild}-j{javaTarget}-{paperTarget}.jar"
            .format(**RELEASE))
BUILDS = (RELEASE["paperCompatibilityBuild"], RELEASE["paperApiBuild"])
PATCHED_SERVER = "versions/26.4.1/paper-26.4.1.jar"
PATCHED_SHA256 = {
    "90": "7a20c9f1b55c624e07aa6623fcc60cb27a9e4c15e85a4cb2033bf2fda791a8d1",
    "91": "9d0f0f0c6e61c56b03da6da8db96110588d0914729ad378e1c162428294741bb",
}


def prefix(build):
    return "Paper-{paperTarget}-{paperChannel}-{releaseBuild}-".format(**RELEASE) + build


def providers(build, mode):
    jars = {**PROVIDERS, "worldedit-bukkit-7.4.7-SNAPSHOT-dist.jar": WORLD_EDIT[build][1]}
    if mode in ("no-multiverse", *CLIENT_MODES):
        # Multiverse autoload requires an existing dimension. Use the local generator
        # loader to create a clean builders world for the synthetic player checks.
        jars[LOADER] = "d8e2293b80240f879748d66638ad896f9dda6346fa624dd700797b71232b5228"
    else:
        jars["multiverse-core-5.9.0.jar"] = "5eef63454113aa9a0fe1b2e7a624c24b6020b0cbd16f9b2575b102a8f719de1c"
    if mode in ("coexistence", *MIX_MODES):
        number, expected = MAP_HIDE[build]
        jars[f"1MB-BlueMap-MapHide-v2.0.2-{number}-j25-26.3.jar"] = expected
        jars["1MB-BlueMapAddons-v0.3.4-023-j25-26.3.jar"] = "be017423098b4e45665bd67e8a8b3509f8caf424e062744999446da835f10a8b"
    if mode == "mix-stock":
        require(build == "91", "Only the #91 lab inventory has stock PlotSquared")
        del jars[next(name for name in PROVIDERS if name.startswith("plotsquared-"))]
        jars[STOCK_PLOTS] = "933a331d0a55258f2e7dd5c3e9fc2ff5e22627b785a8a81f14b7cb7e06582398"
    return jars


def verify(work, build, mode, *, check_ports=True):
    require(work.resolve() == work and work.parent == SERVERS and work.name.startswith(prefix(build) + "-"),
            "Refusing to use a historical or external server directory")
    require((work / ".plotmarkers-fixture").read_text().splitlines() == [build, mode, ARTIFACT],
            "Unrecognized fixture, mode or artifact")
    require(not any(p.is_symlink() for p in work.rglob("*")), "Symlinks are not allowed in fixtures")
    if (work / PATCHED_SERVER).exists():
        require(sha(work / PATCHED_SERVER) == PATCHED_SHA256[build], "Unexpected patched Paper runtime")
    jars = providers(build, mode)
    if mode in ("compat", *MIX_MODES):
        from mix_inputs import mix_jars, verify_mix
        extras = mix_jars(build)
        if mode in MIX_MODES:
            verify_mix(work, build)
            jars.update(extras)
        else:
            jars.update({name: extras[name] for name in ECONOMY})
    jars[ARTIFACT] = sha(ROOT / "build/libs" / ARTIFACT)
    plugins = work / "plugins"
    require({p.name for p in plugins.glob("*.jar")} == jars.keys() and not list((plugins / "update").glob("*.jar")),
            "Unexpected or missing plugins in fixture")
    for name, digest in jars.items():
        require(sha(plugins / name) == digest, f"Unexpected SHA-256 for {name}")
    server = properties(work / "server.properties")
    require(server["server-ip"] == "127.0.0.1" and server["enable-query"] == server["enable-rcon"] == "false"
            and server.get("management-server-enabled") == "false", "Unsafe fixture bindings")
    require(server.get("white-list", "true") == ("false" if mode in CLIENT_MODES else "true"),
            "Only fresh synthetic client fixtures may accept loopback test players")
    web = (plugins / "BlueMap/webserver.conf").read_text()
    require(re.search(r'^ip:\s*"127\.0\.0\.1"\s*$', web, re.M), "BlueMap must bind to loopback")
    port = int(re.search(r"^port:\s*(\d+)", web, re.M)[1])
    ports = [int(server[k]) for k in ("server-port", "query.port", "rcon.port")] + [port]
    if mode in MIX_MODES:
        ports.extend(base + int(build) for base in (28900, 29000, 29100, 29200))
        for filename, config in bridge_bindings(build).items():
            require((work / filename).read_text() == config, f"Unexpected bridge binding or settings in {filename}")
    require(len(set(ports)) == len(ports), "Duplicate fixture ports")
    if not check_ports:
        return  # Copying inputs needs no network. The launcher always probes before starting Paper.
    for number in ports:
        for protocol in (socket.SOCK_STREAM, socket.SOCK_DGRAM):
            with socket.socket(socket.AF_INET, protocol) as probe:
                probe.bind(("127.0.0.1", number))


def compact_world(source, destination):
    """Keep the original claims and player records, but copy terrain only near the test camera."""
    builders = source / "dimensions/minecraft/builders"
    central = {f"r.{x}.{z}.mca" for x in (-1, 0) for z in (-1, 0)}
    files = []
    for path in source.rglob("*"):
        if not path.is_file():
            continue
        if path.parent.parent == builders and path.parent.name in {"region", "entities", "poi"}:
            if path.name not in central:
                continue
        files.append(path)
    require(sum(path.stat().st_size for path in files) <= 128 * 1024**2, "Compact world exceeds 128 MiB")
    for path in files:
        target = destination / path.relative_to(source)
        target.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run(["/bin/cp", "-c", str(path), str(target)], check=True)


def configure_bridge(work, build, write):
    from uuid import uuid4
    from zipfile import ZipFile

    with ZipFile(work / "plugins/floodgate-spigot.jar") as plugin:
        defaults = plugin.read("config.yml").decode()
    write("plugins/floodgate/config.yml", defaults.replace("enabled: true", "enabled: false")
          .replace("enable-global-linking: true", "enable-global-linking: false")
          .replace("${metrics.uuid}", str(uuid4())))
    for filename, config in bridge_bindings(build).items():
        write(filename, config)


def bridge_bindings(build):
    geyser = f"""bedrock:
  address: 127.0.0.1
  port: {28900 + int(build)}
  clone-remote-port: false
  transport: both
  webrtc-port: {29100 + int(build)}
  signaling:
    mode: builtin
    builtin:
      stun-discovery: false
      advertise-addresses: ['127.0.0.1']
java:
  auth-type: floodgate
metrics:
  enabled: false
config-version: 12
"""
    return {"plugins/Geyser-Spigot/config.yml": geyser,
            "plugins/Votifier/config.yml": f"host: 127.0.0.1\nport: {29200 + int(build)}\n"}


def prepare(source, build, mode, suffix, plot_database, compact=False):
    require(sys.platform == "darwin", "This copying and network isolation workflow requires macOS")
    require(re.fullmatch(r"[a-z0-9-]*", suffix), "Use a simple fixture suffix")
    name = f"{prefix(build)}-{mode}" + ("-" + suffix if suffix else "")
    work = SERVERS / name
    require(work.resolve() == work and not work.exists(), "Use a fresh fixture name under servers/")
    if compact:
        require(shutil.disk_usage(SERVERS).free >= 2 * 1024**3, "Less than 2 GiB free for a compact test")
    work.mkdir(mode=0o700)

    def copy(origin, target, digest=None):
        require(not origin.is_symlink() and origin.is_file(), f"Missing or linked test input {origin.name}")
        path = work / target
        path.parent.mkdir(parents=True, exist_ok=True)
        # Use the same APFS copy-on-write isolation for large cached files as for the world.
        subprocess.run(["/bin/cp", "-c", str(origin), str(path)], check=True)
        if digest:
            require(sha(path) == digest, f"Unexpected SHA-256 for {origin.name}")

    def write(target, text):
        path = work / target
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)

    server = f"Paper-{RELEASE['paperTarget']}-{build}.jar"
    copy(source / server, server, RELEASE["paperServerSha256" if build == BUILDS[1] else "paperCompatibilitySha256"])
    if (source / PATCHED_SERVER).is_file():
        copy(source / PATCHED_SERVER, PATCHED_SERVER, PATCHED_SHA256[build])
    for item, digest in CACHED.items():
        copy(source / item, item, digest)
    for jar, digest in providers(build, mode).items():
        base = SERVERS / "upgrade-034/fixture-world-loader" if jar == LOADER else source / "plugins"
        if jar == STOCK_PLOTS:
            from mix_inputs import SOURCES
            base = SOURCES[build] / "plugins"
        copy(base / jar, "plugins/" + jar, digest)
    copy(ROOT / "build/libs" / ARTIFACT, "plugins/" + ARTIFACT)
    for file in ("eula.txt", "plugins/PlotMarkers/config.yml", "plugins/PlotMarkers/marker_tower_red.png",
                 "plugins/PlotSquared/config/worlds.yml", "plugins/PlotSquared/config/updater.properties",
                 "plugins/BlueMap/maps/builders.conf", "config/paper-world-defaults.yml"):
        copy(SEED / file, file)
    if mode not in ("no-multiverse", *CLIENT_MODES):
        for file in ("config.yml", "worlds.yml"):
            copy(SEED / "plugins/Multiverse-Core" / file, "plugins/Multiverse-Core/" + file)
    if mode in CLIENT_MODES:
        # PlotSquared backs up merged cells concurrently. On a fresh world two
        # workers can race to create the common parent on the first deletion.
        (work / "plugins/PlotSquared/backups/builders").mkdir(parents=True)
    else:
        db = "plugins/PlotSquared/storage.db"
        origin = plot_database or SEED / db
        for extension in ("-wal", "-journal"):
            require(not Path(str(origin) + extension).exists(), "Use a stopped, checkpointed test database")
        copy(origin, db, sha(origin))
        for file in ("plugins/PlotSquared/user_cache.db", "usercache.json"):
            copy(SEED / file, file)
        require(not any(f.is_symlink() for f in (SEED / "spawn").rglob("*")), "Linked world data")
        if compact:
            compact_world(SEED / "spawn", work / "spawn")
        else:
            subprocess.run(["/bin/cp", "-cR", str(SEED / "spawn"), str(work / "spawn")], check=True)

    if mode in ("compat", *MIX_MODES):
        from mix_inputs import SOURCES, install_mix, mix_jars
        if mode in MIX_MODES:
            install_mix(work, build)
            configure_bridge(work, build, write)
        else:
            extras = mix_jars(build)
            for name in ECONOMY:
                copy(SOURCES[build] / "plugins" / name, "plugins/" + name, extras[name])
        write("plugins/CMILib/config.yml", "LanguageDownload: false\nAutoUpdate: false\n")
        write("plugins/CMI/config.yml", "LanguageDownload: false\nEconomy:\n  Enabled: true\n"
              "  Global:\n    StartingAmount: 100.0\n")
        worlds = "plugins/PlotSquared/config/worlds.yml"
        prices = (work / worlds).read_text().replace("claim: 5000", "claim: 0").replace("merge: 1000", "merge: 0")
        write(worlds, prices)

    port = 28800 + BUILDS.index(build) * 20 + MODES.index(mode) * 4
    if mode in MIX_MODES:
        port = 28900 + BUILDS.index(build) * 20
    write("server.properties", f"""server-ip=127.0.0.1
server-port={port}
query.port={port + 1}
rcon.port={port + 2}
enable-rcon=false
enable-query=false
management-server-enabled=false
online-mode=false
white-list={"false" if mode in CLIENT_MODES else "true"}
network-compression-threshold=-1
enforce-secure-profile=false
level-name=spawn
allow-flight=true
generate-structures=false
pause-when-empty-seconds=-1
max-players=2
view-distance=2
simulation-distance=2
spawn-protection=0
difficulty=peaceful
""")
    write("config/paper-global.yml", "_version: 32\nupdate-checker:\n  enabled: false\nspark:\n  enabled: false\n")
    write("plugins/bStats/config.yml", "enabled: false\n")
    write("plugins/PlotSquared/config/settings.yml", f"""uuid:
  background-caching-enabled: false
  impromptu-service-mojang-api: false
  service-paper: false
enabled-components:
  economy: {"true" if mode in ("compat", *MIX_MODES) else "false"}
  update-notifications: false
""")
    write("plugins/BlueMap/core.conf", 'accept-download: true\ndata: "bluemap"\nmetrics: false\nrender-thread-count: 1\n')
    write("plugins/BlueMap/plugin.conf", "skin-download: false\nwrite-markers-interval: 0\n")
    write("plugins/BlueMap/webserver.conf", f'enabled: true\nip: "127.0.0.1"\nport: {port + 3}\nsse-enabled: false\n')
    write("plugins/BlueMap/webapp.conf", 'enabled: true\nwebroot: "bluemap/web"\nuse-cookies: false\n')
    write("plugins/BlueMap/storages/file.conf", 'storage-type: file\nroot: "bluemap/web/maps"\ncompression: gzip\n')
    write(".plotmarkers-fixture", f"{build}\n{mode}\n{ARTIFACT}\n")
    verify(work, build, mode, check_ports=False)
    print(work)


if __name__ == "__main__":
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path, help="Local Paper input directory, or prepared fixture with --verify")
    parser.add_argument("--paper-build", choices=BUILDS, default=BUILDS[1])
    parser.add_argument("--mode", choices=MODES, default="populated")
    parser.add_argument("--plot-database", type=Path, help="Optional offline test storage.db to copy")
    parser.add_argument("--suffix", default="")
    parser.add_argument("--compact", action="store_true", help="Limit copied builders terrain to the four central regions")
    parser.add_argument("--verify", action="store_true")
    args = parser.parse_args()
    if args.verify:
        verify(args.directory.resolve(), args.paper_build, args.mode)
    else:
        prepare(args.directory.resolve(), args.paper_build, args.mode, args.suffix, args.plot_database, args.compact)
