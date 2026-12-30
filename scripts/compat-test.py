#!/usr/bin/env python3
"""Check an actual Paper name change, distinct prefixed owner and Vault transfer."""

import argparse
from contextlib import closing
import json
import os
import runpy
import sqlite3
import time
from uuid import UUID

from economy_checks import purchase, verify_purchase
from fixture import ARTIFACT, BUILDS, RELEASE, ROOT, SERVERS, prefix, sha, verify
from scale_data import SCHEMA, PREFIXED

gameplay = runpy.run_path(str(ROOT / "scripts/gameplay-test.py"))
OWNER, GUEST = gameplay["OWNER"], gameplay["GUEST"]
OLD = "BeforeRename"


def seed(work, build):
    """Reuse only the two UUIDs assigned by the matching synthetic gameplay run."""
    source = SERVERS / (prefix(build) + "-gameplay")
    verify(source, build, "gameplay", check_ports=False)
    rows = json.loads((source / "usercache.json").read_text())
    ids = {p["name"]: str(UUID(p["uuid"])) for p in rows}
    assert len(rows) == 2 and ids.keys() == {GUEST, OWNER} and len(set(ids.values()) | {PREFIXED}) == 3
    plots = work / "plugins/PlotSquared"
    for path in (work / "spawn", work / "usercache.json", plots / "storage.db", plots / "user_cache.db"):
        assert not path.exists(), "Use a fresh compatibility fixture"
    records = [(ids[GUEST], OLD), (PREFIXED, "." + GUEST)]
    (work / "usercache.json").write_text(json.dumps([
        {"name": OLD, "uuid": ids[GUEST], "expiresOn": "2099-01-01 01:00:00 +0100"}]))
    with closing(sqlite3.connect(plots / "storage.db")) as db, db:
        db.executescript(SCHEMA)
        for x, (uid, _) in enumerate(records, 9):
            row = db.execute("INSERT INTO plot (plot_id_x,plot_id_z,owner,world) VALUES (?,9,?,'builders')", (x, uid))
            db.execute("INSERT INTO plot_settings(plot_plot_id,merged) VALUES(?,0)", (row.lastrowid,))
    with closing(sqlite3.connect(plots / "user_cache.db")) as db, db:
        db.execute("CREATE TABLE usercache(uuid VARCHAR(36) PRIMARY KEY NOT NULL,username VARCHAR(32) NOT NULL)")
        db.executemany("INSERT INTO usercache VALUES(?,?)", records)
    return ids


def check(session, expected, ids):
    data = session.markers(expected, expected)
    for layer in ("poimarkers", "shapemarkers"):
        rendered = json.dumps(data[layer])
        assert all(uid not in rendered and UUID(uid).hex not in rendered for uid in (*ids.values(), PREFIXED))
        if OLD not in expected.values():
            assert OLD not in rendered


def privacy(session, expected):
    config = session.work / "plugins/PlotMarkers/config.yml"
    original = config.read_bytes()
    try:
        config.write_bytes(original + b"""
    show-owner-name: false
    show-first-played: false
    show-last-seen: false
""")
        session.command("plotmarkers reload", "Reload complete.")
        def private():
            data = session.layers()
            if not data:
                return False
            for key in ("poimarkers", "shapemarkers"):
                group = list(data[key]["markers"].values())
                if sorted((m["label"], gameplay["rows_of"](m)) for m in group) != sorted(
                        ("Plot " + cell, ["Plot: " + cell]) for cell in expected):
                    return False
            return True
        session.wait(private, "private labels and popups after rename and sale")
    finally:
        config.write_bytes(original)
    session.command("plotmarkers reload", "Reload complete.")
    # BlueMap can still serve the private response briefly after plugin reload.
    def restored():
        data = session.layers()
        return data and all(len(data[key]["markers"]) == len(expected) and
                            all("Owner: <b>" in m["detail"] for m in data[key]["markers"].values())
                            for key in ("poimarkers", "shapemarkers"))
    session.wait(restored, "public owner fields restored")


def exercise(session):
    ids = seed(session.work, session.build)
    expected = {"9;9": OLD, "10;9": "." + GUEST}
    with session.run("compat"):
        assert "[Vault][Economy] CMI Economy hooked." in session.log()
        check(session, expected, ids)
        buyer = session.join(GUEST)
        assert session.server_uuid(GUEST) == ids[GUEST]
        session.wait(lambda: "formerly known as " + OLD in session.log(), "Paper recognized the rename")
        expected["9;9"] = GUEST
        check(session, expected, ids)
        seller = session.join(OWNER)
        assert session.server_uuid(OWNER) == ids[OWNER]
        for player in (seller, buyer):
            session.command("op " + player.name, "operator")
        purchase(session, seller, buyer)
        expected["1;1"] = GUEST
        check(session, expected, ids)
        privacy(session, expected)
        check(session, expected, ids)
    verify_purchase(session.work, ids[OWNER], ids[GUEST])
    ownership = {"1;1": ids[GUEST], "9;9": ids[GUEST], "10;9": PREFIXED}
    assert session.database() == ownership
    session.await_release("compat")
    with session.run("restart"):
        check(session, expected, ids)
    assert session.database() == ownership
    verify_purchase(session.work, ids[OWNER], ids[GUEST])


def main():
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--paper-build", choices=BUILDS, required=True)
    parser.add_argument("--suffix", default="")
    args = parser.parse_args()
    build = args.paper_build
    work = SERVERS / (prefix(build) + "-compat" + ("-" + args.suffix if args.suffix else ""))
    verify(work, build, "compat")
    results = SERVERS / ("verification-" + RELEASE["releaseBuild"]) / f"compat-{build}-{time.time_ns()}"
    results.mkdir(parents=True)
    session = gameplay["Session"](work, build, results)
    exercise(session)
    result = {"build": build, "sha256": sha(work / "plugins" / ARTIFACT), "checks": session.checks,
              "purchase": "verified by server UUID after shutdown"}
    (results / "summary.json").write_text(json.dumps(result, indent=2) + "\n")
    print("PASS", results, flush=True)


if __name__ == "__main__":
    main()
