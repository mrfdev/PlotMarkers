"""Real PlotSquared and Vault/CMI purchase checks for the disposable builders fixture."""

from contextlib import closing
from pathlib import Path
import sqlite3
from uuid import UUID

from fixture import SERVERS

if not __debug__:
    raise SystemExit("Assertions are required for verification")


def _owner(session, name):
    def read():
        data = session.layers()
        if not data:
            return False
        for layer, key in (("poimarkers", ":1:1"), ("shapemarkers", "shape::1:1:0")):
            markers = data[layer]["markers"]
            matches = {k for k, m in markers.items()
                       if "Plot: 1;1" in m["detail"].removesuffix("</span>").split("<br>")}
            if matches != {key}:
                return False
            marker = markers[key]
            if marker["label"] != name or f"Owner: <b>{name}</b>" not in marker["detail"]:
                return False
        return data["poimarkers"]["markers"][":1:1"]["position"] == {"x": 52, "y": 63, "z": 52}

    session.wait(read, f"plot 1;1 pin and outline both belong to {name}")


def purchase(session, seller, buyer):
    """Use two online synthetic accounts starting at 100 each and a free initial claim."""
    assert (seller.name, buyer.name) == ("MarkerTester", "MarkerGuest")
    session.move(seller, 50)
    session.claim(seller)
    session.move(seller, 50)  # PlotSquared can teleport a new owner onto the road.
    session.move(buyer, 50)
    _owner(session, seller.name)

    session.send(seller, "plot flag set price 150", b"has been added successfully")
    session.send(buyer, "plot buy", b"cannot afford to buy this plot")
    _owner(session, seller.name)

    session.send(seller, "plot flag set price 25", b"has been added successfully")
    before_sale = len(seller.messages)
    before_buy = len(buyer.messages)
    buyer.command("plot buy")
    answer = session.wait(lambda: next((msg for msg in buyer.messages[before_buy:]
                                       if b"successfully claimed" in msg or b"Are you sure" in msg), None),
                          "funded purchase accepted or awaiting confirmation")
    if b"Are you sure" in answer:
        session.send(buyer, "plot confirm", b"successfully claimed")
    session.wait(lambda: any(b"has been sold to" in msg for msg in seller.messages[before_sale:]),
                 "seller received purchase notification")
    _owner(session, buyer.name)
    session.send(buyer, "plot buy", b"cannot buy your own plot")
    _owner(session, buyer.name)


def _rows(path, sql, params):
    assert path.resolve() == path and path.is_file()
    assert not any(Path(str(path) + suffix).exists() for suffix in ("-wal", "-journal")), "Use a stopped fixture"
    with closing(sqlite3.connect(path.as_uri() + "?mode=ro&immutable=1", uri=True)) as db:
        assert db.execute("PRAGMA quick_check").fetchone() == ("ok",)
        return db.execute(sql, params).fetchall()


def verify_purchase(work, seller_uuid, buyer_uuid):
    """Verify both sides of the transfer by server UUID after a clean stop."""
    assert work.parent == SERVERS and work.resolve() == work and (work / ".plotmarkers-fixture").is_file()
    seller, buyer = UUID(str(seller_uuid)), UUID(str(buyer_uuid))
    assert seller != buyer
    rows = _rows(work / "plugins/CMI/cmi.sqlite.db", """
        SELECT player_uuid, username, Balance FROM users
        WHERE lower(replace(player_uuid, '-', '')) IN (?, ?) OR lower(username) IN (?, ?)
        """, (seller.hex, buyer.hex, "markertester", "markerguest"))
    assert len(rows) == 2 and {UUID(uid): (name, balance) for uid, name, balance in rows} == {
        seller: ("MarkerTester", 125), buyer: ("MarkerGuest", 75)
    }, "Expected exactly one 25-unit transfer between the two server UUIDs"

    rows = _rows(work / "plugins/PlotSquared/storage.db", """
        SELECT p.owner, EXISTS(SELECT 1 FROM plot_flags f WHERE f.plot_id = p.id AND lower(f.flag) = ?)
        FROM plot p WHERE p.world = ? AND p.plot_id_x = ? AND p.plot_id_z = ?
        """, ("price", "builders", 1, 1))
    assert len(rows) == 1 and UUID(rows[0][0]) == buyer and not rows[0][1], "Wrong buyer or stale sale price"
    print("PASS one durable transfer, buyer UUID, cleared price and exact CMI balances", flush=True)
