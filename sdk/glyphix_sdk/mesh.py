"""Explicit local Live Mesh viewer transport. No credentials, capture, or hardware."""
from __future__ import annotations

from collections import deque
import base64
import hashlib
import hmac
import re
import socket
import ssl
import statistics
import struct
import time
from typing import TYPE_CHECKING

from . import Scope, ValidationError, PermissionDenied, _decode_frame

if TYPE_CHECKING:
    from . import LocalSession

_PIN = re.compile(r"[0-9a-fA-F]{64}", re.ASCII)
_SECRET = re.compile(r"[A-Za-z0-9_-]{43}", re.ASCII)
_PORT = re.compile(r"[1-9][0-9]{0,4}", re.ASCII)
_OCTET = re.compile(r"0|[1-9][0-9]{0,2}", re.ASCII)
_HEADER = struct.Struct(">BH")
_PING = struct.Struct(">q")
_PONG = struct.Struct(">qqq")
_SIZES = {1: 40, 2: 8, 3: 24, 4: 0, 5: 0}
_ZERO = (0.0,) * 8
_MAX = (1 << 63) - 1
_MAX_FUTURE_US = 500_000
_MAX_STALE_US = 250_000
_MAX_QUEUE = 64
_IO_SECONDS = 3.0
_CONNECT_SECONDS = 12.0


class MeshTransportError(ConnectionError):
    """Invalid or interrupted paired session; contains no private invitation."""


def _local_host(host: str) -> bool:
    parts = host.split(".")
    if len(parts) != 4 or any(not _OCTET.fullmatch(p) for p in parts):
        return False
    a, b, c, d = (int(p) for p in parts)
    if max(a, b, c, d) > 255:
        return False
    return (host == "127.0.0.1" or (d not in (0, 255) and (
            a == 10 or (a == 172 and 16 <= b <= 31) or (a == 192 and b == 168))))


def _invite(code: str):
    if type(code) is not str or len(code) > 180:
        raise ValidationError("invalid private pairing code")
    parts = code.split("|")
    if (len(parts) != 5 or parts[0] != "GXP1" or not _local_host(parts[1])
            or not _PORT.fullmatch(parts[2]) or int(parts[2]) > 65535
            or not _PIN.fullmatch(parts[3]) or not _SECRET.fullmatch(parts[4])):
        raise ValidationError("invalid private pairing code")
    try:
        # Reject noncanonical padding bits so each 32-byte token has one code.
        token = bytearray(base64.b64decode(parts[4] + "=", altchars=b"-_", validate=True))
        if len(token) != 32 or base64.urlsafe_b64encode(token).rstrip(b"=").decode() != parts[4]:
            token[:] = b"\0" * len(token)
            raise ValidationError("invalid private pairing code")
    except (ValueError, TypeError):
        raise ValidationError("invalid private pairing code") from None
    return parts[1], int(parts[2]), bytes.fromhex(parts[3]), token


def _micros() -> int:
    return time.monotonic_ns() // 1000


def _remaining(deadline: float) -> float:
    left = deadline - time.monotonic()
    if left <= 0:
        raise MeshTransportError("local mesh deadline exceeded")
    return min(left, _IO_SECONDS)


def _read_exact(sock: ssl.SSLSocket, length: int, deadline: float) -> bytes:
    result = bytearray()
    while len(result) < length:
        sock.settimeout(_remaining(deadline))
        part = sock.recv(length - len(result))
        if not part:
            raise MeshTransportError("local mesh closed")
        result.extend(part)
    return bytes(result)


def _send(sock: ssl.SSLSocket, data, deadline: float):
    sock.settimeout(_remaining(deadline))
    sock.sendall(data)


def _read_record(sock: ssl.SSLSocket, deadline: float):
    kind, length = _HEADER.unpack(_read_exact(sock, _HEADER.size, deadline))
    if _SIZES.get(kind) != length:
        raise MeshTransportError("invalid mesh record header")
    return kind, _read_exact(sock, length, deadline)


def _clock_sample(sent: int, peer_receive: int, peer_send: int, received: int):
    if not (0 <= sent <= received <= _MAX and 0 <= peer_receive <= peer_send <= _MAX):
        return None
    rtt = (received - sent) - (peer_send - peer_receive)
    if not 0 <= rtt <= 500_000:
        return None
    # Match the median-offset selection; avoid float precision loss.
    doubled = (sent - peer_receive) + (received - peer_send)
    offset = doubled // 2 if doubled >= 0 else -((-doubled) // 2)
    return rtt, offset


