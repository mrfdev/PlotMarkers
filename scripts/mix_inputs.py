"""Pin the extra, private 1MB-Library lab inputs for isolated Paper mix fixtures."""

import hashlib
import os
from pathlib import Path
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]
SERVERS = ROOT / "servers"
PROJECTS = Path(os.environ.get("PLOTMARKERS_MIX_PROJECTS",
                                ROOT.parents[2] if ROOT.parent.name == ".worktrees" else ROOT.parent))
LAB = PROJECTS / "1MB-Library"
SOURCES = {
    "90": LAB / ".scratch/paper91-2641-check-20261226-1948/rollback/primary/server",
    "91": LAB / "servers/Paper-26.4.1",
}
PROVIDER_PINS = {
    "90": "995429dc9def4ded06b064fd3d79b5d7c048f4f4938fb6fe6160415fc409ed5f",
    "91": "a502c18a7909e5d7a79a456547c23be0998ac0b8216d23a6644ec55e13ae3e8e",
}
MODULE_PINS = {
    "90": ("internal-docs/paper-26.4.1-918-jars.sha256",
           "ee9888ea0bd8939748858894ed4e0aad7704dbba163c756da4246bf942d475f8"),
    "91": (".scratch/coin-recovery/verified-961.sha256",
           "69532f031e00acafb4b4e9243a200fd8a47dcc683caa872b6720d2ee3f9b8c77"),
}
# Library 961 adds JobsMilestones. Its SQLite driver and imported BOM are
# available in the module's own offline Gradle cache, outside the base lab.
JOBS_CACHE = (PROJECTS / "1MB-Library-Jobs-Milestones-26.4.1" /
              ".gradle-codex/caches/modules-2/files-2.1")
JOBS = {
    Path("libraries/org/xerial/sqlite-jdbc/3.53.2.0/sqlite-jdbc-3.53.2.0.jar"):
        "dc320e4102884c135ccc30c3c6fc3fb190b750e1586a100e3aba3be783cf33a9",
    Path("libraries/org/xerial/sqlite-jdbc/3.53.2.0/sqlite-jdbc-3.53.2.0.pom"):
        "63858f3bb9c9161cc41f848b9df59a58d5811b4a13b0663470b7aae655466c5e",
    Path("libraries/org/junit/junit-bom/5.12.2/junit-bom-5.12.2.pom"):
        "cef80fec86454f6806bfb0df24669b5c6f32e2cb728539ea859f47dfdc9bbc17",
}
PLUGINS = Path("plugins")
ADDONS = PLUGINS / "BentoBox/addons"
AX_CACHE = PLUGINS / "AxAPI/libraries/AxInventoryRestore/cache.yml"
# fixture.py supplies the map stack, world loader and current plugin. Never load DiscordSRV.
EXCLUDE = ("DiscordSRV-", "1MB-PlotMarkers-", "worldedit-bukkit-", "bluemap-", "multiverse-core-",
           "plotsquared-bukkit-", "1MB-BlueMap-MapHide-", "1MB-BlueMapAddons-")


def _require(ok, message):
    if not ok:
        raise SystemExit(message)


def _regular(path):
    _require(path.resolve() == path and path.is_file(), f"Missing or unsafe mix input {path}")


def _sha(path):
    _regular(path)
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def _manifest(name, pin):
    path = LAB / name
    _regular(path)
    data = path.read_bytes()
    _require(hashlib.sha256(data).hexdigest() == pin, f"Unexpected mix manifest {name}")
    for line in data.decode().splitlines():
        digest, filename = line.split("  ", 1)
        yield Path(filename), digest


def _plugins(build):
    _require(build in SOURCES, "Unknown Paper mix build")
    result = {}
    for path, digest in _manifest(f"internal-docs/paper-26.4.1-{build}-inputs.sha256", PROVIDER_PINS[build]):
        if path.parent in (PLUGINS, ADDONS) and path.suffix == ".jar" and not path.name.startswith(EXCLUDE):
            result[path] = digest
    for path, digest in _manifest(*MODULE_PINS[build]):
        if path.parent == Path(".") and path.match("1MB-Lib-*.jar"):
            result[PLUGINS / path] = digest
    return result


