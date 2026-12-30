#!/usr/bin/env python3
"""Reconcile saved BlueMap responses with the two stopped, private builders datasets."""

import argparse
from collections import Counter, defaultdict
from contextlib import closing
import hashlib
import json
from pathlib import Path
import re
import sqlite3
from uuid import UUID

from fixture import ARTIFACT, BUILDS, RELEASE, SERVERS, prefix, sha, verify

if not __debug__:
    raise SystemExit("Assertions are required for verification")

MODES = ("populated", "coexistence", "no-multiverse")
GRID = 103


def query(path, sql, params=()):
    assert not any(Path(str(path) + ext).exists() for ext in ("-wal", "-journal")), "Use a stopped fixture"
    with closing(sqlite3.connect(path.as_uri() + "?mode=ro&immutable=1", uri=True)) as db:
        assert db.execute("PRAGMA quick_check").fetchone() == ("ok",)
        return db.execute(sql, params).fetchall()


def records(folder, *, sizes=(361, 372)):
    plots = folder / "plugins/PlotSquared"
    rows = query(plots / "storage.db", """
        SELECT p.plot_id_x, p.plot_id_z, p.owner, coalesce(s.merged, 0)
        FROM plot p LEFT JOIN plot_settings s ON s.plot_plot_id = p.id WHERE p.world = ?
        """, ("builders",))
    cells = {(x, z): (UUID(owner), flags) for x, z, owner, flags in rows}
    assert len(cells) == len(rows) and len(rows) in sizes
    paper = {UUID(user["uuid"]): user["name"] for user in json.loads((folder / "usercache.json").read_text())}
    cache = query(plots / "user_cache.db", "SELECT uuid, username FROM usercache")
    names, identities = defaultdict(set), defaultdict(set)
    for uid, name in cache:
        names[UUID(uid)].add(name)
        identities[name.casefold()].add(UUID(uid))
    for uid, name in paper.items():
        identities[name.casefold()].add(uid)
    fallback = {uid: name for uid, entries in names.items() for name in entries
                if len(entries) == len(identities[name.casefold()]) == 1
                and re.fullmatch(r"\.?\w{1,16}", name, re.ASCII)}
    return cells, paper, fallback


def groups(cells):
    # PlotSquared stores the four NESW links in decreasing bit order on these fixtures.
    remaining = set(cells)
    while remaining:
        todo, group = {remaining.pop()}, set()
        while todo:
            x, z = todo.pop()
            group.add((x, z))
            for dx, dz, bit, opposite in ((0, -1, 8, 2), (1, 0, 4, 1), (0, 1, 2, 8), (-1, 0, 1, 4)):
                if cells[x, z][1] & bit:
                    neighbor = x + dx, z + dz
                    assert neighbor in cells and cells[neighbor][1] & opposite
                    if neighbor in remaining:
                        remaining.remove(neighbor)
                        todo.add(neighbor)
        yield group


def sides(points):
    return zip(points, points[1:] + points[:1])


def perimeter(group):
    # Shared sides cancel. The remaining grid edges include the sides of every hole.
    edges = set()
    for x, z in group:
        ring = [(x - 1, z - 1), (x, z - 1), (x, z), (x - 1, z)]
        edges.symmetric_difference_update(tuple(sorted(pair)) for pair in sides(ring))
    return Counter(edges)


