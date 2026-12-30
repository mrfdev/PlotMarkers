#!/usr/bin/env python3
"""Generate synthetic offline PlotSquared claims and identity records under servers/."""

import argparse
from contextlib import closing
from datetime import datetime, timezone
import gzip
import json
import os
from pathlib import Path
import sqlite3
import struct
from uuid import UUID

from fixture import SERVERS, require

# PlotSquared 7.6.1 test schema. Include the empty tables so a server boot can be
# checked for *any* changes to the logical records, including new tables.
SCHEMA = """
CREATE TABLE plot (
    id INTEGER PRIMARY KEY AUTOINCREMENT, plot_id_x INT NOT NULL, plot_id_z INT NOT NULL,
    owner VARCHAR(45) NOT NULL, world VARCHAR(45) NOT NULL, timestamp timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE plot_settings (
    plot_plot_id INT PRIMARY KEY NOT NULL, biome VARCHAR(45) DEFAULT 'FOREST', rain INT DEFAULT 0,
    custom_time TINYINT DEFAULT 0, time INT DEFAULT 8000, deny_entry TINYINT DEFAULT 0, alias VARCHAR(50),
    merged INT, position VARCHAR(50) NOT NULL DEFAULT 'DEFAULT'
);
CREATE TABLE plot_denied (plot_plot_id INT NOT NULL, user_uuid VARCHAR(40) NOT NULL);
CREATE TABLE plot_helpers (plot_plot_id INT NOT NULL, user_uuid VARCHAR(40) NOT NULL);
CREATE TABLE plot_trusted (plot_plot_id INT NOT NULL, user_uuid VARCHAR(40) NOT NULL);
CREATE TABLE plot_comments (world TEXT NOT NULL, hashcode INT NOT NULL, comment TEXT NOT NULL,
    inbox TEXT NOT NULL, timestamp INT NOT NULL, sender TEXT NOT NULL);
CREATE TABLE plot_rating (plot_plot_id INT NOT NULL, rating INT NOT NULL, player TEXT NOT NULL);
CREATE TABLE cluster (id INTEGER PRIMARY KEY AUTOINCREMENT, pos1_x INT NOT NULL, pos1_z INT NOT NULL,
    pos2_x INT NOT NULL, pos2_z INT NOT NULL, owner TEXT NOT NULL, world TEXT NOT NULL,
    timestamp timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE cluster_helpers (cluster_id INT NOT NULL, user_uuid TEXT NOT NULL);
CREATE TABLE cluster_invited (cluster_id INT NOT NULL, user_uuid TEXT NOT NULL);
CREATE TABLE cluster_settings (cluster_id INT PRIMARY KEY NOT NULL, biome TEXT DEFAULT 'FOREST',
    rain INT DEFAULT 0, custom_time TINYINT DEFAULT 0, time INT DEFAULT 8000, deny_entry TINYINT DEFAULT 0,
    alias TEXT, position TEXT NOT NULL DEFAULT 'DEFAULT');
CREATE TABLE player_meta (meta_id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, key TEXT NOT NULL, value BLOB NOT NULL);
CREATE TABLE plot_flags (id INTEGER PRIMARY KEY AUTOINCREMENT, plot_id INT NOT NULL, flag TEXT, value TEXT,
    FOREIGN KEY(plot_id) REFERENCES plot(id) ON DELETE CASCADE, UNIQUE(plot_id, flag));
"""

# Allocate independent synthetic UUIDs by slot. No names are used as identity inputs.
# Independent Floodgate-shaped test identity for compat and mix. Never a login or permission target.
PREFIXED = "00000000-0000-0000-0009-0123456789ab"
PAPER, CACHED, UNKNOWN = 0, 64, 256
SIZES = {"smoke": (361, 114), "coexistence": (372, 119), "scale": (4096, 3019)}


def identity(slot):
    return str(UUID(int=0x9a6e57a0a210430d9157000000000000 + slot))


def owner_name(slot):
    return f"ScaleUser{slot:03d}"


def rectangle(x, z, width, height, owner):
    return {(x + i, z + j): owner for j in range(height) for i in range(width)}


