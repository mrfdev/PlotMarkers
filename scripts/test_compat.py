"""Offline checks for the compatibility harness. No server, listener or credentials."""

from contextlib import redirect_stdout
import io
import unittest
from unittest.mock import patch
from uuid import UUID

from bedrock_probe import MAGIC, advertisement, frames, probe, settings
from economy_checks import verify_purchase
from fixture import SERVERS, providers
from fixture_client import Player


class LocalOnly(unittest.TestCase):
    def test_clients_reject_other_ports_and_names_before_opening_sockets(self):
        with patch("socket.socket") as udp, patch("socket.create_connection") as tcp:
            for port in (19132, 25565, 28816, 28989, 28992):
                self.assertRaises(AssertionError, probe, port)
            for port, name in [(25565, "MarkerGuest"), (28816, "Guest"), (28836, ".MarkerGuest")]:
                self.assertRaises(ValueError, Player, port, name)
            udp.assert_not_called()
            tcp.assert_not_called()
        self.assertRaises(SystemExit, providers, "90", "mix-stock")

    def test_bedrock_discovery_requires_a_matching_pong_and_protocol(self):
        game = b"MCPE;Lab;2259;26.71;0;2;"
        pong = b"\x1c" + bytes(16) + MAGIC + len(game).to_bytes(2, "big") + game
        self.assertEqual("26.71", advertisement(pong, bytes(8)))
        self.assertRaises(AssertionError, advertisement, pong, b"12345678")
        self.assertRaises(AssertionError, advertisement, pong[:-1], bytes(8))
        self.assertRaises(AssertionError, advertisement, pong.replace(b"2259", b"2258"), bytes(8))

    def test_bedrock_parser_rejects_split_truncated_and_wrong_settings(self):
        self.assertEqual([b"a", b"bc"], list(frames(bytes(4) + b"\0\0\x08a\0\0\x10bc")))
        for invalid in [b"\0\0\x10a", b"\x10\0\x08a", b"\0\0\x09ab"]:
            self.assertRaises(AssertionError, list, frames(bytes(4) + invalid))
        packet = b"\xfe\x0d\x8f\x01\0\x02" + bytes(9)
        self.assertEqual("ZLIB", settings(packet)["compression"])
        self.assertRaises(AssertionError, settings, b"\xfe\x06\x8f\x01\0\x02\0\0")
        self.assertRaises(AssertionError, settings, packet[:6] + b"\x01" + packet[7:])


class TransferEvidence(unittest.TestCase):
    def test_success_messages_cannot_substitute_for_exactly_one_durable_sale(self):
        seller, buyer = UUID(int=1), UUID(int=2)
        balances = [(str(seller), "MarkerTester", 125), (str(buyer), "MarkerGuest", 75)]
        sale = [(str(buyer), 0)]
        work = SERVERS / "synthetic-compat-test"
        with patch("pathlib.Path.is_file", return_value=True), patch("economy_checks._rows") as rows:
            rows.side_effect = [balances, sale]
            with redirect_stdout(io.StringIO()):
                verify_purchase(work, seller, buyer)
            for funds, owners in [
                (balances, [(str(seller), 0)]), (balances, [(str(buyer), 1)]),
                (balances, sale * 2), (balances * 2, sale),
                ([(str(seller), "MarkerTester", 150), (str(buyer), "MarkerGuest", 50)], sale),
                ([(str(buyer), "MarkerTester", 125), (str(seller), "MarkerGuest", 75)], sale),
            ]:
                with self.subTest(funds=funds, owners=owners):
                    rows.side_effect = [funds, owners]
                    self.assertRaises(AssertionError, verify_purchase, work, seller, buyer)


if __name__ == "__main__":
    unittest.main()
