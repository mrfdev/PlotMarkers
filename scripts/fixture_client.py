"""Small protocol 779 client for the local, uncompressed offline gameplay and purchase fixtures."""

import io
import socket
import struct
import threading
import uuid


def number(value):
    encoded = bytearray()
    while value >= 128:
        encoded.append(128 | (value & 127))
        value >>= 7
    return bytes(encoded) + bytes([value])


def read_number(source):
    value = 0
    for shift in range(0, 35, 7):
        byte = source.read(1)
        if not byte:
            raise EOFError
        value |= (byte[0] & 127) << shift
        if byte[0] < 128:
            return value
    raise ValueError("Invalid packet integer")


def string(value):
    data = value.encode("utf-8")
    return number(len(data)) + data


class Player:
    def __init__(self, port, name):
        if port not in (28808, 28828, 28816, 28836) or name not in ("MarkerTester", "MarkerGuest"):
            raise ValueError("Only isolated synthetic players and gameplay fixture ports are allowed")
        self.name = name
        self.socket = socket.create_connection(("127.0.0.1", port), timeout=45)
        self.stream = self.socket.makefile("rb")
        self.lock = threading.Lock()
        self.ready = threading.Event()
        self.messages = []
        self.suggestions = []
        self.failure = None
        self.position = (0.0,) * 5
        self.thread = threading.Thread(target=self.listen, daemon=True)
        self.thread.start()

    def send(self, packet, payload=b""):
        frame = number(packet) + payload
        with self.lock:
            self.socket.sendall(number(len(frame)) + frame)

    def receive(self):
        size = read_number(self.stream)
        if not 0 < size <= 8 * 1024 * 1024:
            raise ValueError("Invalid fixture frame size")
        data = self.stream.read(size)
        if len(data) != size:
            raise EOFError
        packet = io.BytesIO(data)
        return read_number(packet), packet

    def listen(self):
        try:
            self.send(0, number(779) + string("127.0.0.1") + struct.pack(">HB", self.socket.getpeername()[1], 2))
            self.send(0, string(self.name) + uuid.uuid4().bytes)
            while True:
                kind, data = self.receive()
                if kind == 2:
                    self.send(3)
                    break
                if kind == 6:
                    self.send(5)
                elif kind == 4:
                    self.send(2, number(read_number(data)) + b"\x00")
                else:
                    raise RuntimeError(f"Unexpected login response {kind}")
            self.send(0, string("en_us") + bytes((2, 0, 1, 127, 1, 0, 0, 0)))
            while True:
                kind, data = self.receive()
                if kind == 3:
                    self.send(3)
                    break
                if kind == 2:
                    raise RuntimeError("Configuration disconnected")
                if kind in (4, 5):
                    self.send(kind, data.read())
                elif kind == 9:
                    self.send(6, data.read(16) + number(1))
                elif kind == 15:
                    self.send(7, b"\x00")
                elif kind == 20:
                    self.send(9)
            while True:
                kind, data = self.receive()
                if kind == 125:
                    self.messages.append(data.read())
                elif kind == 16:
                    self.suggestions.append(data.read())
                elif kind == 74:
                    teleport = read_number(data)
                    x, y, z, _, _, _, yaw, pitch, flags = struct.unpack(">6dffI", data.read())
                    self.position = tuple(v + (self.position[i] if flags & (1 << i) else 0)
                                          for i, v in enumerate((x, y, z, yaw, pitch)))
                    self.send(0, number(teleport) + struct.pack(">3d2f", *self.position))
                    if not self.ready.is_set():
                        self.send(44)
                        self.ready.set()
                elif kind == 46:
                    self.send(28, data.read())
                elif kind == 63:
                    self.send(45, data.read())
                elif kind == 12:
                    self.send(11, struct.pack(">f", 2))
                elif kind == 33:
                    return
        except (OSError, EOFError, ValueError, RuntimeError, struct.error) as error:
            self.failure = error

    def command(self, value):
        self.send(7, string(value))

    def complete(self, value):
        self.send(15, number(1) + string(value))

    def close(self):
        try:
            self.socket.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
        self.thread.join(timeout=3)
        self.stream.close()
        self.socket.close()
