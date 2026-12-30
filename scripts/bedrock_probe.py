"""Loopback Bedrock client. Stop at NetworkSettings, before Login or player identity."""

import os
import socket
import struct
import time

HOST = "127.0.0.1"
PORTS = (28990, 28991)
MAGIC = bytes.fromhex("00ffff00fefefefefdfdfdfd12345678")
PROTOCOL = 2259  # Bedrock 26.70–26.71, Geyser 2.13.0 b1354.


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def timestamp():
    return struct.pack(">Q", time.time_ns() // 1_000_000)


def advertisement(packet, sent):
    require(packet.startswith(b"\x1c" + sent) and packet[17:33] == MAGIC and len(packet) >= 35,
            "Unexpected RakNet unconnected pong")
    length = int.from_bytes(packet[33:35], "big")
    fields = packet[35:].decode("utf-8").split(";")
    require(length == len(packet) - 35 and len(fields) >= 6 and fields[0] == "MCPE",
            "Invalid Bedrock advertisement")
    require(fields[2] == str(PROTOCOL) and fields[3] in ("26.70", "26.71"),
            "Unexpected advertised Bedrock protocol or version")
    return fields[3]


def frames(packet):
    # RakNet 11 datagram, followed by one or more encapsulated frames.
    offset = 4
    while offset < len(packet):
        require(len(packet) - offset >= 3, "Truncated RakNet frame header")
        flags, bits = struct.unpack_from(">BH", packet, offset)
        require(not flags & 0x10 and bits > 0 and not bits % 8, "Unexpected split or unaligned frame")
        # Header lengths for unreliable, sequenced, reliable and ordered delivery.
        offset += 3 + (0, 7, 3, 7, 10, 0, 3, 7)[flags >> 5]
        end = offset + bits // 8
        require(end <= len(packet), "Truncated RakNet frame")
        yield packet[offset:end]
        offset = end


def settings(payload):
    # The uncompressed batch has one packet, with a one-byte length and
    # a two-byte unsigned varint packet ID (NetworkSettings = 143).
    # Protocol 2259 includes throttle fields and the SCTP profile after compression.
    require(len(payload) == 15 and payload[0] == 0xfe and payload[1] == len(payload) - 2
            and payload[2:4] == b"\x8f\x01", "Expected Bedrock NetworkSettings")
    threshold, algorithm = struct.unpack_from("<HH", payload, 4)
    require((threshold, algorithm) == (512, 0), "Unexpected Geyser compression settings")
    return {"protocol": PROTOCOL, "compression": "ZLIB", "threshold": threshold}


def request():
    return b"\xfe\x06\xc1\x01" + struct.pack(">I", PROTOCOL)


def probe(port):
    """Use a fixed source port so the fixture can allow only local UDP replies."""
    require(port in PORTS, "Only the isolated PlotMarkers Bedrock ports are allowed")
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as client:
        client.bind((HOST, port + 100))
        client.connect((HOST, port))
        client.settimeout(5)
        guid = os.urandom(8)  # Ephemeral RakNet transport ID, never a player UUID.
        sent = timestamp()
        client.send(b"\x01" + sent + MAGIC + guid)
        pong = client.recv(4096)
        version = advertisement(pong, sent)
        server = pong[9:17]

        # OpenConnectionRequest1/2. Account for the IPv4 and UDP headers.
        address = b"\x04\x80\xff\xff\xfe" + struct.pack(">H", port)
        client.send((b"\x05" + MAGIC + b"\x0b").ljust(1200 - 28, b"\x00"))
        first = client.recv(4096)
        require(first.startswith(b"\x06" + MAGIC + server) and len(first) in (28, 32),
                "Expected RakNet OpenConnectionReply1")
        require((first[25], len(first)) in ((0, 28), (1, 32)), "Unexpected RakNet reply layout")
        cookie = first[26:30] + b"\x00" if first[25] else b""
        client.send(b"\x07" + MAGIC + cookie + address + first[-2:] + guid)
        second = client.recv(4096)
        require(second.startswith(b"\x08" + MAGIC + server), "Expected RakNet OpenConnectionReply2")

        def send(sequence, payload):
            # One reliable ordered frame per datagram, all on channel zero.
            index = sequence.to_bytes(3, "little")
            header = b"\x84" + index + struct.pack(">BH", 0x60, len(payload) * 8)
            client.send(header + index + index + b"\x00" + payload)

        def receive(expected):
            deadline = time.monotonic() + 5
            while time.monotonic() < deadline:
                packet = client.recv(4096)
                if len(packet) < 4 or packet[0] & 0xe0 != 0x80:
                    continue  # ACK or NACK.
                client.send(b"\xc0\x00\x01\x01" + packet[1:4])
                for payload in frames(packet):
                    if payload[0] == expected:
                        return payload
                    require(payload[0] != 0x15, "RakNet connection closed before settings")
            raise TimeoutError(f"Missing RakNet packet {expected:#x}")

        send(0, b"\x09" + guid + timestamp() + b"\x00")
        accepted = receive(0x10)
        require(len(accepted) >= 26, "Truncated ConnectionRequestAccepted")
        local = b"\x04\x80\xff\xff\xfe\x00\x00"
        send(1, b"\x13" + address + local * 20 + accepted[-16:-8] + timestamp())
        # RequestNetworkSettings = 193. No Login packet or credentials follow.
        send(2, request())
        negotiated = settings(receive(0xfe))
        send(3, b"\x15")
        return {"version": version, **negotiated}