def mix_jars(build):
    """Top-level additions for fixture.py's exact plugin set check."""
    return {path.name: digest for path, digest in _plugins(build).items() if path.parent == PLUGINS}


def _group(root, files, expected):
    # Pin all paths and bytes together without publishing the private inventory.
    result = {path.relative_to(root): _sha(path) for path in sorted(files)}
    rows = "".join(f"{digest}  {path}\n" for path, digest in result.items())
    _require(hashlib.sha256(rows.encode()).hexdigest() == expected, "Unexpected mix dependency cache")
    return result


def _ax_metadata(build, jars):
    """Recreate AxAPI's offline dependency graph, never reading a server YAML file."""
    adapter = {"90": "7", "91": "19"}[build]
    graph = {
        "com.mysql:mysql-connector-j:9.2.0": ["com.google.protobuf:protobuf-java:4.29.0"],
        "com.h2database:h2:2.1.214": [],
        "org.postgresql:postgresql:42.7.5": [],
        "com.zaxxer:HikariCP:7.1.0": ["org.slf4j:slf4j-api:2.0.17"],
        "org.apache.commons:commons-math3:3.6.1": [],
        "com.github.ben-manes.caffeine:caffeine:3.2.3": [
            "org.jspecify:jspecify:1.0.0", "com.google.errorprone:error_prone_annotations:2.43.0"],
        f"com.artillexstudios.axapi.nms.v26_4:axapi:2.3.0-DEV-NEW-VERSION-{adapter}": [],
    }
    lines = ["libraries:"]

    def entry(coordinate, dependencies, indent):
        group, artifact, version = coordinate.split(":")
        classifier = "all" if artifact == "axapi" else ("''" if indent else "null")
        suffix = "-all" if classifier == "all" else ""
        binary = AX_CACHE.parent / f"{group}.{artifact}-{version}{suffix}.jar"
        _require(binary in jars, f"Unpinned AxAPI dependency {coordinate}")
        lines.append(f"{indent}- artifact-id: {artifact}")
        lines.append(f"{indent}  transitive-dependencies:" + ("" if dependencies else " []"))
        for dependency in dependencies:
            entry(dependency, [], indent + "  ")
        lines.extend([f"{indent}  classifier: {classifier}", f"{indent}  version: {version}",
                      f"{indent}  group: {group}"])

    for coordinate, dependencies in graph.items():
        entry(coordinate, dependencies, "")
    # These public repository IDs and relocation names identify the cache to
    # AxAPI. The isolated launcher must still deny outbound connections.
    lines.extend(["", "relocations:"])
    for source, target in (
        ("org.apache.commons.math3", "axapi.libs.math3"),
        ("com.github.benmanes", "axapi.libs.caffeine"),
        ("com.artillexstudios.axapi", "axapi"),
        ("com.mysql", "mysql"),
        ("org.postgresql", "postgresql"),
        ("com.zaxxer.hikari", "hikari"),
    ):
        lines.extend([f"- from: {source}", f"  to: com.artillexstudios.axinventoryrestore.libs.{target}"])
    lines.extend(["", "repositories:", "- https://repo.artillex-studios.com/releases/",
                  "- https://repo2.artillex-studios.com/releases/", "- https://repo1.maven.org/maven2/"])
    return ("\n".join(lines) + "\n").encode()