def properties(profile):
    # Shared irregular cases. The rings have unclaimed centers, and only the
    # 39-cell block has multiple owners, so it always needs separate pins.
    mixed = rectangle(100, 64, 13, 3, CACHED)
    mixed[112, 66] = CACHED + 1
    yield mixed
    for x in (100, 104):
        ring = rectangle(x, 70, 3, 3, CACHED)
        del ring[x + 1, 71]
        yield ring
    yield rectangle(110, 70, 2, 1, UNKNOWN)
    if profile == "scale":
        # Leave spawn and the real claim/merge/delete test corridor empty.
        yield rectangle(64, 64, 32, 32, PAPER)
        yield rectangle(64, 148, 2, 1, CACHED)
        for i in range(3013):
            yield {(64 + i % 64, 100 + i // 64): i % UNKNOWN}
    else:
        # Keep the existing browser, identity, geometry and privacy assertions.
        rows = [(PAPER, 1)] * 2 + [(PAPER, 3)] * 24 + [(CACHED, 3)] * 62 + [(CACHED, 2)] * 22
        if profile == "coexistence":
            rows += [(PAPER, 1), (CACHED, 3), (CACHED, 3), (UNKNOWN, 2), (UNKNOWN, 2)]
        for i, (owner, width) in enumerate(rows):
            yield rectangle(1 + 3 * (i % 10), 1 + i // 10, width, 1, owner)


def claims(profile):
    cells = {}
    groups = list(properties(profile))
    for group in groups:
        for (x, z), slot in group.items():
            require((x, z) not in cells, "Duplicate synthetic claim")
            # Reciprocal PlotSquared merge flags in north, east, south, west order.
            flags = sum(bit for dx, dz, bit in ((0, -1, 8), (1, 0, 4), (0, 1, 2), (-1, 0, 1))
                        if (x + dx, z + dz) in group)
            cells[x, z] = identity(slot), flags
    require((len(cells), len(groups)) == SIZES[profile], "Unexpected synthetic dataset size")
    return cells


def player_data(name):
    """Minimal 26.4.1 offline NBT for Paper name and date lookups."""
    def string(value):
        return struct.pack(">H", len(value)) + value.encode("ascii")

    first = struct.pack(">q", 1704110400000)
    last = struct.pack(">q", 1735732800000)
    data = (b"\x0a\x00\x00" + b"\x03" + string("DataVersion") + struct.pack(">i", 5141)
            + b"\x0a" + string("bukkit") + b"\x04" + string("firstPlayed") + first
            + b"\x04" + string("lastPlayed") + last + b"\x08" + string("lastKnownName") + string(name) + b"\x00"
            + b"\x0a" + string("Paper") + b"\x04" + string("LastSeen") + last + b"\x00\x00")
    return gzip.compress(data, mtime=0)


def generate(directory, profile):
    directory = directory.absolute()
    require(directory.resolve() == directory and SERVERS in directory.parents, "Choose a directory below servers/")
    plots = directory / "plugins/PlotSquared"
    players = directory / "spawn/players/data"
    claims_db, cache_db, paper_cache = plots / "storage.db", plots / "user_cache.db", directory / "usercache.json"
    cells = claims(profile)
    # Paper writes the instant back in local time. Match its representation so
    # a shutdown without logins leaves this file byte-identical.
    expiry = datetime(2099, 1, 1, tzinfo=timezone.utc).astimezone().strftime("%Y-%m-%d %H:%M:%S %z")
    paper = [{"uuid": identity(i), "name": owner_name(i), "expiresOn": expiry}
             for i in range(CACHED)]
    files = [claims_db, cache_db, paper_cache] + [players / (u["uuid"] + ".dat") for u in paper]
    for path in files:
        require(path.resolve() == path and not path.exists(), f"Refusing existing or linked file: {path}")
    for path in (claims_db, cache_db):
        for suffix in ("-wal", "-shm", "-journal"):
            sidecar = Path(str(path) + suffix)
            require(not sidecar.exists() and not sidecar.is_symlink(), "Unexpected SQLite sidecar")
    plots.mkdir(parents=True, exist_ok=True)
    players.mkdir(parents=True, exist_ok=True)
    for path in files:
        path.touch(exist_ok=False)
    with closing(sqlite3.connect(claims_db)) as db, db:
        db.executescript(SCHEMA)
        for (x, z), (uid, flags) in cells.items():
            row = db.execute("""INSERT INTO plot (plot_id_x,plot_id_z,owner,world,timestamp)
                                VALUES (?,?,?,'builders','2025-01-01 12:00:00')""", (x, z, uid))
            db.execute("INSERT INTO plot_settings (plot_plot_id, merged) VALUES (?,?)", (row.lastrowid, flags))
    with closing(sqlite3.connect(cache_db)) as db, db:
        db.execute("CREATE TABLE usercache (uuid VARCHAR(32) PRIMARY KEY NOT NULL, username VARCHAR(32) NOT NULL)")
        # PlotSquared initializes this wildcard even in an empty test world.
        db.execute("INSERT INTO usercache VALUES ('00000001-0001-0003-0003-000000000007','*')")
        db.executemany("INSERT INTO usercache VALUES (?,?)", [(identity(i), owner_name(i)) for i in range(UNKNOWN)])
    paper_cache.write_text(json.dumps(paper, separators=(",", ":")))
    for user in paper:
        (players / (user["uuid"] + ".dat")).write_bytes(player_data(user["name"]))
    print(f"{profile}: {len(cells)} claims, {SIZES[profile][1]} properties in {directory}")


if __name__ == "__main__":
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--profile", choices=SIZES, required=True)
    args = parser.parse_args()
    generate(args.directory, args.profile)