class MeshViewer:
    """A synchronous, scoped receiver for one manually paired local peer.

    Use on the caller's worker thread; it never creates background threads.
    The host is responsible for expiring and consuming its pairing token.
    A certificate pin is the sole, explicit out-of-band identity trust anchor.
    """

    def __init__(self, owner: LocalSession, private_code: str):
        owner._require(Scope.MESH_CONNECT)
        owner._require(Scope.FRAME_READ)
        self._owner = owner
        self._sock = None
        self._offset = None
        self._pending = deque()
        self._rendered = None
        self._last_sequence = -1
        self._last_time = -1
        self._closed = False
        # The owner registers before I/O, so closing the owner can close this
        # session as well. No code, pin or secret is retained on this object.
        owner._register_viewer(self)
        try:
            self._connect(private_code)
        except (ValidationError, PermissionDenied, MeshTransportError):
            self.close()
            raise
        except (OSError, ssl.SSLError):
            self.close()
            raise MeshTransportError("local mesh pairing failed") from None

    def _require(self):
        try:
            self._owner._require(Scope.MESH_CONNECT)
            self._owner._require(Scope.FRAME_READ)
        except PermissionDenied:
            self.close()
            raise
        if self._closed:
            raise MeshTransportError("local mesh closed")

    def _connect(self, code: str):
        host, port, pin, token = _invite(code)
        raw = None
        deadline = time.monotonic() + _CONNECT_SECONDS
        try:
            self._require()
            raw = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
            self._sock = raw
            raw.settimeout(_remaining(deadline))
            raw.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            raw.connect((host, port))
            # The invitation supplies the trusted leaf hash. There is no CA or
            # DNS lookup, and nothing is sent to the peer at application level
            # until TLS has completed and that exact DER hash is checked.
            context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
            context.minimum_version = ssl.TLSVersion.TLSv1_2
            context.maximum_version = ssl.TLSVersion.TLSv1_3
            context.check_hostname = False
            context.verify_mode = ssl.CERT_NONE
            wrapped = context.wrap_socket(raw, do_handshake_on_connect=False)
            raw = None
            self._sock = wrapped
            wrapped.settimeout(_remaining(deadline))
            wrapped.do_handshake()
            cert = wrapped.getpeercert(binary_form=True)
            if not cert or not hmac.compare_digest(hashlib.sha256(cert).digest(), pin):
                raise MeshTransportError("local mesh certificate pin mismatch")
            self._require()
            _send(wrapped, b"GXP1", deadline)
            _send(wrapped, token, deadline)
            if _read_exact(wrapped, 1, deadline) != b"\x01":
                raise MeshTransportError("local mesh pairing rejected")
            # At least 3 valid low-RTT samples, at most six exchanges.
            samples = []
            for _ in range(6):
                self._require()
                sent = _micros()
                _send(wrapped, _HEADER.pack(2, 8) + _PING.pack(sent), deadline)
                kind, payload = _read_record(wrapped, deadline)
                received = _micros()
                if kind != 3:
                    raise MeshTransportError("invalid mesh clock response")
                echoed, peer_receive, peer_send = _PONG.unpack(payload)
                if sent != echoed:
                    raise MeshTransportError("invalid mesh clock response")
                sample = _clock_sample(sent, peer_receive, peer_send, received)
                if sample is not None:
                    samples.append(sample)
                if len(samples) >= 3:
                    offsets = [offset for _, offset in sorted(samples)[:3]]
                    self._offset = int(statistics.median(offsets))
                    _send(wrapped, _HEADER.pack(5, 0), deadline)
                    return
            raise MeshTransportError("insufficient valid mesh clock samples")
        finally:
            token[:] = b"\0" * len(token)
            if raw is not None:
                raw.close()

    @property
    def connected(self) -> bool:
        return (not self._closed and self._offset is not None
                and Scope.MESH_CONNECT in self._owner.allowed
                and Scope.FRAME_READ in self._owner.allowed)

    def receive_next(self) -> bool:
        """Receive one record. False means STOP or rejected stale/replayed frame.

        Reads are limited to 3 seconds including every fragment, payloads have
        exact fixed sizes. Any malformed/unknown record or transport failure
        closes and resets the viewer. Callers must continue polling preview to
        obtain zero after the latest visual level expires.
        """
        self._require()
        if self._offset is None or self._sock is None:
            self.close()
            raise MeshTransportError("local mesh not calibrated")
        try:
            kind, payload = _read_record(self._sock, time.monotonic() + _IO_SECONDS)
            self._require()
            if kind == 4:
                self.close()
                return False
            if kind != 1:
                raise MeshTransportError("unexpected local mesh record")
            frame = _decode_frame(payload)
            local_time = frame.presentation_micros + self._offset
            now = _micros()
            if (not 0 <= local_time <= _MAX
                    or frame.sequence <= self._last_sequence
                    or local_time < self._last_time
                    or local_time > now + _MAX_FUTURE_US
                    or local_time < now - _MAX_STALE_US):
                return False
            self._advance(now)
            if len(self._pending) >= _MAX_QUEUE:
                return False
            self._last_sequence = frame.sequence
            self._last_time = local_time
            self._pending.append((local_time, frame.bands))
            return True
        except (OSError, ValidationError, MeshTransportError, PermissionDenied) as exc:
            self.close()
            if isinstance(exc, (PermissionDenied, MeshTransportError)):
                raise
            raise MeshTransportError("local mesh stream failed") from None

    def _advance(self, now: int):
        while self._pending and self._pending[0][0] <= now:
            self._rendered = self._pending.popleft()

    def preview(self) -> tuple[float, ...]:
        """Get latest due visual envelope, or eight zeros if stale/disconnected."""
        if not self.connected:
            self.close()
            return _ZERO
        now = _micros()
        self._advance(now)
        if self._rendered is None or now - self._rendered[0] > _MAX_STALE_US:
            return _ZERO
        return self._rendered[1]

    def close(self):
        if self._closed:
            return
        self._closed = True
        self._offset = None
        self._pending.clear()
        self._rendered = None
        self._last_sequence = self._last_time = -1
        sock, self._sock = self._sock, None
        if sock is not None:
            try:
                sock.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass
            sock.close()
        self._owner._unregister_viewer(self)

    def __enter__(self):
        self._require()
        return self

    def __exit__(self, *_):
        self.close()