def _dependencies(root, build):
    # AxInventoryRestore loads a different 26.4 adapter on each lab build.
    # Leave all non-JAR state, including the plugin's own YAML, in the lab.
    pins = {
        "LuckPerms/libs": "9b09482e67ae3ad2a18527638f2f383729ebd2ceb0f45ae5c033635bfa700ab1",
        "Citizens/lib": "d7ad17349f719642cf16239417e5e60d711664d75c5ff4d0da3705351a5b3b34",
        "AxAPI/libraries": {
            "90": "a7e08085c348b524714f51ddc07d1f4725cd446564417f739d118add0539b980",
            "91": "1d1a6485ebba25bf912d51b55640693b6762d5ec3ddcd76893981718bc02f7f2",
        }[build],
    }
    libs = {}
    for folder, pin in pins.items():
        cache = root / PLUGINS / folder
        _require(cache.resolve() == cache, f"Unsafe dependency cache {folder}")
        files = cache.rglob("*.jar")
        if folder == "AxAPI/libraries" and root == SOURCES[build]:
            # Ignore obsolete lab adapters on input only. Reject any extras in the fixture.
            obsolete = ("com.artillexstudios.axapi.nms.v26_2.", "com.artillexstudios.axapi.nms.v26_3.")
            files = [p for p in files if not p.name.startswith(obsolete)]
        libs.update(_group(root, files, pin))
    maven = root / "libraries"
    _require(maven.resolve() == maven, "Unsafe dependency cache")
    # Keep only Maven dependency descriptors and their binaries. Paper supplies its
    # own runtime. The first pair is already pinned in fixture.py, the rest obsolete.
    skip = {"flow-math-1.0.3.pom", "oss-parent-9.pom", "fastutil-8.5.15.pom", "duckdb_jdbc-1.4.5.0.pom"}
    files = [p for p in maven.rglob("*.pom") if p.name not in skip and p.relative_to(root) not in JOBS]
    jars = [p.with_suffix(".jar") for p in files]
    files.extend(p for p in jars if p.exists())
    libs.update(_group(root, files, "30ad8f0f8caab64b0d18b33f37719b1625c6523a28dd94b8144c1eca7945d2f0"))
    return libs


def _fixture(work):
    _require(work.parent == SERVERS and work.resolve() == work and work.is_dir(), "Unsafe mix fixture")


def install_mix(work, build):
    """Clone approved lab binaries only. Refuse collisions, symlinks and changed pins."""
    _fixture(work)
    plugins = _plugins(build)
    source = SOURCES[build]
    inputs = {}
    for path, digest in plugins.items():
        origin = source / path
        # The #90 rollback lacks some BentoBox binaries. The offline test lab holds identical copies.
        if build == "90" and (path.parent == ADDONS or path.name.startswith("BentoBox-")) and not origin.exists():
            origin = PROJECTS / "servers/1MB-26.4.x/test" / path
        _require(_sha(origin) == digest, f"Changed mix input {path}")
        inputs[path] = origin
    for path in _dependencies(source, build):
        inputs[path] = source / path
    if build == "91":
        for path, digest in JOBS.items():
            _, *group, name, version, file = path.parts
            cache = JOBS_CACHE / ".".join(group) / name / version
            found = [p for p in cache.glob("*/" + file) if _sha(p) == digest]
            _require(len(found) == 1, f"Missing or ambiguous JobsMilestones dependency {file}")
            inputs[path] = found[0]
    metadata = _ax_metadata(build, inputs)
    for path in (*inputs, AX_CACHE):
        target = work / path
        _require(target.resolve() == target and not target.exists(), f"Unsafe or existing mix target {path}")
    size = sum(origin.stat().st_size for origin in inputs.values())
    _require(shutil.disk_usage(work).free >= 25 * 1024**3 + size, "Insufficient space for mix fixture")
    for path, origin in inputs.items():
        target = work / path
        target.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run(["/bin/cp", "-cn", origin, target], check=True)
    with (work / AX_CACHE).open("xb") as stream:
        stream.write(metadata)
    verify_mix(work, build)


def verify_mix(work, build):
    """Check all extra plugins, enabled add-ons and pinned nested dependencies."""
    _fixture(work)
    plugins = _plugins(build)
    expected = {p for p in plugins if p.parent == ADDONS}
    _require({p.relative_to(work) for p in (work / ADDONS).glob("*.jar")} == expected,
             "Unexpected or missing BentoBox add-ons")
    for path, digest in plugins.items():
        _require(_sha(work / path) == digest, f"Changed mix fixture input {path}")
    if build == "91":
        for path, digest in JOBS.items():
            _require(_sha(work / path) == digest, f"Changed JobsMilestones dependency {path}")
    dependencies = _dependencies(work, build)
    _regular(work / AX_CACHE)
    _require((work / AX_CACHE).read_bytes() == _ax_metadata(build, dependencies), "Changed AxAPI cache metadata")