def ring_area(poly, edges, limit):
    points = []
    for p in poly:
        assert p["x"] % GRID == p["z"] % GRID == 0
        points.append((int(p["x"] // GRID), int(p["z"] // GRID)))
    if points[0] == points[-1]:
        points.pop()
    assert len(points) >= 4
    area = 0
    for (x, z), (u, v) in sides(points):
        assert (x == u) != (z == v) and abs(x - u) + abs(z - v) <= limit
        area += x * v - z * u
        dx, dz = (u > x) - (u < x), (v > z) - (v < z)
        while (x, z) != (u, v):
            edges[tuple(sorted(((x, z), (x + dx, z + dz))))] += 1
            x, z = x + dx, z + dz
    return abs(area) / 2


def audit(data, cells, paper, fallback):
    assert data["poimarkers"]["label"] == "Plots" and data["shapemarkers"]["label"] == "Shapes"
    pins, shapes = (data[key]["markers"] for key in ("poimarkers", "shapemarkers"))
    assert set(pins) == {f":{x}:{z}" for x, z in cells}
    names = Counter()
    for (x, z), (uid, _) in cells.items():
        pin = pins[f":{x}:{z}"]
        assert pin["position"] == dict(x=(x - 1) * GRID + 52, y=63, z=(z - 1) * GRID + 52)
        assert pin["icon"] == "maps/builders/assets/marker_tower_red.png" and pin["anchor"] == dict(x=15, y=33)
        expected = paper.get(uid, fallback.get(uid, "Unknown owner"))
        names["Paper" if uid in paper else "cached" if uid in fallback else "unknown"] += 1
        assert pin["label"] == expected, "Owner label differs from local records"
        popup = re.fullmatch(r"<span style='[^']+'>(.*)</span>", pin["detail"])
        assert popup
        detail = f"Owner: <b>{expected}</b><br>Plot: {x};{z}"
        if uid in paper:
            date = r"\d{2}/\d{2}/\d{2}"
            assert re.fullmatch(re.escape(detail) + f"<br>First played: {date}<br>Last seen: {date}", popup[1])
            assert "01/01/70" not in pin["detail"]
        else:
            assert popup[1] == detail, "Missing dates must be omitted"
    counts = {361: (74, 285, 2), 372: (75, 291, 6), 4096: (1792, 2302, 2)}
    assert tuple(names[k] for k in ("Paper", "cached", "unknown")) == counts[len(cells)]

    holes = segments = mixed = 0
    remaining = set(shapes)
    for group in groups(cells):
        x, z = min(group, key=lambda p: (p[1], p[0]))
        key = f"shape::{x}:{z}:0"
        remaining.remove(key)
        shape = shapes[key]
        assert shape["shapeY"] == 63
        if len({cells[p][0] for p in group}) == 1:
            pin = pins[f":{x}:{z}"]
            assert shape["label"] == pin["label"] and shape["detail"] == pin["detail"]
        else:
            mixed += 1
            assert len(group) == 39 and shape["label"] == "Multiple owners"
            assert shape["detail"] == "Multiple owners<br>Merged plots: 39<br>Select a plot pin for details."
        edges = Counter()
        area = ring_area(shape["shape"], edges, len(group))
        area -= sum(ring_area(hole, edges, len(group)) for hole in shape["holes"])
        assert area == len(group) and edges == perimeter(group), "Outline or hole differs from plot storage"
        holes += len(shape["holes"])
        segments += edges.total()
    assert not remaining and holes == 2 and mixed == 1
    print(f"{len(pins)} pins {dict(names)}, {len(shapes)} outlines, {mixed} mixed, {holes} holes, {segments} edges")


def audit_private(data, cells):
    """Independently verify merged pins against stored claims, including holes and mixed owners."""
    pins, shapes = (data[key]["markers"] for key in ("poimarkers", "shapemarkers"))
    remaining_pins, remaining_shapes = set(pins), set(shapes)
    mixed = holes = 0
    for group in groups(cells):
        base = min(group, key=lambda p: (p[1], p[0]))
        x, z = base
        shape_id = f"shape::{x}:{z}:0"
        remaining_shapes.remove(shape_id)
        shape = shapes[shape_id]
        owners = {cells[p][0] for p in group}
        separate = len(owners) > 1
        holes += len(shape["holes"])
        mixed += separate
        for a, b in group if separate else [base]:
            key = f":{a}:{b}"
            remaining_pins.remove(key)
            pin = pins[key]
            point = pin["position"]
            assert point["y"] == 63
            # A hole or road has no owned cell center, even when it contains the centroid.
            choices = {(a, b)} if separate else group
            assert (point["x"], point["z"]) in {((cx - 1) * GRID + 52, (cz - 1) * GRID + 52)
                                                 for cx, cz in choices}
            expected = f"Plot: {a};{b}"
            if not separate and len(group) > 1:
                expected += f"<br>Merged plots: {len(group)}"
            assert pin["label"] == f"Plot {a};{b}"
            assert re.fullmatch(r"<span style='[^']+'>" + re.escape(expected) + "</span>", pin["detail"])
            if not separate:
                assert shape["label"] == pin["label"] and shape["detail"] == pin["detail"]
        if separate:
            assert shape["label"] == "Multiple owners"
            assert shape["detail"] == f"Multiple owners<br>Merged plots: {len(group)}<br>Select a plot pin for details."
    assert not remaining_pins and not remaining_shapes and mixed == 1 and holes == 2
    print(f"PASS {len(pins)} private pins inside owned cells, {len(shapes)} outlines, {mixed} mixed group, {holes} holes")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--full", action="store_true", help="Require all three populated modes on both builds")
    args = parser.parse_args()
    seen = set()
    private_builds = set()
    count = 0
    root = SERVERS / ("verification-" + RELEASE["releaseBuild"])
    for path in sorted(root.glob("[0-9]*/summary.json")):
        assert path.resolve() == path
        summary = json.loads(path.read_text())
        build, mode = summary["paper"].split("-")[-1], summary["mode"]
        assert build in BUILDS and mode in MODES and summary["artifact"] == ARTIFACT
        folder = SERVERS / summary["fixture"]
        assert folder.parent == SERVERS and folder.resolve() == folder
        assert re.fullmatch(re.escape(prefix(build) + "-" + mode) + r"(?:-[a-z0-9-]+)?", folder.name)
        verify(folder, build, mode, check_ports=False)
        assert summary["artifact_sha256"] == sha(folder / "plugins" / ARTIFACT)
        source = records(folder)
        assert len(source[0]) == (372 if mode == "coexistence" else 361)
        for number, run in enumerate(summary["runs"], 1):
            assert run["run"] == number and run["exit"] == 0
            snapshot = path.parent / f"run-{number}/markers.json"
            assert snapshot.resolve() == snapshot
            data = json.loads(snapshot.read_text())
            canonical = json.dumps(data, sort_keys=True, allow_nan=False).encode()
            assert hashlib.sha256(canonical).hexdigest() == run["marker_sha256"]
            print(f"Paper #{build} {mode} run {number}", end=" ")
            audit(data, *source)
            if summary.get("map_options") and number == 1:
                private = snapshot.with_name("merged-private.json")
                assert private.resolve() == private
                audit_private(json.loads(private.read_bytes()), source[0])
                private_builds.add(build)
            seen.add((build, mode))
            count += 1
    assert count, "No completed smoke test snapshots found"
    if args.full:
        assert private_builds == set(BUILDS), "Missing private merged snapshot on a Paper build"
        assert seen == {(build, mode) for build in BUILDS for mode in MODES}, "Incomplete fixture matrix"
    print(f"PASS {count} snapshots verified against local identities, ownership and geometry")


if __name__ == "__main__":
    main()
