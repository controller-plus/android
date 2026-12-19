#!/usr/bin/env python3
"""Disposable loopback TLS WebSocket fixture for ReviewerRealTransportInstrumentation.

No packages or private service are required. Certificates are generated in the supplied
QA directory, never the source tree. The phone reaches it with adb reverse.
"""
import argparse
import base64
from datetime import datetime, timedelta, timezone
import hashlib
import json
from pathlib import Path
import signal
import ssl
import struct
import subprocess
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--directory", type=Path, required=True)
    args = parser.parse_args()
    directory = args.directory.resolve()
    directory.mkdir(parents=True, exist_ok=True)
    key, cert = directory / "key.pem", directory / "cert.pem"
    # A freshly booted emulator can lag the host clock. Keep normal certificate
    # validity checks enabled and issue this disposable fixture five minutes earlier.
    began = (datetime.now(timezone.utc) - timedelta(minutes=5)).strftime("%Y%m%d%H%M%SZ")
    subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-not_before", began,
                    "-keyout", str(key), "-out", str(cert), "-days", "2", "-subj", "/CN=localhost",
                    "-addext", "subjectAltName=DNS:localhost,IP:127.0.0.1",
                    "-addext", "extendedKeyUsage=serverAuth"], check=True,
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    key.chmod(0o600)
    der = ssl.PEM_cert_to_DER_cert(cert.read_text())
    config = {"fingerprint": hashlib.sha256(der).hexdigest(), "port": 49131}
    desktop = json.loads((Path(__file__).resolve().parents[1] / "app/src/test/resources/desktop-protocol.json").read_text())
    lock = threading.RLock()
    clients, pending, events = [], [], []

    def log(row):
        with lock:
            events.append(row)
            with (directory / "events.jsonl").open("a") as out:
                out.write(json.dumps(row) + "\n")

    def broadcast(kind, **values):
        with lock:
            for client in list(clients):
                client.frame({"v": 1, "type": kind, **values})

    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, *_):
            pass

        def raw(self, data, opcode=1):
            try:
                with lock:
                    length = len(data)
                    header = bytes([0x80 | opcode])
                    header += bytes([length]) if length < 126 else b"\x7e" + struct.pack("!H", length)
                    self.wfile.write(header + data)
                    self.wfile.flush()
            except (OSError, ValueError):
                pass

        def frame(self, value):
            self.raw(json.dumps(value).encode())

        def websocket(self):
            accept = base64.b64encode(hashlib.sha1((self.headers["Sec-WebSocket-Key"] +
                "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()).decode()
            self.send_response(101)
            self.send_header("Upgrade", "websocket")
            self.send_header("Connection", "Upgrade")
            self.send_header("Sec-WebSocket-Accept", accept)
            self.end_headers()
            with lock:
                clients.append(self)
            log({"event": "tls-connected"})
            try:
                while True:
                    header = self.rfile.read(2)
                    if len(header) != 2:
                        break
                    opcode, length = header[0] & 15, header[1] & 127
                    if length == 126:
                        length = struct.unpack("!H", self.rfile.read(2))[0]
                    elif length == 127:
                        length = struct.unpack("!Q", self.rfile.read(8))[0]
                    if length > 262144:
                        break
                    mask = self.rfile.read(4) if header[1] & 128 else None
                    data = self.rfile.read(length)
                    if len(data) != length:
                        break
                    if mask:
                        data = bytes(b ^ mask[i % 4] for i, b in enumerate(data))
                    if opcode == 8:
                        self.raw(data, 8)
                        log({"event": "tls-closed", "code": struct.unpack("!H", data[:2])[0] if len(data) >= 2 else 1000})
                        break
                    if opcode == 9:
                        self.raw(data, 10)
                    elif opcode == 2:
                        log({"event": "binary-input", "bytes": list(data)})
                    elif opcode == 1:
                        value = json.loads(data)
                        kind = value.get("type")
                        if kind == "hello":
                            if value.get("pairing") != {"id": "integration-native", "secret": "s" * 43}:
                                self.raw(struct.pack("!H", 4003), 8)
                                continue
                            with lock:
                                pending.append(self)
                            log({"event": "candidate-hello"})
                        elif kind == "ping":
                            self.frame({"v": 1, "type": "pong", "at": value.get("at")})
                        else:
                            log({"event": "client-frame", "type": kind, "name": value.get("event")})
            except (OSError, ValueError, struct.error):
                pass
            finally:
                with lock:
                    if self in clients:
                        clients.remove(self)
                    if self in pending:
                        pending.remove(self)
                self.close_connection = True

        def do_GET(self):
            if self.headers.get("Upgrade", "").lower() == "websocket":
                self.websocket()
                return
            url = urlparse(self.path)
            result = {"ok": True}
            if url.path == "/config":
                result = config
            elif url.path == "/reset":
                with lock:
                    for client in list(clients):
                        client.raw(struct.pack("!H", 1001), 8)
                    clients.clear()
                    pending.clear()
                    events.clear()
            elif url.path == "/state":
                with lock:
                    result = {"pending": len(pending), "open": len(clients), "events": list(events)}
            elif url.path == "/release":
                broadcast("welcome", role="player", playerId="p1", wire=1, features=["input-time"],
                          handoff=True, handoffDrain="local-tls", pairingCode="TEST CODE")
            elif url.path == "/ack":
                broadcast("handoff")
            elif url.path == "/private":
                broadcast("view", view={"kind": "surface", "surface": {"v": 1, "id": "integration-private",
                    "root": {"type": "column", "children": [{"type": "lcd", "text": "INTEGRATION PRIVATE CARD", "secret": True},
                    {"type": "keys", "columns": 1, "keys": [{"id": "hold", "label": "A", "button": 0}]}]}}})
            elif url.path == "/error":
                log({"event": "server-J1-error"})
                broadcast("error", code="waiting_approval", pairingCode="TEST CODE")
            elif url.path == "/close":
                query = parse_qs(url.query)
                data = struct.pack("!H", int(query["code"][0])) + query.get("reason", [""])[0].encode()
                with lock:
                    for client in list(clients):
                        client.raw(data, 8)
            elif url.path == "/desktop-waiting":
                broadcast("approval", pairingCode="TEST CODE")
                broadcast("state", room=desktop["state"]["room"], game=None, tier="local")
                broadcast("view", view=desktop["view"])
            elif url.path == "/desktop-placeholder":
                view = {k: v for k, v in desktop["view"].items() if k != "hint"}
                broadcast("state", room={"players": [{"id": "p1"}]})
                broadcast("view", view=view)
            elif url.path == "/desktop-admitted":
                room = json.loads(json.dumps(desktop["state"]["room"]))
                room["players"][0]["approved"] = True
                broadcast("state", room=room, game=None, tier="local")
                broadcast("view", view={**desktop["view"], "hint": "Ready"})
            else:
                result = {"error": "unknown fixture route"}
            data = json.dumps(result).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

    tls = ThreadingHTTPServer(("127.0.0.1", 49131), Handler)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(cert, key)
    tls.socket = context.wrap_socket(tls.socket, server_side=True)
    control = ThreadingHTTPServer(("127.0.0.1", 49132), Handler)
    threading.Thread(target=tls.serve_forever, daemon=True).start()
    threading.Thread(target=control.serve_forever, daemon=True).start()
    print("Loopback TLS/control fixtures ready on 49131/49132.", flush=True)
    try:
        signal.pause()
    finally:
        control.server_close()
        tls.server_close()


if __name__ == "__main__":
    main()
